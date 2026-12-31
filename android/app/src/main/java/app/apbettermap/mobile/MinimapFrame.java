package app.apbettermap.mobile;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.widget.FrameLayout;

import static app.apbettermap.mobile.Ui.dp;

/** Draws the border in the map's own bounds. No extra strip below the map intercepts touches. */
final class MinimapFrame extends FrameLayout {
    static final int WIDE = 0, SQUARE = 1, ROUND = 2;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pixels = new Paint(0);
    private final Rect bounds = new Rect();
    private Bitmap border;
    private final Paint letters = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path contour = new Path();
    private final Path grips = new Path();
    private final float density;
    private int style;
    private boolean handlesVisible = true;
    private int theme;

    MinimapFrame(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
        letters.setTypeface(Typeface.DEFAULT_BOLD);
        letters.setTextAlign(Paint.Align.CENTER);
        letters.setTextSize(dp(context,14));
        letters.setStrokeJoin(Paint.Join.ROUND);
        letters.setStrokeWidth(3*density);
        setContentDescription("轻点地图显示或隐藏菜单，拖动地图移动，拖动左下角或右下角调整大小");
    }

    void setStyle(int value) {
        if (style == value) return;
        style = value;
        outline(getWidth(),getHeight());
        invalidate();
    }

    void setTheme(int value) {
        if (theme == value) return;
        theme = value;
        outline(getWidth(), getHeight());
        invalidate();
    }

    void setHandlesVisible(boolean visible) {
        if (handlesVisible == visible) return;
        handlesVisible = visible;
        invalidate();
    }

    int resizeSide(float x, float y) {
        float zone = Math.max(38*density,style == ROUND ? getWidth()*.25f : 0);
        zone = Math.min(zone,Math.min(getWidth()*.36f,getHeight()*.48f));
        if (y < getHeight()-zone) return 0;
        if (x < zone) return -1;
        if (x > getWidth()-zone) return 1;
        return 0;
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        outline(w,h);
    }

    private void outline(int w, int h) {
        contour.rewind();
        grips.rewind();
        bounds.set(0, 0, w, h);
        border = null;
        if (w == 0 || h == 0) return;
        if (theme != PixelSkin.DEFAULT) border = LeafBorder.create(w, h, density, style == ROUND, theme);
        float inset = density * (border != null ? 6f : 1.45f);
        RectF rect = new RectF(inset,inset,w-inset,h-inset);
        if (style == ROUND) {
            contour.addOval(rect,Path.Direction.CW);
            rect.inset(4*density,4*density);
            float sweep = Math.min(24f, 2900*density/w);
            grips.addArc(rect,45-sweep/2,sweep);
            grips.addArc(rect,135-sweep/2,sweep);
        } else {
            float r = density * (border != null ? 7 : style == WIDE ? 11 : 5);
            contour.addRoundRect(rect,r,r,Path.Direction.CW);
            float pad = 6*density, len = 16*density;
            grips.moveTo(pad,h-pad-len);
            grips.quadTo(pad,h-pad,pad+len,h-pad);
            grips.moveTo(w-pad,h-pad-len);
            grips.quadTo(w-pad,h-pad,w-pad-len,h-pad);
        }
    }

    private void stroke(Canvas canvas, Path path, int color, float thickness) {
        line.setColor(color);
        line.setStrokeWidth(density*thickness);
        canvas.drawPath(path,line);
    }

    private void direction(Canvas canvas, String label, float x, float y, int color) {
        float baseline = y-(letters.ascent()+letters.descent())*.5f;
        letters.setStyle(Paint.Style.STROKE);
        letters.setColor(0xff102524);
        canvas.drawText(label,x,baseline,letters);
        letters.setStyle(Paint.Style.FILL);
        letters.setColor(color);
        canvas.drawText(label,x,baseline,letters);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.clipPath(contour);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
        if (border != null) {
            canvas.drawBitmap(border, null, bounds, pixels);
        } else {
            stroke(canvas,contour,0xff142825,2.9f);
            stroke(canvas,contour,0xffeedeb9,.85f);
        }
        if (style != WIDE) {
            float edge = (border != null ? 17 : 11) * density;
            float x = getWidth()*.5f, y = getHeight()*.5f;
            direction(canvas,"N",x,edge,0xffffd86a);
            direction(canvas,"S",x,getHeight()-edge,Color.WHITE);
            direction(canvas,"W",edge,y,Color.WHITE);
            direction(canvas,"E",getWidth()-edge,y,Color.WHITE);
        }
        if (handlesVisible) {
            stroke(canvas,grips,0xdd0f2826,5);
            stroke(canvas,grips,Color.WHITE,2.8f);
        }
    }
}
