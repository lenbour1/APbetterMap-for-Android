package app.apbettermap.mobile;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Limits are based on bytes actually read, including ignored ZIP entries. */
final class ImportFiles {
    static final int MIB = 1024 * 1024;

    static InputStream open(Context context, Uri uri) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException("请通过系统文件选择器打开");
        InputStream stream = context.getContentResolver().openInputStream(uri);
        if (stream == null) throw new IOException("无法读取所选文件");
        return new BufferedInputStream(stream, 32768);
    }

    static String text(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        copy(input, bytes, limit);
        return bytes.toString(StandardCharsets.UTF_8.name());
    }

    // Guard the recursive org.json decoder before passing it untrusted documents.
    static String json(InputStream input, int limit) throws IOException {
        String data = text(input, limit);
        if (data.startsWith("\ufeff")) data = data.substring(1);
        int depth = 0;
        boolean quoted = false;
        for (int i = 0; i < data.length(); i++) {
            char ch = data.charAt(i);
            if (quoted && ch == '\\') {
                i++;
            } else if (ch == '"') {
                quoted = !quoted;
            } else if (!quoted) {
                if (ch == '[' || ch == '{') depth++;
                if (ch == ']' || ch == '}') depth--;
                if (depth < 0 || depth > 48 || ch == '\'' || ch == '/' || ch == '#') {
                    throw new IOException("JSON 格式或嵌套层数异常");
                }
            }
        }
        if (depth != 0 || quoted) throw new IOException("JSON 内容不完整");
        return data;
    }

    static void copy(InputStream input, OutputStream output, int limit) throws IOException {
        byte[] buffer = new byte[16384];
        int size;
        while ((size = input.read(buffer)) != -1) {
            limit -= size;
            if (limit < 0) throw new IOException("文件过大");
            if (output != null) output.write(buffer, 0, size);
        }
    }

    interface Visitor {
        void visit(String name, InputStream data) throws IOException;
    }

    static void archive(InputStream source, int entries, int maxBytes, Visitor reader) throws IOException {
        Set<String> names = new HashSet<>();
        try (ZipInputStream zip = new ZipInputStream(new Limit(source, 40 * MIB))) {
            Limit data = new Limit(zip, maxBytes);
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (names.size() >= entries || name.length() > 256 || !names.add(name)
                        || name.startsWith("/") || name.contains("..") || name.contains("\\")
                        || name.contains(":") || name.indexOf(0) >= 0) {
                    throw new IOException("压缩包目录异常或存在重名文件");
                }
                if (!entry.isDirectory()) reader.visit(name, data);
                // Do not let closeEntry drain an unchecked amount of compressed data.
                copy(data, null, maxBytes);
                zip.closeEntry();
            }
        }
    }

    private static final class Limit extends FilterInputStream {
        private int remaining;
        Limit(InputStream in, int maxBytes) {
            super(in);
            remaining = maxBytes;
        }
        @Override public int read() throws IOException {
            int value = in.read();
            if (value != -1 && --remaining < 0) throw new IOException("压缩包过大");
            return value;
        }
        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = in.read(buffer, offset, Math.min(length, remaining + 1));
            if (count > 0 && (remaining -= count) < 0) throw new IOException("压缩包过大");
            return count;
        }
    }
}
