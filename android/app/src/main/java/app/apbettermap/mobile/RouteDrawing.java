package app.apbettermap.mobile;

import android.graphics.*;
import java.util.List;
import app.apbettermap.mobile.RouteFiles.Line;

/** Only rebuild a path when the next waypoint changes. Pan and zoom use canvas transforms. */
final class RouteDrawing {
    private final RouteGuide guide;
    private final TrailStore trails;
    private final boolean mini;
    private final float density;
    private final Path past = new Path(), future = new Path(), arrow = new Path();
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint caption = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF label = new RectF();
    private Line cached;
    private int at = -1;

    RouteDrawing(Atlas atlas, boolean mini, float density) {
        this.guide = atlas.guide;
        this.trails = atlas.trails;
        this.mini = mini;
        this.density = density;
        brush.setStrokeJoin(Paint.Join.ROUND);
        brush.setStrokeCap(Paint.Cap.ROUND);
        caption.setTextSize(density * 14);
        caption.setTextAlign(Paint.Align.CENTER);
        caption.setTypeface(Typeface.DEFAULT_BOLD);
        caption.setColor(Color.WHITE);
        arrow.moveTo(8 * density, 0);
        arrow.lineTo(-5 * density, -6 * density);
        arrow.lineTo(-2 * density, 0);
        arrow.lineTo(-5 * density, 6 * density);
        arrow.close();
    }
    private void rebuild(Line line) {
        cached = line;
        at = guide.index();
        past.rewind();
        future.rewind();
        List<PointF> points = line.points;
        for (int i = 0; i < points.size(); i++) {
            PointF p = points.get(i);
            if (i == 0) past.moveTo(p.x, p.y);
            else if (i < at) past.lineTo(p.x, p.y);
            if (i == Math.max(0, at - 1)) future.moveTo(p.x, p.y);
            else if (i >= at) future.lineTo(p.x, p.y);
        }
    }
    private float width() { return trails.style.sizes[MapAppearance.GUIDE] * density / 10; }
    private int color() { return trails.style.colors[MapAppearance.GUIDE]; }
    private int edge() { return Color.luminance(color()) < .15f ? 0xe6ffffff : 0xe6122e34; }

    void path(Canvas canvas, int region, float left, float top, float zoom) {
        Line line = guide.line();
        if (line == null || line.region != region) {
            cached = null;
            return;
        }
        if (cached != line || at != guide.index()) rebuild(line);
        canvas.save();
        canvas.translate(left, top);
        canvas.scale(zoom, zoom);
        brush.setStyle(Paint.Style.STROKE);
        brush.setColor(edge());
        brush.setStrokeWidth((width() + 2 * density) / zoom);
        canvas.drawPath(future, brush);
        brush.setStrokeWidth(width() / zoom);
        brush.setColor(color());
        brush.setAlpha(105);
        canvas.drawPath(past, brush);
        brush.setAlpha(guide.paused() ? 160 : 255);
        canvas.drawPath(future, brush);
        canvas.restore();
    }

    void target(Canvas canvas, int region, float left, float top, float zoom, TerrainMatcher.Fix fix, float insets) {
        Line line = guide.line();
        if (line == null) return;
        int w = canvas.getWidth(), h = canvas.getHeight();
        if (line.region == region && !guide.done()) {
            PointF finish = line.points.get(line.points.size()-1);
            float radius = guide.finishRadius()/KiboTracker.metresPerPixel(region)*zoom;
            float endX = left+finish.x*zoom, endY = top+finish.y*zoom;
            brush.setStyle(Paint.Style.FILL);
            brush.setColor(color());
            brush.setAlpha(45);
            canvas.drawCircle(endX,endY,radius,brush);
            brush.setStyle(Paint.Style.STROKE);
            brush.setColor(edge());
            brush.setStrokeWidth(4*density);
            canvas.drawCircle(endX,endY,radius,brush);
            brush.setColor(color());
            brush.setStrokeWidth(2*density);
            canvas.drawCircle(endX,endY,radius,brush);
            PointF p = line.points.get(guide.index());
            float tx = left + p.x * zoom, ty = top + p.y * zoom;
            boolean drawTarget = true;
            if (!guide.paused() && fix != null && fix.region == region) {
                float x = left + fix.x * zoom, y = top + fix.y * zoom;
                float dx = tx - x, dy = ty - y;
                float distance = (float)Math.hypot(dx, dy);
                brush.setStyle(Paint.Style.STROKE);
                brush.setColor(edge());
                brush.setStrokeWidth(width() + 2 * density);
                canvas.drawLine(x, y, tx, ty, brush);
                brush.setColor(color());
                brush.setStrokeWidth(width());
                canvas.drawLine(x, y, tx, ty, brush);
                // At low zoom a nearby waypoint sits inside the player. Keep its bearing visible.
                float clearance = (trails.style.sizes[MapAppearance.PLAYER] * .5f + 9) * density;
                drawTarget = distance > clearance;
                if (distance > .01f) {
                    canvas.save();
                    canvas.translate(x, y);
                    canvas.rotate((float)Math.toDegrees(Math.atan2(dy, dx)));
                    float offset = Math.max(clearance, Math.min(distance - 17 * density,
                            Math.min(Math.min(w, h) * .32f, density * 58)));
                    if (offset < distance && distance < offset + 17 * density) offset = distance + 14 * density;
                    canvas.translate(offset, 0);
                    brush.setColor(edge());
                    brush.setStrokeWidth(3 * density);
                    canvas.drawPath(arrow, brush);
                    brush.setStyle(Paint.Style.FILL);
                    brush.setColor(color());
                    canvas.drawPath(arrow, brush);
                    canvas.restore();
                }
            }
            if (drawTarget) {
                brush.setStyle(Paint.Style.FILL);
                brush.setColor(edge());
                canvas.drawCircle(tx, ty, 8 * density, brush);
                brush.setColor(color());
                canvas.drawCircle(tx, ty, 6 * density, brush);
                brush.setColor(edge());
                canvas.drawCircle(tx, ty, 2.5f * density, brush);
            }
        }
        String text = guide.summary(fix);
        float topY = insets + 74 * density;
        float half = caption.measureText(text) * .5f + 10 * density;
        float center = 14 * density + half;
        if (mini) {
            if (h < density * 94 || half * 2 > w * .7f) {
                int distance = guide.distance(fix);
                if (guide.done()) text = "已完成";
                else if (guide.paused()) text = "暂停";
                else if (distance >= 0) text = distance + " 米";
                else text = fix == null ? "待定位" : Atlas.NAMES[line.region];
                half = caption.measureText(text) * .5f + 6 * density;
            }
            center = w / 2f;
            topY = Math.min(h * .17f, 23 * density);
            if (h < density * 115 && trails.style.sizes[MapAppearance.PLAYER] > 23) return;
        }
        label.set(center - half, topY, center + half, topY + 23 * density);
        brush.setColor(0xe8143334);
        brush.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(label, 9 * density, 9 * density, brush);
        canvas.drawText(text, center, label.centerY() - (caption.ascent() + caption.descent()) / 2, caption);
    }
}
