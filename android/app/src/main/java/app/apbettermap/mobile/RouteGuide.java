package app.apbettermap.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PointF;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import app.apbettermap.mobile.RouteFiles.Line;
import app.apbettermap.mobile.RouteFiles.Pack;

/** One navigation cursor shared by both maps, advanced only by the capture service. */
final class RouteGuide {
    private static final float REACHED_METRES = 7f;
    private final Atlas atlas;
    private TerrainMatcher.Fix previous;
    private long previousTime;
    private final SharedPreferences prefs;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor worker = Executors.newSingleThreadExecutor();
    final RouteLibrary library;
    private String id = "";
    private Pack pack;
    private int part, next;
    private boolean paused;

    RouteGuide(Context context, Atlas atlas) {
        this.atlas = atlas;
        prefs = atlas.prefs;
        changed = atlas.trails::changed;
        library = new RouteLibrary(context, atlas.files);
        String saved = prefs.getString("guide.id", "");
        if (!saved.isEmpty()) {
            read(() -> library.load(saved), restored -> {
                if (!saved.equals(prefs.getString("guide.id", ""))) return;
                id = saved;
                pack = restored;
                part = Math.min(Math.max(0, prefs.getInt("guide.part", 0)), pack.lines.size() - 1);
                next = Math.min(Math.max(0, prefs.getInt("guide.next", 0)), line().points.size());
                paused = prefs.getBoolean("guide.paused", false);
                changed.run();
            }, error -> {
                if (saved.equals(prefs.getString("guide.id", ""))) stop();
            });
        }
    }
    interface Request<T> { T read() throws IOException; }
    <T> void read(Request<T> request, Consumer<T> success, Consumer<String> failure) {
        worker.execute(() -> {
            try {
                T result = request.read();
                main.post(() -> success.accept(result));
            } catch (IOException | SecurityException error) {
                String message = error.getMessage();
                main.post(() -> failure.accept(message == null ? "无法读取路线" : message));
            }
        });
    }
    void start(String source, Pack selected, int index) {
        id = source;
        pack = selected;
        part = index;
        next = 0;
        paused = false;
        save();
    }
    void stop() {
        id = "";
        pack = null;
        paused = false;
        part = next = 0;
        save();
    }
    private void save() {
        previous = null;
        prefs.edit().putString("guide.id", id).putInt("guide.part", part)
                .putInt("guide.next", next).putBoolean("guide.paused", paused).apply();
        changed.run();
    }
    Line line() { return pack == null ? null : pack.lines.get(part); }
    String name() { return pack.name; }
    int index() { return next; }
    boolean paused() { return paused; }
    boolean done() { return line() != null && next >= line().points.size(); }
    int finishRadius() { return atlas.trails.style.finishRadius; }
    boolean hasFollowing() { return pack != null && part + 1 < pack.lines.size(); }
    void following() {
        if (hasFollowing()) start(id, pack, part + 1);
    }
    void pause() {
        if (line() == null || done()) return;
        paused = !paused;
        save();
    }
    void move(int index) {
        if (line() == null) return;
        next = Math.max(0, Math.min(index, line().points.size()));
        save();
    }
    int nearest(TerrainMatcher.Fix fix) {
        Line line = line();
        if (fix == null || line == null || line.region != fix.region) return -1;
        double min = Double.MAX_VALUE;
        int index = 0;
        for (int i = 0; i < line.points.size(); i++) {
            PointF p = line.points.get(i);
            double distance = Math.hypot(p.x - fix.x, p.y - fix.y);
            if (distance < min) {
                min = distance;
                index = i;
            }
        }
        return index;
    }
    int distance(TerrainMatcher.Fix fix) {
        Line line = line();
        if (fix == null || line == null || fix.region != line.region || done()) return -1;
        PointF p = line.points.get(next);
        return Math.round((float)Math.hypot(fix.x - p.x, fix.y - p.y) * KiboTracker.metresPerPixel(line.region));
    }
    String summary(TerrainMatcher.Fix fix) {
        if (line() == null) return "";
        if (done()) return "本段已完成";
        String count = (next + 1) + "/" + line().points.size();
        if (paused) return "暂停  " + count;
        int metres = distance(fix);
        if (metres >= 0) return count + "  ·  " + metres + " 米";
        if (fix != null) return "前往" + Atlas.NAMES[line().region];
        return count + "  ·  等待定位";
    }

    void update(TerrainMatcher.Fix fix) {
        update(fix, android.os.SystemClock.elapsedRealtime());
    }
    void update(TerrainMatcher.Fix fix, long now) {
        Line line = line();
        if (line == null || paused || done() || fix == null || fix.score < .47f || fix.region != line.region) {
            previous = null;
            return;
        }
        float metres = KiboTracker.metresPerPixel(line.region);
        List<PointF> points = line.points;
        int cursor = next;
        long elapsed = now - previousTime;
        boolean continuous = previous != null && elapsed > 0 && elapsed <= 2500
                && fix.near(previous,12 + (int)(elapsed*.075));
        // Consider the immediate segment only. A distant crossing must not finish a loop early.
        float walked = 0;
        while (cursor < points.size() && walked <= 45) {
            PointF target = points.get(cursor);
            double distance = Math.hypot(fix.x - target.x, fix.y - target.y) * metres;
            boolean last = cursor == points.size()-1;
            boolean hit = distance <= (last ? finishRadius() : REACHED_METRES);
            if (!hit && continuous && last) hit = crossedFinish(target,fix,metres);
            if (!hit && continuous && !last && distance <= 36) {
                hit = passed(target, points.get(cursor + 1), fix, metres);
            }
            if (!hit) break;
            cursor++;
            if (cursor < points.size()) walked += line.metres(cursor - 1, cursor);
        }
        if (cursor != next) move(cursor);
        previous = fix;
        previousTime = now;
    }
    private boolean crossedFinish(PointF target, TerrainMatcher.Fix fix, float metres) {
        float dx = fix.x - previous.x, dy = fix.y - previous.y;
        float length2 = dx*dx + dy*dy;
        if (length2 == 0) return false;
        float x = target.x - previous.x, y = target.y - previous.y;
        float t = (x*dx + y*dy) / length2;
        return t > 0 && t < 1 && Math.hypot(x - t*dx, y - t*dy)*metres <= finishRadius();
    }
    private boolean passed(PointF a, PointF b, TerrainMatcher.Fix fix, float metres) {
        float dx = b.x - a.x, dy = b.y - a.y;
        // A return leg can overlap the approach. Only advance while travelling along it.
        if ((fix.x - previous.x) * dx + (fix.y - previous.y) * dy <= 0) return false;
        float square = dx * dx + dy * dy;
        if (square < .01f) return false;
        float t = ((fix.x - a.x) * dx + (fix.y - a.y) * dy) / square;
        return t > 0 && t <= 1 && Math.hypot(fix.x - (a.x + t * dx), fix.y - (a.y + t * dy)) * metres <= 6;
    }
}
