package app.apbettermap.mobile;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

/** Display preferences shared by the atlas and the floating map. */
final class MapAppearance {
    static final int TRACK = 0, COVERAGE = 1, GUIDE = 2, PLAYER = 3;
    private static final String[] KEYS = {"path", "area", "guide", "player"};
    private static final String[] SIZES = {"trackWidth", "trailRadius", "guideWidth", "playerSize"};
    static final int[] MIN = {5, 5, 5, 8};
    static final int[] MAX = {100, 150, 100, 38};
    final int[] colors = {0xffffd66b, 0xff37e6cc, 0xff47ccff, 0xff008b83};
    // Line widths in tenths of a dp, footprint radius in metres, cursor diameter in dp.
    final int[] sizes = {24, 35, 32, 16};
    int shape;
    int areaOpacity = 47;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();

    MapAppearance() { }
    MapAppearance(SharedPreferences prefs) {
        for (int i = 0; i < KEYS.length; i++) {
            colors[i] = prefs.getInt(KEYS[i] + "Color", colors[i]) | 0xff000000;
            sizes[i] = Math.max(MIN[i], Math.min(MAX[i], prefs.getInt(SIZES[i], sizes[i])));
        }
        shape = Math.max(0, Math.min(3, prefs.getInt("playerShape", 0)));
        areaOpacity = Math.max(5, Math.min(100, prefs.getInt("coverageOpacity", areaOpacity)));
    }

    void apply(Atlas atlas) {
        SharedPreferences.Editor edit = atlas.prefs.edit();
        for (int i = 0; i < KEYS.length; i++) {
            edit.putInt(KEYS[i] + "Color", colors[i]).putInt(SIZES[i], sizes[i]);
        }
        edit.putInt("playerShape", shape).putInt("coverageOpacity", areaOpacity).apply();
        atlas.trails.style = this;
        atlas.trails.changed();
    }

    int coverageColor() {
        return (colors[COVERAGE] & 0x00ffffff) | (Math.round(areaOpacity * 2.55f) << 24);
    }

    void drawPlayer(Canvas canvas, float x, float y, float density) {
        float r = sizes[PLAYER] * density / 2;
        int color = colors[PLAYER];
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(color);
        ink.setAlpha(94);
        canvas.drawCircle(x, y, 1.9f * r, ink);
        ink.setStrokeJoin(Paint.Join.ROUND);
        ink.setStrokeCap(Paint.Cap.ROUND);
        outline.rewind();
        switch (shape) {
            case 1 -> outline.addCircle(x, y, r * .85f, Path.Direction.CW);
            case 2 -> {
                outline.moveTo(x - r, y);
                outline.lineTo(x + r, y);
                outline.moveTo(x, y - r);
                outline.lineTo(x, y + r);
            }
            case 3 -> {
                outline.moveTo(x, y - r);
                outline.lineTo(x + r, y);
                outline.lineTo(x, y + r);
                outline.lineTo(x - r, y);
                outline.close();
            }
            default -> outline.addCircle(x, y, r * .78f, Path.Direction.CW);
        }
        boolean stroke = shape == 1 || shape == 2;
        int edge = Color.luminance(color) > .58f ? Ui.DARK : Color.WHITE;
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth((stroke ? r * .36f : 0) + density * 3.6f);
        ink.setColor(edge);
        canvas.drawPath(outline, ink);
        ink.setColor(color);
        ink.setStrokeWidth(r * .36f);
        if (!stroke) ink.setStyle(Paint.Style.FILL);
        canvas.drawPath(outline, ink);
    }
}
