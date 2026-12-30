package app.apbettermap.mobile;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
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
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor io;
    private final ArrayList<TrailRecorder.Segment> pending = new ArrayList<>();
    final KiboTracker special = new KiboTracker();
    private final HashMap<Long,KiboTracker.Mark> dirty = new HashMap<>();
    private final Set<Runnable> viewers = new HashSet<>();
    private final Runnable save = this::flush;
    private Layer[] layers;
    private boolean warned;
    boolean showLine, showCoverage, showSpecial;
    MapAppearance style;

    TrailStore(Context app, Executor io, String dbName) {
        super(app,dbName,null,2);
        this.app = app;
        this.io = io;
        var prefs = app.getSharedPreferences("atlas",Context.MODE_PRIVATE);
        showLine = prefs.getBoolean("showLine",true);
        showCoverage = prefs.getBoolean("showCoverage",true);
        showSpecial = prefs.getBoolean("showSpecial",true);
        style = new MapAppearance(prefs);
        io.execute(this::load);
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
        Layer[] saved = new Layer[TerrainMatcher.REGIONS.length];
        for (int i = 0; i < saved.length; i++) saved[i] = new Layer(i);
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
            layers = saved;
            var prefs = app.getSharedPreferences("atlas",Context.MODE_PRIVATE);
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
        app.getSharedPreferences("atlas",Context.MODE_PRIVATE).edit().putBoolean("specialDone_"+id,done).apply();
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
        if (layers != null) layers[segment.region].add(segment);
        if (pending.isEmpty()) main.postDelayed(save,SAVE_DELAY);
        pending.add(segment);
        changed();
    }

    void flush() {
        if (layers == null || (pending.isEmpty() && dirty.isEmpty())) return;
        main.removeCallbacks(save);
        ArrayList<TrailRecorder.Segment> batch = new ArrayList<>(pending);
        ArrayList<KiboTracker.Mark> points = new ArrayList<>(dirty.values());
        pending.clear();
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
                    pending.addAll(0,batch);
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
        private static final int SIDE = 1024;
        private static final int CHUNK = 1024;
        private static final int COLUMNS = Atlas.WORLD / CHUNK;
        private static final int CHUNK_PAD = 200;
        private final Path[] lines = new Path[COLUMNS*COLUMNS];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect area = new Rect(0,0,Atlas.WORLD,Atlas.WORLD);
        private Bitmap mask;
        private Canvas coverage;
        private final float pixelsPerMetre;
        private int maskRadius;
        final Rect bounds = new Rect();

        Layer(int region) {
            pixelsPerMetre = 1f / KiboTracker.metresPerPixel(region);
            marker.setStyle(Paint.Style.STROKE);
            marker.setStrokeCap(Paint.Cap.ROUND);
            marker.setColor(Color.WHITE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }
        void add(TrailRecorder.Segment s) {
            if (s.x0 < 0 || s.x0 >= Atlas.WORLD || s.y0 < 0 || s.y0 >= Atlas.WORLD
                    || s.x1 < 0 || s.x1 >= Atlas.WORLD || s.y1 < 0 || s.y1 >= Atlas.WORLD) return;
            if (coverage != null) {
                coverage.drawLine(s.x0,s.y0,s.x1,s.y1,marker);
                coverage.drawPoint(s.x1,s.y1,marker);
            }
            int tile = (s.y0/CHUNK)*COLUMNS + s.x0/CHUNK;
            if (lines[tile] == null) lines[tile] = new Path();
            lines[tile].moveTo(s.x0,s.y0);
            // A stationary pair still leaves a visible dot with a round cap.
            lines[tile].lineTo(s.x1 == s.x0 && s.y1 == s.y0 ? s.x1+.1f : s.x1, s.y1);
            bounds.union(s.x0,s.y0,s.x0+1,s.y0+1);
            bounds.union(s.x1,s.y1,s.x1+1,s.y1+1);
        }
        private void prepareCoverage(int radius) {
            if (radius == maskRadius) return;
            // Keep the actual route as the source of truth. Changing the estimated
            // radius rebuilds this one-byte-per-pixel preview without altering history.
            if (mask == null) {
                mask = Bitmap.createBitmap(SIDE,SIDE,Bitmap.Config.ALPHA_8);
                coverage = new Canvas(mask);
                float scale = (float) SIDE / Atlas.WORLD;
                coverage.scale(scale,scale);
            } else mask.eraseColor(Color.TRANSPARENT);
            marker.setStrokeWidth(2f * radius * pixelsPerMetre);
            for (Path line : lines) if (line != null) coverage.drawPath(line,marker);
            maskRadius = radius;
        }
        void draw(Canvas canvas, float left, float top, float zoom, float density, boolean showLine,
                  boolean showCoverage, MapAppearance style) {
            if (bounds.isEmpty() || (!showLine && !showCoverage)) return;
            canvas.save();
            canvas.translate(left,top);
            canvas.scale(zoom,zoom);
            if (showCoverage) {
                prepareCoverage(style.sizes[MapAppearance.COVERAGE]);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(style.coverageColor());
                canvas.drawBitmap(mask,null,area,paint);
            }
            if (showLine) {
                paint.setStyle(Paint.Style.STROKE);
                float width = style.sizes[MapAppearance.TRACK] * .1f;
                for (int i = 0; i < lines.length; i++) {
                    if (lines[i] == null) continue;
                    int x = (i%COLUMNS)*CHUNK, y = (i/COLUMNS)*CHUNK;
                    if (canvas.quickReject(x-CHUNK_PAD,y-CHUNK_PAD,x+CHUNK+CHUNK_PAD,y+CHUNK+CHUNK_PAD,Canvas.EdgeType.AA)) continue;
                    paint.setColor(0xdd0a413c);
                    paint.setStrokeWidth((width + 2.1f) * density / zoom);
                    canvas.drawPath(lines[i],paint);
                    paint.setColor(style.colors[MapAppearance.TRACK]);
                    paint.setStrokeWidth(width * density / zoom);
                    canvas.drawPath(lines[i],paint);
                }
            }
            canvas.restore();
        }
    }
}
