package app.apbettermap.mobile;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import static app.apbettermap.mobile.ImportFiles.MIB;

/** A bundled atlas, or a complete, validated private directory installed in one rename. */
final class MapPackage {
    private static final Pattern ICON = Pattern.compile("[a-zA-Z0-9_-]{1,64}\\.(png|webp)");
    private static final Pattern DATA = Pattern.compile("(xysg|fls|xll)/(coarse\\.idx|terrain\\.atlas|"
            + "labels\\.json|points\\.json|overview\\.webp|[0-7]_[0-7]\\.webp)");
    private static final Pattern PRESET = Pattern.compile("routes/gzhzr-[a-z0-9-]+\\.apbroute\\.json");
    private final AssetManager assets;
    private final File folder;

    MapPackage(Context context) {
        assets = context.getAssets();
        File imported = directory(context);
        folder = new File(imported, ".ready").isFile() ? imported : null;
    }
    private static File directory(Context context) {
        return new File(context.getNoBackupFilesDir(), "atlas-v1");
    }
    private static boolean bundled(Context context) {
        try (InputStream legend = context.getAssets().open("legend.json")) {
            return legend.read() >= 0;
        } catch (IOException missing) {
            return false;
        }
    }
    static boolean ready(Context context) {
        return new File(directory(context), ".ready").isFile() || bundled(context);
    }
    InputStream stream(String name) throws IOException {
        if (folder == null || name.equals("Lucide-LICENSE.txt")) return assets.open(name);
        return new FileInputStream(new File(folder, name));
    }
    String[] presets() throws IOException {
        String[] names = folder == null ? assets.list("routes") : new File(folder, "routes").list();
        return names == null ? new String[0] : names;
    }
    ByteBuffer index(String path) throws IOException {
        if (folder != null) {
            try (FileInputStream input = new FileInputStream(new File(folder, path))) {
                FileChannel channel = input.getChannel();
                return channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size());
            }
        }
        try (AssetFileDescriptor file = assets.openFd(path);
             FileInputStream stream = file.createInputStream()) {
            return stream.getChannel().map(FileChannel.MapMode.READ_ONLY, file.getStartOffset(), file.getLength());
        }
    }

    static synchronized void install(Context context, InputStream source) throws IOException {
        if (new File(directory(context), ".ready").isFile()) return;
        File destination = directory(context);
        File pending = Files.createTempDirectory(context.getNoBackupFilesDir().toPath(), "atlas-").toFile();
        try {
            ImportFiles.archive(source, 768, 48 * MIB, (name, data) -> {
                if (!(name.equals("pairs.idx") || name.equals("legend.json") || name.equals("sources.txt")
                        || DATA.matcher(name).matches() || ICON.matcher(name).matches() || PRESET.matcher(name).matches())) {
                    throw new IOException("请选择星原随行制作的个人地图包");
                }
                File target = new File(pending, name);
                File parent = target.getParentFile();
                if (parent == null || (!parent.isDirectory() && !parent.mkdir())) throw new IOException("无法创建地图目录");
                try (OutputStream out = new FileOutputStream(target)) {
                    ImportFiles.copy(data, out, 5 * MIB);
                }
            });
            validate(pending);
            if (!new File(pending, ".ready").createNewFile() || !pending.renameTo(destination)) {
                throw new IOException("无法保存地图包");
            }
        } catch (JSONException | IllegalArgumentException bad) {
            throw new IOException("地图点位或图例格式有误", bad);
        } finally {
            if (pending.exists()) discardPending(pending);
        }
    }
    private static void discardPending(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) discardPending(child);
        file.delete();
    }
    private static String json(File folder, String name) throws IOException {
        try (InputStream in = new FileInputStream(new File(folder, name))) {
            return ImportFiles.json(in, 2 * MIB);
        }
    }
    private static int image(File dir, String name, int width, int height) throws IOException {
        String path = new File(dir, name).getPath();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        boolean matches = width > 0 ? bounds.outWidth == width && bounds.outHeight == height
                : bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth <= 512 && bounds.outHeight <= 512;
        if (!matches) throw new IOException("地图图片尺寸异常");
        Bitmap bitmap = BitmapFactory.decodeFile(path);
        if (bitmap == null) throw new IOException("地图图片损坏");
        bitmap.recycle();
        return bounds.outWidth * bounds.outHeight;
    }
    private static void validate(File dir) throws IOException, JSONException {
        if (new File(dir, "pairs.idx").length() != 512) throw new IOException("缺少定位索引");
        image(dir, "special_kibo.png", 38, 38);
        image(dir, "mapnode_playable_01.png", 38, 48);
        JSONObject groups = new JSONObject(json(dir, "legend.json"));
        if (groups.length() == 0 || groups.length() > 256) throw new IOException("图例数量异常");
        Set<String> icons = new HashSet<>();
        for (java.util.Iterator<String> keys = groups.keys(); keys.hasNext();) {
            String layer = keys.next();
            if (layer.isEmpty() || layer.length() > 100) throw new IOException("图层名称异常");
            JSONArray row = groups.getJSONArray(layer);
            String icon = row.getString(0);
            if (!icon.isEmpty()) icons.add(icon);
            JSONObject variants = row.optJSONObject(4);
            if (variants != null) {
                for (java.util.Iterator<String> it = variants.keys(); it.hasNext();) {
                    icons.add(variants.getString(it.next()));
                }
            }
            Color.parseColor(row.getString(1));
            row.getBoolean(2);
        }
        int pixels = 0;
        for (String icon : icons) {
            if (!ICON.matcher(icon).matches()) throw new IOException("图标名称错误");
            pixels += image(dir, icon, 0, 0);
            if (pixels > 6 * MIB) throw new IOException("图例图片过大");
        }
        for (String region : TerrainMatcher.REGIONS) {
            File map = new File(dir, region);
            boolean small = region.equals("xll");
            int bytes = small ? 512 * 512 : 2048 * 2048;
            if (new File(map, "coarse.idx").length() != bytes || new File(map, "terrain.atlas").length() != bytes) {
                throw new IOException("地图索引尺寸异常");
            }
            image(map, "overview.webp", 1024, 1024);
            int start = small ? 3 : 0;
            for (int x = start; x < 8 - start; x++) {
                for (int y = start; y < 8 - start; y++) image(map, x + "_" + y + ".webp", 512, 512);
            }
            JSONArray points = new JSONArray(json(map, "points.json"));
            if (points.length() < 1 || points.length() > 40000) throw new IOException("地图点位数量异常");
            for (int i = 0; i < points.length(); i++) {
                JSONArray p = points.getJSONArray(i);
                int x = p.getInt(3), y = p.getInt(4);
                if (p.getString(0).isEmpty() || p.isNull(1) || !groups.has(p.getString(2))
                        || x < 0 || x >= Atlas.WORLD || y < 0 || y >= Atlas.WORLD) throw new IOException("地图点位异常");
            }
            JSONArray labels = new JSONArray(json(map, "labels.json"));
            for (int i = 0; i < labels.length(); i++) new Atlas.Label(labels.getJSONArray(i));
        }
    }
}
