package app.apbettermap.mobile;

import android.content.Context;
import android.graphics.PointF;
import android.util.AtomicFile;
import android.util.Base64;
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import app.apbettermap.mobile.RouteFiles.Line;
import app.apbettermap.mobile.RouteFiles.Pack;

/** Imported books are addressable by their normalized content. Their original ZIP is never retained. */
final class RouteLibrary {
    private static final int FORMAT = 1;
    private final File folder;
    private final MapPackage maps;

    static final class Entry {
        final String id, title, credit;
        final int count;
        Entry(String id, String title, String credit, int count) {
            this.id = id;
            this.title = title;
            this.credit = credit;
            this.count = count;
        }
        boolean preset() { return id.startsWith("routes/"); }
    }

    RouteLibrary(Context app, MapPackage maps) {
        this.folder = new File(app.getNoBackupFilesDir(), "routes");
        this.maps = maps;
    }
    private static Entry header(String id, DataInputStream data) throws IOException {
        if (data.readInt() != FORMAT) throw new IOException("未知路线版本");
        Entry result = new Entry(id, data.readUTF(), data.readUTF(), data.readInt());
        if (result.count < 1 || result.count > RouteFiles.MAX_LINES) throw new IOException("路线数量异常");
        return result;
    }
    private static Entry entry(String id, Pack pack) {
        return new Entry(id, pack.name, pack.credit, pack.lines.size());
    }
    private DataInputStream open(String id) throws IOException {
        if (!id.matches("[a-zA-Z0-9_-]{43}\\.path")) throw new IOException("无效路线名称");
        return new DataInputStream(new BufferedInputStream(new AtomicFile(new File(folder, id)).openRead()));
    }
    List<Entry> list() throws IOException {
        List<Entry> result = new ArrayList<>();
        File[] personal = folder.listFiles((dir, name) -> name.endsWith(".path"));
        if (personal != null) {
            Arrays.sort(personal, Comparator.comparingLong(File::lastModified).reversed());
            for (File file : personal) {
                try (DataInputStream data = open(file.getName())) {
                    result.add(header(file.getName(), data));
                } catch (IOException unreadable) {
                    // An incomplete personal item must not prevent other books from opening.
                }
            }
        }
        String[] presets = maps.presets();
        Arrays.sort(presets);
        for (String name : presets) {
            if (!name.endsWith(".apbroute.json")) continue;
            String id = "routes/" + name;
            try {
                result.add(entry(id, load(id)));
            } catch (IOException malformed) {
                // Individual optional presets can be absent in an older map package.
            }
        }
        return result;
    }
    Pack load(String id) throws IOException {
        if (id.matches("routes/gzhzr-[a-z0-9-]+\\.apbroute\\.json")) {
            try (InputStream file = maps.stream(id)) {
                return RouteFiles.read(file);
            }
        }
        try (DataInputStream data = open(id)) {
            Entry info = header(id, data);
            List<Line> lines = new ArrayList<>();
            int remaining = RouteFiles.MAX_POINTS;
            for (int i = 0; i < info.count; i++) {
                String title = data.readUTF();
                int region = data.readUnsignedByte();
                int n = data.readInt();
                if (region >= Atlas.NAMES.length || n < 1 || n > remaining) throw new IOException("本地路线损坏");
                List<PointF> points = new ArrayList<>(n);
                for (int j = 0; j < n; j++) points.add(new PointF(data.readFloat(), data.readFloat()));
                remaining -= n;
                lines.add(new Line(title, region, points));
            }
            return new Pack(info.title, info.credit, lines);
        }
    }
    Entry save(Pack pack) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(bytes)) {
            data.writeInt(FORMAT);
            data.writeUTF(pack.name);
            data.writeUTF(pack.credit);
            data.writeInt(pack.lines.size());
            for (Line line : pack.lines) {
                data.writeUTF(line.name);
                data.writeByte(line.region);
                data.writeInt(line.points.size());
                for (PointF point : line.points) {
                    data.writeFloat(point.x);
                    data.writeFloat(point.y);
                }
            }
        }
        byte[] encoded = bytes.toByteArray();
        String name;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(encoded);
            name = Base64.encodeToString(digest, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING) + ".path";
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("设备无法生成路线编号", error);
        }
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("无法创建路线目录");
        AtomicFile target = new AtomicFile(new File(folder, name));
        FileOutputStream stream = target.startWrite();
        try {
            stream.write(encoded);
            target.finishWrite(stream);
        } catch (IOException failure) {
            target.failWrite(stream);
            throw failure;
        }
        return entry(name, pack);
    }
}
