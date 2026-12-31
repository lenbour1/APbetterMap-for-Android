package app.apbettermap.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

/** Region data is drawn on the UI thread. Only the single atlas IO executor touches SQLite. */
final class TrailStore extends SQLiteOpenHelper {
    static final int[] RADII = {35,80,100};
    private static final String COLUMNS = "region,x0,y0,x1,y1";
    private static final String MARK_COLUMNS = "id,seen,region,x,y,fromX,fromY,source";
    private static final long SAVE_DELAY = 5000;
    static final String DAILY_CLEAR = "trailAutoClearDaily";
    private static final String CLEAR_DAY = "trailClearDay";
    private static final String CLEAR_PENDING = "trailClearPending";
    private final Context app;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor io;
    private final ArrayList<TrailRecorder.Segment> pending = new ArrayList<>();
    final KiboTracker special = new KiboTracker();
    private final HashMap<Long,KiboTracker.Mark> dirty = new HashMap<>();
    private final Set<Runnable> viewers = new HashSet<>();
    private final Runnable save = this::flush;
    private final Runnable midnight = this::checkDailyClear;
    private final Runnable retryClear = this::deleteTrails;
    private long nextMidnight = Long.MAX_VALUE;
    private volatile long generation;
    private boolean clearing, confirmClear;
    private Layer[] layers;
    private boolean warned;
    boolean showSpecial;
    MapAppearance style;

    TrailStore(Context app, Executor io, String dbName) {
        super(app,dbName,null,2);
        this.app = app;
        this.io = io;
        prefs = app.getSharedPreferences("atlas",Context.MODE_PRIVATE);
        showSpecial = prefs.getBoolean("showSpecial",true);
        style = new MapAppearance(prefs);
        if (prefs.getBoolean(CLEAR_PENDING, false)) resetTrails(false);
        checkDailyClear();
        io.execute(this::load);
    }

    void setDailyClear(boolean enabled) {
        prefs.edit().putBoolean(DAILY_CLEAR, enabled)
                .putString(CLEAR_DAY, ZonedDateTime.now().toLocalDate().toString()).apply();
        checkDailyClear();
    }

    void checkDailyClear() {
        main.removeCallbacks(midnight);
        nextMidnight = Long.MAX_VALUE;
        if (!prefs.getBoolean(DAILY_CLEAR, false)) return;
        ZonedDateTime now = ZonedDateTime.now();
        String today = now.toLocalDate().toString();
        String saved = prefs.getString(CLEAR_DAY, null);
        if (saved == null) prefs.edit().putString(CLEAR_DAY, today).apply();
        else if (today.compareTo(saved) > 0) resetTrails(false);
        nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.getZone()).toInstant().toEpochMilli();
        main.postDelayed(midnight, Math.max(1, nextMidnight - System.currentTimeMillis()));
    }

    long generation() { return generation; }

    void clearTrails() { resetTrails(true); }

    private void resetTrails(boolean manual) {
        generation++;
        main.removeCallbacks(save);
        pending.clear();
        if (layers != null) {
            for (Layer layer : layers) layer.requestedRadius = 0;
            layers = emptyLayers();
        }
        // A process restart must finish the delete before loading or saving new trails.
        prefs.edit().putBoolean(CLEAR_PENDING, true)
                .putString(CLEAR_DAY, ZonedDateTime.now().toLocalDate().toString()).apply();
        confirmClear |= manual;
        if (!clearing) {
            clearing = true;
            deleteTrails();
        }
        changed();
    }

    private void deleteTrails() {
        io.execute(() -> {
            try {
                getWritableDatabase().delete("trails", null, null);
            } catch (SQLiteException error) {
                main.post(() -> {
                    warn();
                    main.postDelayed(retryClear, 30000);
                });
                return;
            }
            main.post(() -> {
                prefs.edit().remove(CLEAR_PENDING).apply();
                clearing = false;
                if (confirmClear) Toast.makeText(app,"足迹已清除",Toast.LENGTH_SHORT).show();
                confirmClear = false;
                flush();
            });
        });
    }

    private Layer[] emptyLayers() {
        Layer[] result = new Layer[TerrainMatcher.REGIONS.length];
        for (int i = 0; i < result.length; i++) result[i] = new Layer(i,this::changed);
        return result;
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE trails(region INTEGER,x0 INTEGER,y0 INTEGER,x1 INTEGER,y1 INTEGER,"
                + "PRIMARY KEY(" + COLUMNS + ")) WITHOUT ROWID");
        createSpecial(db);
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createSpecial(db);
    }
    private static void createSpecial(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE special(id INTEGER PRIMARY KEY,seen INTEGER,region INTEGER,"
                + "x INTEGER,y INTEGER,fromX INTEGER,fromY INTEGER,source INTEGER)");
    }

    private void load() {
        Layer[] saved = emptyLayers();
        ArrayList<KiboTracker.Mark> marks = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT " + COLUMNS + " FROM trails",null);
             Cursor points = getReadableDatabase().rawQuery("SELECT " + MARK_COLUMNS + " FROM special ORDER BY id",null)) {
            while (rows.moveToNext()) {
                int r = rows.getInt(0);
                if (r >= 0 && r < saved.length) {
                    saved[r].add(new TrailRecorder.Segment(r,rows.getInt(1),rows.getInt(2),rows.getInt(3),rows.getInt(4)));
                }
            }
            while (points.moveToNext()) {
                int region = points.getInt(2);
                if (region >= 0 && region < saved.length) {
                    marks.add(new KiboTracker.Mark(points.getLong(0),points.getLong(1),region,
                            points.getInt(3),points.getInt(4),points.getInt(5),points.getInt(6),points.getInt(7)));
                }
            }
        } catch (SQLiteException e) {
            main.post(() -> {
                warn();
                main.postDelayed(() -> io.execute(this::load),30000);
            });
            return;
        }
        main.post(() -> {
            // A clear while the initial query was in flight invalidates only the paths.
            layers = generation == 0 ? saved : emptyLayers();
            for (var point : marks) {
                special.restore(point);
                if (prefs.getBoolean("specialDone_"+point.id,false)) special.completed.add(point.id);
            }
            for (var segment : pending) layers[segment.region].add(segment);
            if (!pending.isEmpty()) flush();
            changed();
        });
    }

    Layer layer(int region) { return layers == null ? null : layers[region]; }
    void watch(Runnable viewer) { viewers.add(viewer); }
    void unwatch(Runnable viewer) { viewers.remove(viewer); }
    void changed() { for (Runnable viewer : viewers) viewer.run(); }

    void setCompleted(long id, boolean done) {
        if (done) special.completed.add(id);
        else special.completed.remove(id);
        prefs.edit().putBoolean("specialDone_"+id,done).apply();
        changed();
    }

    boolean observe(TerrainMatcher.Fix fix, MiniMap.Circle ring, List<KiboDetector.Hit> hits, long elapsed, long wall) {
        if (layers == null) return false;
        int previousCount = special.marks.size();
        var updates = special.accept(fix,ring,hits,elapsed,wall);
        if (updates.isEmpty()) return false;
        for (var mark : updates) dirty.put(mark.id,mark);
        flush();
        changed();
        return special.marks.size() > previousCount;
    }

    void add(TrailRecorder.Segment segment) {
        if (System.currentTimeMillis() >= nextMidnight) checkDailyClear();
        append(segment);
    }

    void add(TrailRecorder.Segment segment, long recordedGeneration) {
        if (System.currentTimeMillis() >= nextMidnight) checkDailyClear();
        if (generation == recordedGeneration) append(segment);
    }

    private void append(TrailRecorder.Segment segment) {
        if (layers != null) layers[segment.region].add(segment);
        if (pending.isEmpty()) main.postDelayed(save,SAVE_DELAY);
        pending.add(segment);
        changed();
    }

    void flush() {
        if (layers == null || ((clearing || pending.isEmpty()) && dirty.isEmpty())) return;
        main.removeCallbacks(save);
        long batchGeneration = generation;
        // Keep new paths in memory until the previous day is gone. Pins can still be saved.
        ArrayList<TrailRecorder.Segment> batch = clearing ? new ArrayList<>() : new ArrayList<>(pending);
        ArrayList<KiboTracker.Mark> points = new ArrayList<>(dirty.values());
        if (!clearing) pending.clear();
        dirty.clear();
        io.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                db.beginTransaction();
                try (SQLiteStatement sql = db.compileStatement("INSERT OR IGNORE INTO trails VALUES (?,?,?,?,?)");
                     SQLiteStatement pin = db.compileStatement("INSERT OR REPLACE INTO special (" + MARK_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?)")) {
                    for (var s : batch) {
                        sql.bindLong(1,s.region);
                        sql.bindLong(2,s.x0);
                        sql.bindLong(3,s.y0);
                        sql.bindLong(4,s.x1);
                        sql.bindLong(5,s.y1);
                        sql.executeInsert();
                    }
                    for (var mark : points) {
                        pin.bindLong(1,mark.id);
                        pin.bindLong(2,mark.seen);
                        pin.bindLong(3,mark.region);
                        pin.bindLong(4,mark.x);
                        pin.bindLong(5,mark.y);
                        pin.bindLong(6,mark.fromX);
                        pin.bindLong(7,mark.fromY);
                        pin.bindLong(8,mark.source);
                        pin.executeInsert();
                    }
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
            } catch (SQLiteException error) {
                main.post(() -> {
                    if (batchGeneration == generation) pending.addAll(0,batch);
                    for (var mark : points) {
                        // A newer estimate may already have been scheduled on the IO queue.
                        for (var latest : special.marks) if (latest.id == mark.id) dirty.put(mark.id,latest);
                    }
                    main.removeCallbacks(save);
                    main.postDelayed(save,30000);
                    warn();
                });
            }
        });
    }
    private void warn() {
        if (warned) return;
        warned = true;
        Toast.makeText(app,"足迹和奇波存储异常，请检查可用空间",Toast.LENGTH_LONG).show();
    }

    static final class Layer {
        private static final int SIDE = TrailCoverage.SIDE;
        private static final int CHUNK = 256;
        private static final int COLUMNS = Atlas.WORLD / CHUNK;
        private static final Executor builder = java.util.concurrent.Executors.newSingleThreadExecutor();
        private static final Handler main = new Handler(Looper.getMainLooper());
        private final Runnable redraw;
        final float[][] lines = new float[COLUMNS*COLUMNS][];
        final int[] counts = new int[lines.length];
        final Rect[] extents = new Rect[lines.length];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Rect area = new Rect(0,0,Atlas.WORLD,Atlas.WORLD);
        private final float pixelsPerMetre;
        private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Bitmap mask;
        private Canvas coverage;
        private int maskRadius;
        private volatile int requestedRadius;
        private boolean building;
        final Rect bounds = new Rect();

        Layer(int region, Runnable redraw) {
            this.redraw = redraw;
            pixelsPerMetre = 1f / KiboTracker.metresPerPixel(region);
            marker.setStyle(Paint.Style.STROKE);
            marker.setStrokeCap(Paint.Cap.ROUND);
            marker.setColor(Color.WHITE);
        }
        void add(TrailRecorder.Segment s) {
            if (s.x0 < 0 || s.x0 >= Atlas.WORLD || s.y0 < 0 || s.y0 >= Atlas.WORLD
                    || s.x1 < 0 || s.x1 >= Atlas.WORLD || s.y1 < 0 || s.y1 >= Atlas.WORLD) return;
            int tile = (s.y0/CHUNK)*COLUMNS + s.x0/CHUNK;
            int at = counts[tile];
            float[] data = lines[tile];
            if (data == null) {
                data = new float[64];
                extents[tile] = new Rect();
            } else if (data.length == at) data = java.util.Arrays.copyOf(data, at * 2);
            lines[tile] = data;
            data[at] = s.x0;
            data[at+1] = s.y0;
            // Keep stationary fixes visible with round line caps.
            data[at+2] = s.x1 == s.x0 && s.y1 == s.y0 ? s.x1+.1f : s.x1;
            data[at+3] = s.y1;
            counts[tile] += 4;
            if (coverage != null) coverage.drawLines(data,at,4,marker);
            extents[tile].union(s.x0,s.y0,s.x0+1,s.y0+1);
            extents[tile].union(s.x1,s.y1,s.x1+1,s.y1+1);
            bounds.union(extents[tile]);
        }
        private static Canvas mapCanvas(Bitmap mask) {
            Canvas canvas = new Canvas(mask);
            float scale = (float) SIDE / Atlas.WORLD;
            canvas.scale(scale,scale);
            return canvas;
        }
        private boolean drawSnapshot(Canvas canvas, float[][] snapshot, int[] sizes, Paint stroke, int radius) {
            for (int tile = 0; tile < sizes.length; tile++) {
                if (requestedRadius != radius) return false;
                if (sizes[tile] > 0) canvas.drawLines(snapshot[tile],0,sizes[tile],stroke);
            }
            return true;
        }
        private Bitmap buildMask(int radius, float[][] snapshot, int[] sizes, Paint stroke) {
            if (requestedRadius != radius) return null;
            Bitmap bitmap = Bitmap.createBitmap(SIDE,SIDE,Bitmap.Config.ALPHA_8);
            Canvas canvas = mapCanvas(bitmap);
            int segments = 0;
            for (int size : sizes) segments += size / 4;
            float radiusPixels = radius * pixelsPerMetre * SIDE / Atlas.WORLD;
            if (segments >= 4096 && radiusPixels >= 8 && TrailCoverage.available()) {
                Paint centre = new Paint(stroke);
                centre.setAntiAlias(false);
                centre.setStrokeWidth(1.5f * Atlas.WORLD / SIDE);
                if (!drawSnapshot(canvas,snapshot,sizes,centre,radius)) return null;
                if (TrailCoverage.expandMask(bitmap,radiusPixels)) return bitmap;
                bitmap.eraseColor(Color.TRANSPARENT);
            }
            return drawSnapshot(canvas,snapshot,sizes,stroke,radius) ? bitmap : null;
        }
        private void prepareCoverage(int radius) {
            requestedRadius = radius;
            if (building || radius == maskRadius) return;
            building = true;
            // Coordinates are append-only. A snapshot shares only the already-written prefixes.
            float[][] snapshot = lines.clone();
            int[] sizes = counts.clone();
            Paint stroke = new Paint(marker);
            stroke.setStrokeWidth(2f * radius * pixelsPerMetre);
            builder.execute(() -> {
                try {
                    Bitmap bitmap = buildMask(radius,snapshot,sizes,stroke);
                    main.post(() -> publishMask(bitmap,radius,sizes,stroke));
                } catch (RuntimeException | OutOfMemoryError error) {
                    // Retain the last complete map until a visible view requests another draw.
                    main.postDelayed(() -> {
                        building = false;
                        if (requestedRadius != 0) redraw.run();
                    },2000);
                }
            });
        }
        private void publishMask(Bitmap bitmap, int radius, int[] sizes, Paint stroke) {
            building = false;
            if (requestedRadius == 0) return;
            if (bitmap == null || requestedRadius != radius) {
                prepareCoverage(requestedRadius);
                return;
            }
            Canvas target = mapCanvas(bitmap);
            // Include real fixes that arrived while the snapshot was on the worker.
            for (int i = 0; i < lines.length; i++) {
                int added = counts[i] - sizes[i];
                if (added > 0) target.drawLines(lines[i],sizes[i],added,stroke);
            }
            marker.setStrokeWidth(stroke.getStrokeWidth());
            coverage = target;
            mask = bitmap;
            maskRadius = radius;
            redraw.run();
        }
        void draw(Canvas canvas, float left, float top, float zoom, float density,
                  MapAppearance style, TrailRaster raster) {
            if (!style.showCoverage) requestedRadius = 0;
            if (bounds.isEmpty() || !style.showLine) raster.clear();
            if (bounds.isEmpty() || (!style.showLine && !style.showCoverage)) return;
            canvas.save();
            canvas.translate(left,top);
            canvas.scale(zoom,zoom);
            if (style.showCoverage) {
                prepareCoverage(style.sizes[MapAppearance.COVERAGE]);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(style.coverageColor());
                if (mask != null) canvas.drawBitmap(mask,null,area,paint);
            }
            if (style.showLine) raster.draw(canvas, this, zoom, density, style, redraw);
            canvas.restore();
        }
    }
}
