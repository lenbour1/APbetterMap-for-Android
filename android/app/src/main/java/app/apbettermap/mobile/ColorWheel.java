package app.apbettermap.mobile;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.IntConsumer;

/** Hue runs clockwise. Distance from the center sets saturation. */
final class ColorWheel extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] hsv = new float[3];
    private IntConsumer pick;
    private final float density;
    private Shader hue, saturation;
    private float cx, cy, radius;

    ColorWheel(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setContentDescription("色盘，拖动选色，也可调整下方 RGB 滑块");
        setClickable(true);
    }
    void setOnColorChanged(IntConsumer listener) { pick = listener; }
    void setColor(int argb) {
        Color.colorToHSV(argb, hsv);
        invalidate();
    }
    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        cx = w / 2f;
        cy = h / 2f;
        radius = Math.max(1, Math.min(cx, cy) - 9 * density);
        hue = new SweepGradient(cx, cy, new int[]{Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN,
                Color.BLUE, Color.MAGENTA, Color.RED}, null);
        saturation = new RadialGradient(cx, cy, radius, Color.WHITE, 0x00ffffff, Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(hue);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setShader(saturation);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setShader(null);
        double angle = Math.toRadians(hsv[0]);
        float x = cx + (float)Math.cos(angle) * hsv[1] * radius;
        float y = cy + (float)Math.sin(angle) * hsv[1] * radius;
        paint.setColor(Color.HSVToColor(hsv));
        canvas.drawCircle(x, y, density * 7, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(4 * density);
        canvas.drawCircle(x, y, density * 7, paint);
        paint.setColor(Ui.INK);
        paint.setStrokeWidth(1.6f * density);
        canvas.drawCircle(x, y, density * 7, paint);
    }
    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        float dx = event.getX() - cx, dy = event.getY() - cy;
        float distance = (float)Math.hypot(dx, dy);
        if (action == MotionEvent.ACTION_DOWN) {
            if (distance > radius + 8 * density) return false;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            getParent().requestDisallowInterceptTouchEvent(false);
            if (action == MotionEvent.ACTION_CANCEL) return true;
            performClick();
        }
        hsv[0] = (float)((Math.toDegrees(Math.atan2(dy, dx)) + 360) % 360);
        hsv[1] = Math.min(1, distance / radius);
        hsv[2] = 1;
        if (pick != null) pick.accept(Color.HSVToColor(hsv));
        return true;
    }
}
