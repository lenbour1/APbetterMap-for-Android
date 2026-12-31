package app.apbettermap.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;

/** Original hand-drawn tile palette shared by the atlas controls and the floating map. */
final class PixelSkin extends Drawable {
    static final String UNLOCKED = "pixelUnlocked", ENABLED = "pixelEnabled";
    static final String FRAME = "pixelFrame";
    static final int DEFAULT = 0, LEAF = 1, TWIG_LEAF = 2;
    static final int CREAM = 0xfffff1c4, MOSS = 0xffb8f575, SKY = 0xff95eaff;
    static final int INDIGO = 0xff303d72, SLATE = 0xff3d4d85, JADE = 0xff246251, BERRY = 0xff843d52;
    static final int ROSE = 0xffff998e;
    private static final int INK = 0xff211a34, COPPER = 0xffad633e, GOLD = 0xffffc45a;
    private static final int WOOD = 0xff77402f;
    private static final int[] GRASS = {0xff398347, 0xff69bf48, MOSS, 0xff437d39, 0xff69bf48, 0xff96db41};
    private final Paint paint = new Paint();
    private final int unit, color;
    private int alpha = 255;

    static int selected(SharedPreferences prefs) {
        return prefs.getInt(FRAME, LEAF) == TWIG_LEAF ? TWIG_LEAF : LEAF;
    }

    static int activeFrame(SharedPreferences prefs) {
        return prefs.getBoolean(UNLOCKED, false) && prefs.getBoolean(ENABLED, false)
                ? selected(prefs) : DEFAULT;
    }

    static PixelSkin panel(Context context, int color) {
        return new PixelSkin(color, Math.max(1, Ui.dp(context, 1.5f)));
    }

    private PixelSkin(int color, int unit) {
        this.color = color;
        this.unit = unit;
    }

    static void toolbar(ViewGroup group, boolean active) {
        Context context = group.getContext();
        group.setBackground(active ? panel(context, INDIGO) : Ui.bg(context, Ui.PAPER, 18));
        group.setClipToOutline(!active);
        for (int i = 0; i < group.getChildCount(); i++) {
            View view = group.getChildAt(i);
            if (view instanceof ImageButton button) {
                if (active) button.setColorFilter(CREAM);
                else button.clearColorFilter();
            }
        }
    }

    private void box(Canvas c, int x, int y, int w, int h, int tint) {
        paint.setColor(tint);
        c.drawRect(x, y, x + w, y + h, paint);
    }

    @Override public void draw(Canvas c) {
        Rect bounds = getBounds();
        int w = Math.round(bounds.width() / (float) unit);
        int h = Math.round(bounds.height() / (float) unit);
        if (w < 8 || h < 8) return;
        int save = alpha == 255 ? c.save()
                : c.saveLayerAlpha(bounds.left,bounds.top,bounds.right,bounds.bottom,alpha);
        c.translate(bounds.left, bounds.top);
        c.scale(bounds.width() / (float) w, bounds.height() / (float) h);
        box(c, 0, 3, w, h - 6, INK);
        box(c, 1, 1, w - 2, h - 2, INK);
        box(c, 3, 0, w - 6, h, INK);
        box(c, 2, 2, w - 4, h - 4, COPPER);
        box(c, 3, 1, w - 6, 2, GOLD);
        box(c, 1, 3, 2, h - 6, GOLD);
        box(c, 3, h - 3, w - 6, 2, WOOD);
        box(c, 3, 3, w - 6, h - 6, INK);
        box(c, 4, 4, w - 8, h - 8, color);
        box(c, 4, 4, w - 8, 1, 0x40ffffff);
        box(c, 4, h - 5, w - 8, 1, 0x520c092a);
        if (color == INDIGO && w > 72) grass(c, w);
        c.restoreToCount(save);
    }

    private void grass(Canvas c, int width) {
        for (int x = 4; x < width - 4; x += 2) {
            int index = (x / 2 + x / 9) % GRASS.length;
            box(c, x, 1, 2, 2 + index % 2, 0xff245033);
            box(c, x, 1, 2, 1 + index % 2, GRASS[index]);
            if (index == 2 || index == 4) box(c, x, 0, 1, 1, MOSS);
        }
    }

    @Override public void setAlpha(int value) {
        alpha = Math.max(0,Math.min(255,value));
        invalidateSelf();
    }
    @Override public int getAlpha() { return alpha; }
    @Override public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
        invalidateSelf();
    }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
