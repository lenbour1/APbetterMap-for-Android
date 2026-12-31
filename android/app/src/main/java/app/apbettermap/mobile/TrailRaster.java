package app.apbettermap.mobile;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** One viewport per map. Keep the recorded history off the hardware canvas. */
final class TrailRaster {
    private static final int DIRECT_LIMIT = 192;
    private static final int MERGE_AFTER = 64;
    private static final int MAX_PIXELS = 1_600_000;
    private static final Executor renderer = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private final Rect viewport = new Rect();
    private final Rect padded = new Rect();
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Snapshot visible;
    private volatile Snapshot pending;

    TrailRaster() {
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStyle(Paint.Style.STROKE);
    }

    void clear() {
        pending = null;
        visible = null;
    }

    void draw(Canvas canvas, TrailStore.Layer layer, float zoom, float density, MapAppearance style, Runnable redraw) {
        float width = style.sizes[MapAppearance.TRACK] * .1f * density / zoom;
        float outline = width + 2.1f * density / zoom;
        int color = style.colors[MapAppearance.TRACK];
        canvas.getClipBounds(viewport);
        padded.set(viewport);
        int padding = 1 + (int)Math.ceil(outline / 2);
        padded.inset(-padding,-padding);
        if (visible != null && !visible.matches(layer, width, outline, color)) clear();
        if (pending != null && !pending.matches(layer, width, outline, color)) pending = null;
        int segments = countIn(layer, null);
        if (segments <= DIRECT_LIMIT) {
            drawLive(canvas, layer, null, width, outline, color);
            return;
        }

        boolean covered = visible != null && visible.bounds.contains(viewport);
        boolean refresh = !covered || countIn(layer, visible.counts) >= MERGE_AFTER;
        if (refresh && pending == null) {
            Rect bounds = new Rect(viewport);
            int margin = (int)Math.ceil(100 / zoom);
            bounds.inset(-margin,-margin);
            Snapshot snapshot = new Snapshot(layer, bounds, width, outline, color, padding);
            pending = snapshot;
            renderer.execute(() -> render(snapshot, zoom, redraw));
        }
        if (visible != null) canvas.drawBitmap(visible.bitmap, null, visible.bounds, bitmapPaint);
        // Draw fixes recorded after the snapshot immediately, including during the first render.
        int[] baseline = covered ? visible.counts : pending.counts;
        drawLive(canvas, layer, baseline, width, outline, color);
    }

    private void render(Snapshot snapshot, float zoom, Runnable redraw) {
        if (pending != snapshot) return;
        Rect bounds = snapshot.bounds;
        float scale = Math.min(zoom, (float)Math.sqrt(MAX_PIXELS / ((double)bounds.width() * bounds.height())));
        try {
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1,Math.round(bounds.width()*scale)),
                    Math.max(1,Math.round(bounds.height()*scale)),Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.scale((float)bitmap.getWidth()/bounds.width(),(float)bitmap.getHeight()/bounds.height());
            canvas.translate(-bounds.left,-bounds.top);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < snapshot.counts.length; i++) {
                if (pending != snapshot) return;
                if (snapshot.lines[i] == null) continue;
                segmentBatch(canvas, paint, snapshot.lines[i], 0, snapshot.counts[i],
                        snapshot.width, snapshot.outline, snapshot.color);
            }
            snapshot.bitmap = bitmap;
            main.post(() -> {
                if (pending != snapshot) return;
                visible = snapshot;
                pending = null;
                redraw.run();
            });
        } catch (OutOfMemoryError error) {
            main.postDelayed(() -> {
                if (pending != snapshot) return;
                pending = null;
                redraw.run();
            }, 2000);
        }
    }

    private int countIn(TrailStore.Layer layer, int[] base) {
        int count = 0;
        for (int i = 0; i < layer.counts.length; i++) {
            if (layer.counts[i] == 0 || !Rect.intersects(padded, layer.extents[i])) continue;
            count += (layer.counts[i] - (base == null ? 0 : base[i])) / 4;
            if (count > DIRECT_LIMIT) break;
        }
        return count;
    }

    private void drawLive(Canvas canvas, TrailStore.Layer layer, int[] base, float width, float outline, int color) {
        for (int i = 0; i < layer.counts.length; i++) {
            int start = base == null ? 0 : base[i];
            int count = layer.counts[i] - start;
            if (count == 0 || !Rect.intersects(padded, layer.extents[i])) continue;
            segmentBatch(canvas, stroke, layer.lines[i], start, count, width, outline, color);
        }
    }

    private static void segmentBatch(Canvas canvas, Paint paint, float[] lines, int start, int count,
                             float width, float outline, int color) {
        paint.setColor(0xdd0a413c);
        paint.setStrokeWidth(outline);
        canvas.drawLines(lines,start,count,paint);
        paint.setColor(color);
        paint.setStrokeWidth(width);
        canvas.drawLines(lines,start,count,paint);
    }

    private static final class Snapshot {
        final TrailStore.Layer layer;
        final Rect bounds;
        final float width, outline;
        final int color;
        final int[] counts;
        final float[][] lines;
        Bitmap bitmap;

        Snapshot(TrailStore.Layer layer, Rect bounds, float width, float outline, int color, int padding) {
            this.layer = layer;
            this.bounds = bounds;
            this.width = width;
            this.outline = outline;
            this.color = color;
            counts = layer.counts.clone();
            lines = new float[counts.length][];
            Rect clip = new Rect(bounds);
            clip.inset(-padding, -padding);
            // Only the immutable prefix up to counts[i] is read on the worker.
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] > 0 && Rect.intersects(clip, layer.extents[i])) lines[i] = layer.lines[i];
            }
        }

        boolean matches(TrailStore.Layer data, float lineWidth, float edge, int tint) {
            return layer == data && width == lineWidth && outline == edge && color == tint;
        }
    }
}
