package app.apbettermap.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class Atlas {
    static final String[] NAMES = {"新芽山谷", "弗利斯城邦", "夏露露村"};
    static final int WORLD = 8192;
    static final int TILES_PER_VIEW = 12;
    private static Atlas shared;
    final SharedPreferences prefs;
    boolean hideDone;
    final TrailStore trails;
    final Bitmap specialIcon;
    final MapPackage files;
    final RouteGuide guide;
    final PlayerMotion motion = new PlayerMotion();
    final TrackingState tracking = new TrackingState();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Map<String, Layer> legend = new HashMap<>();
    private final Map<Bitmap, ChallengeDetector.Icon> challengeIcons = new IdentityHashMap<>();
    // A region can remain visible in the overlay while the activity browses the other two.
    private final Region[] regions = new Region[NAMES.length];
    private final Map<Integer,List<Receiver>> regionLoads = new HashMap<>();
    private final AtomicReferenceArray<List<ChallengeDetector.Target>> challenges =
            new AtomicReferenceArray<>(NAMES.length);
    // Both visible windows must fit, even when following different regions.
    private final LruCache<String, Bitmap> tiles = new LruCache<>(2 * TILES_PER_VIEW);
    private final Map<String, Set<Runnable>> loading = new HashMap<>();
    private final Set<Runnable> tileWaiters = new HashSet<>();
    private int tileJobs;

    static synchronized Atlas get(Context context) {
        if (shared == null) shared = new Atlas(context.getApplicationContext());
        return shared;
    }
    private Atlas(Context app) {
        prefs = app.getSharedPreferences("atlas", Context.MODE_PRIVATE);
        hideDone = prefs.getBoolean("hideDone",true);
        files = new MapPackage(app);
        try {
            specialIcon = image("special_kibo.png",false);
        } catch (IOException error) {
            throw new IllegalStateException("特殊奇波图标无法加载",error);
        }
        trails = new TrailStore(app,io,"footprints.db");
        guide = new RouteGuide(app, this);
    }

    KiboDetector newDetector() {
        int side = KiboDetector.SOURCE;
        int[] rgb = new int[side*side];
        specialIcon.getPixels(rgb,0,side,0,0,side,side);
        return new KiboDetector(rgb);
    }

    private void prepareChallengeIcons(Map<String, Bitmap> icons) {
        // Older packages may only have the flag. Use the actual legend variant for each point.
        for (String name : new String[]{"mapnode_playable_01.png", "mapnode_playable_02.png",
                "other-play.png", "node_particle01_collection06.png", "altar-part.png"}) {
            Bitmap icon = icons.get(name);
            if (icon == null) continue;
            int w = icon.getWidth(), h = icon.getHeight();
            if (w * 2 < h || h * 2 < w) continue;
            int[] pixels = new int[w*h];
            icon.getPixels(pixels,0,w,0,0,w,h);
            challengeIcons.put(icon, new ChallengeDetector.Icon(pixels,w,h,name.equals("mapnode_playable_01.png")));
        }
    }

    static boolean isChallenge(String layer) {
        return switch (layer) {
            case "挑战", "探索挑战", "奇波解谜", "解谜(水)", "解谜(雷)", "解谜(风)", "元素祭坛", "场景玩法" -> true;
            default -> false;
        };
    }

    List<ChallengeDetector.Target> challenges(int region) {
        return challenges.get(region);
    }

    // Main thread only. An explicitly cleared point stays cleared on subsequent passes.
    void recordChallenges(List<String> keys, long when) {
        if (!prefs.getBoolean("autoChallenges",true)) return;
        SharedPreferences.Editor edit = null;
        for (String key : keys) {
            if (prefs.contains(key)) continue;
            if (edit == null) edit = prefs.edit();
            edit.putBoolean(key,true).putLong("auto_" + key,when);
        }
        if (edit == null) return;
        edit.apply();
        trails.changed();
    }

    void setDone(Point point, boolean done) {
        prefs.edit().putBoolean(point.key,done).remove("auto_" + point.key).apply();
        trails.changed();
    }

    static final class Layer {
        final String name, category;
        final int color;
        final Bitmap icon;
        final boolean enabled;
        final Map<String, Bitmap> variants;
        Layer(String name, String category, int color, Bitmap icon, boolean enabled, Map<String,Bitmap> variants) {
            this.name = name;
            this.category = category;
            this.color = color;
            this.icon = icon;
            this.enabled = enabled;
            this.variants = variants;
        }
    }
    static final class Point {
        final int x, y;
        final String key, name, originalName;
        final Layer layer;
        final String[] habitat;
        final Bitmap[] portraits;
        int portraitCount;
        Bitmap icon;
        boolean matchesType = true;
        private final SharedPreferences prefs;
        Point(int region, JSONArray row, Layer layer, SharedPreferences prefs) throws JSONException {
            this.layer = layer;
            key = "done_" + region + "_" + row.getString(0);
            originalName = row.getString(1);
            name = row.optString(5, originalName);
            habitat = layer.category.equals("可捕捉奇波") && name.contains("、") ? name.split("、") : null;
            portraits = habitat == null ? null : new Bitmap[Math.min(habitat.length, 4)];
            selectTypes(null);
            x = row.getInt(3);
            y = row.getInt(4);
            this.prefs = prefs;
        }
        // Resolve sprites once when filters change, outside the drawing loop.
        void selectTypes(Set<String> names) {
            icon = layer.variants.getOrDefault(name, layer.icon);
            if (habitat == null) {
                matchesType = names == null || names.contains(name);
                return;
            }
            matchesType = false;
            portraitCount = 0;
            for (String species : habitat) {
                if (names != null && !names.contains(species)) continue;
                matchesType = true;
                Bitmap portrait = layer.variants.get(species);
                if (portrait != null && portraitCount < portraits.length) portraits[portraitCount++] = portrait;
            }
            if (portraitCount == 1) icon = portraits[0];
        }
        boolean done() { return prefs.getBoolean(key,false); }
        long recordedAt() { return prefs.getLong("auto_" + key,0); }
    }
    static final class Label {
        final String name;
        final int x, y;
        Label(JSONArray row) throws JSONException {
            name = row.getString(0);
            x = row.getInt(1);
            y = row.getInt(2);
        }
    }
    static final class Region {
        final int index;
        final int start, end;
        final Bitmap preview;
        final Map<Integer, List<Point>> cells = new HashMap<>();
        final List<Point> all = new ArrayList<>();
        final Map<String, Integer> counts = new TreeMap<>();
        final Map<String, Layer> layers = new HashMap<>();
        final Map<String, LayerTypes> types = new HashMap<>();
        final Map<String, Boolean> visible = new HashMap<>();
        final List<Label> labels = new ArrayList<>();
        Region(int index, Bitmap preview) {
            this.index = index;
            this.preview = preview;
            start = index == 2 ? 3072 : 0;
            end = WORLD - start;
        }
    }

    ByteBuffer open(String path) throws IOException {
        return files.index(path);
    }
    String text(String name) throws IOException {
        try (InputStream input = files.stream(name)) {
            return ImportFiles.text(input, 2 * ImportFiles.MIB);
        }
    }
    private Bitmap image(String path, boolean opaque) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = opaque ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
        try (InputStream input = files.stream(path)) {
            Bitmap bitmap = BitmapFactory.decodeStream(input, null, options);
            if (bitmap == null) throw new IOException(path);
            return bitmap;
        }
    }
    private Bitmap icon(Map<String, Bitmap> cache, String file) throws IOException {
        if (file.isEmpty()) return null;
        if (!cache.containsKey(file)) cache.put(file, image(file, false));
        return cache.get(file);
    }
    private Region decode(int r) throws IOException, JSONException {
        if (legend.isEmpty()) {
            JSONObject groups = new JSONObject(text("legend.json"));
            Map<String, Bitmap> icons = new HashMap<>();
            Map<String, Layer> decoded = new HashMap<>();
            for (Iterator<String> it = groups.keys(); it.hasNext();) {
                String key = it.next();
                JSONArray row = groups.getJSONArray(key);
                Map<String, Bitmap> variants = new HashMap<>();
                JSONObject names = row.optJSONObject(4);
                if (names != null) {
                    for (Iterator<String> iter = names.keys(); iter.hasNext();) {
                        String name = iter.next();
                        variants.put(name, icon(icons, names.getString(name)));
                    }
                }
                decoded.put(key, new Layer(key, row.optString(3, key), Color.parseColor(row.getString(1)),
                        icon(icons, row.getString(0)), row.getBoolean(2), variants));
            }
            prepareChallengeIcons(icons);
            legend.putAll(decoded);
        }
        String path = TerrainMatcher.REGIONS[r] + "/";
        Region region = new Region(r, image(path + "overview.webp", true));
        List<ChallengeDetector.Target> targets = new ArrayList<>();
        JSONArray points = new JSONArray(text(path + "points.json"));
        for (int i = 0; i < points.length(); i++) {
            JSONArray row = points.getJSONArray(i);
            Layer layer = legend.get(row.getString(2));
            Point p = new Point(r, row, layer, prefs);
            if (isChallenge(layer.name)) {
                ChallengeDetector.Icon icon = challengeIcons.get(p.icon);
                if (icon != null) targets.add(new ChallengeDetector.Target(p.key,p.x,p.y,icon));
            }
            int cell = (p.y / 256) * 32 + p.x / 256;
            region.cells.computeIfAbsent(cell, ignored -> new ArrayList<>()).add(p);
            region.all.add(p);
            LayerTypes.collect(region, p);
            region.counts.merge(layer.name, 1, Integer::sum);
            region.layers.put(layer.name, layer);
        }
        region.types.values().removeIf(types -> types.counts.size() < 2);
        for (LayerTypes types : region.types.values()) {
            Set<String> saved = prefs.getStringSet(types.preference, null);
            if (saved != null && !Collections.disjoint(saved, types.counts.keySet())) {
                Set<String> valid = new HashSet<>(saved);
                valid.retainAll(types.counts.keySet());
                if (valid.size() < types.counts.size()) types.select(valid);
            }
        }
        JSONArray labels = new JSONArray(text(path + "labels.json"));
        for (int i = 0; i < labels.length(); i++) region.labels.add(new Label(labels.getJSONArray(i)));
        challenges.compareAndSet(r,null,Collections.unmodifiableList(targets));
        return region;
    }

    interface Receiver { void loaded(Region region); }
    void load(int r, Receiver cb) {
        Region cached = regions[r];
        if (cached != null) {
            cb.loaded(cached);
            return;
        }
        List<Receiver> clients = regionLoads.computeIfAbsent(r, ignored -> new ArrayList<>());
        clients.add(cb);
        if (clients.size() > 1) return;
        io.execute(() -> {
            try {
                Region parsed = decode(r);
                main.post(() -> finishRegion(r, parsed));
            } catch (IOException | JSONException | IllegalArgumentException error) {
                main.post(() -> finishRegion(r, null));
            }
        });
    }
    private void finishRegion(int r, Region parsed) {
        if (parsed != null) {
            for (Layer layer : parsed.layers.values()) {
                boolean inherited = prefs.getBoolean("filter_" + layer.category, layer.enabled);
                parsed.visible.put(layer.name, prefs.getBoolean("filter_" + layer.name, inherited));
            }
            regions[r] = parsed;
        }
        for (Receiver client : regionLoads.remove(r)) client.loaded(parsed);
    }

    void setLayer(String name, boolean visible, SharedPreferences.Editor pending) {
        pending.putBoolean("filter_" + name, visible);
        for (Region region : regions) {
            if (region != null && region.visible.containsKey(name)) region.visible.put(name, visible);
        }
    }

    Bitmap tile(int region, int x, int y, Runnable redraw) {
        String path = TerrainMatcher.REGIONS[region] + "/" + x + "_" + y + ".webp";
        Bitmap cached = tiles.get(path);
        if (cached != null) return cached;
        Set<Runnable> pending = loading.get(path);
        if (pending != null) {
            pending.add(redraw);
            return null;
        }
        if (tileJobs >= TILES_PER_VIEW) {
            tileWaiters.add(redraw);
            return null;
        }
        tileJobs++;
        Set<Runnable> clients = new HashSet<>();
        clients.add(redraw);
        loading.put(path, clients);
        io.execute(() -> {
            Bitmap result;
            try { result = image(path, true); } catch (IOException ignored) { result = null; }
            Bitmap decoded = result;
            main.post(() -> finishTile(path, decoded));
        });
        return null;
    }

    private void finishTile(String path, Bitmap decoded) {
        tileJobs--;
        Set<Runnable> ready = new HashSet<>(tileWaiters);
        tileWaiters.clear();
        if (decoded == null) {
            // Debounce transient failures. A redraw requests only tiles still on screen.
            main.postDelayed(() -> {
                for (Runnable redraw : loading.remove(path)) redraw.run();
            }, 3000);
        } else {
            tiles.put(path, decoded);
            ready.addAll(loading.remove(path));
        }
        for (Runnable redraw : ready) redraw.run();
    }
}
