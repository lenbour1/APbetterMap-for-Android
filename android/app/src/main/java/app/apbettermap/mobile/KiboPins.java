package app.apbettermap.mobile;

import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

/** Draw the user's badge above its map anchor. Arrows record a bearing, never a fixed range. */
final class KiboPins {
    private static final int PLUM = 0xff48245d, GOLD = 0xffffd66b;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float density, radius;
    private final Path tip = new Path();
    private final Path arrow = new Path();
    private final TrailStore store;
    private final boolean mini;

    KiboPins(Atlas atlas, float density, boolean mini) {
        this.density = density;
        this.mini = mini;
        store = atlas.trails;
        radius = (mini ? 10 : 15) * density;
        BitmapShader icon = new BitmapShader(atlas.specialIcon,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        Matrix scale = new Matrix();
        scale.setScale(radius/15f,radius/15f);
        scale.postTranslate(-radius,-radius);
        icon.setLocalMatrix(scale);
        badge.setShader(icon);
        tip.moveTo(-radius*.64f,-radius*.68f);
        tip.lineTo(0,radius*.08f);
        tip.lineTo(radius*.64f,-radius*.68f);
        tip.close();
        arrow.moveTo(-radius*.22f,-radius*.43f);
        arrow.lineTo(radius*.57f,0);
        arrow.lineTo(-radius*.22f,radius*.43f);
        arrow.close();
        brush.setStrokeCap(Paint.Cap.ROUND);
    }

    private boolean visible(KiboTracker.Mark m, int region, boolean hideDone) {
        return m.region == region && (!hideDone || !store.special.completed.contains(m.id));
    }

    private float scale(float zoom) {
        return mini ? 1f : Math.max(.49f,Math.min(1f,zoom/(density*.18f)));
    }
    private boolean sideways(KiboTracker.Mark mark) {
        return mark.bearing() && Math.abs(mark.y-mark.fromY) > Math.abs(mark.x-mark.fromX);
    }

    KiboTracker.Mark at(float x, float y, float zoom, int region, boolean hideDone) {
        if (!store.showSpecial) return null;
        float size = scale(zoom)*radius;
        float closest = Math.max(19*density,size*1.52f);
        KiboTracker.Mark nearest = null;
        for (var point : store.special.marks) {
            if (!visible(point,region,hideDone)) continue;
            float dx = (point.x-x)*zoom, dy = (point.y-y)*zoom;
            if (sideways(point)) dx += size*1.35f;
            else dy -= size*1.35f;
            float d = (float) Math.hypot(dx,dy);
            if (d < closest) {
                closest = d;
                nearest = point;
            }
        }
        return nearest;
    }

    void draw(Canvas canvas, int region, float left, float top, float zoom, boolean hideDone) {
        if (!store.showSpecial) return;
        float scale = scale(zoom);
        for (var mark : store.special.marks) {
            if (!visible(mark,region,hideDone)) continue;
            float x = left + mark.x*zoom, y = top + mark.y*zoom;
            float dx = (mark.x-mark.fromX)*zoom, dy = (mark.y-mark.fromY)*zoom;
            float pad = radius*3;
            if (x < -pad || y < -pad || x > canvas.getWidth()+pad || y > canvas.getHeight()+pad) continue;
            canvas.save();
            canvas.translate(x,y);
            canvas.scale(scale,scale);
            if (mark.bearing()) {
                canvas.save();
                canvas.rotate((float) Math.toDegrees(Math.atan2(dy,dx)));
                float end = radius*1.55f;
                float start = Math.max(-3*radius,-(float)Math.hypot(dx,dy)/scale);
                brush.setColor(PLUM);
                float width = store.style.sizes[MapAppearance.GUIDE] * .1f;
                brush.setStrokeWidth((width + 2.5f) * density);
                canvas.drawLine(start,0,end,0,brush);
                brush.setColor(store.style.colors[MapAppearance.GUIDE]);
                brush.setStrokeWidth(width * density);
                canvas.drawLine(start,0,end,0,brush);
                canvas.translate(end,0);
                brush.setColor(PLUM);
                brush.setStrokeWidth(2.5f * density);
                brush.setStyle(Paint.Style.STROKE);
                canvas.drawPath(arrow,brush);
                brush.setStyle(Paint.Style.FILL);
                brush.setColor(store.style.colors[MapAppearance.GUIDE]);
                canvas.drawPath(arrow,brush);
                canvas.restore();
            } else {
                brush.setColor(PLUM);
                canvas.drawCircle(0,0,(mini ? 3 : 4)*density,brush);
                brush.setColor(GOLD);
                canvas.drawCircle(0,0,2*density,brush);
            }
            brush.setColor(PLUM);
            if (sideways(mark)) canvas.rotate(90);
            canvas.drawPath(tip,brush);
            canvas.translate(0,-radius*1.35f);
            if (sideways(mark)) canvas.rotate(-90);
            canvas.drawCircle(0,0,radius+3*density,brush);
            boolean done = store.special.completed.contains(mark.id);
            brush.setColor(done ? Color.WHITE : GOLD);
            canvas.drawCircle(0,0,radius+1.5f*density,brush);
            badge.setAlpha(done ? 135 : 255);
            canvas.drawCircle(0,0,radius,badge);
            canvas.restore();
        }
    }
}
