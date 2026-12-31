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
    static final int ARROW = 4;
    static final String FINISH_RADIUS = "finishRadius";
    static final int MIN_FINISH = 5, MAX_FINISH = 40, DEFAULT_FINISH = 14;
    int shape = ARROW;
    boolean showLine = true, showCoverage = true, predict = true;
    int areaOpacity = 47;
    int finishRadius = DEFAULT_FINISH;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();

    MapAppearance() { }
    MapAppearance(SharedPreferences prefs) {
        for (int i = 0; i < KEYS.length; i++) {
            colors[i] = prefs.getInt(KEYS[i] + "Color", colors[i]) | 0xff000000;
            sizes[i] = Math.max(MIN[i], Math.min(MAX[i], prefs.getInt(SIZES[i], sizes[i])));
        }
        shape = Math.max(0, Math.min(ARROW, prefs.getInt("playerShape", ARROW)));
        showLine = prefs.getBoolean("showLine",true);
        showCoverage = prefs.getBoolean("showCoverage",true);
        predict = prefs.getBoolean("predictMotion",true);
        areaOpacity = Math.max(5, Math.min(100, prefs.getInt("coverageOpacity", areaOpacity)));
        finishRadius = Math.max(MIN_FINISH,Math.min(MAX_FINISH,prefs.getInt(FINISH_RADIUS,DEFAULT_FINISH)));
    }

    void apply(Atlas atlas, MapAppearance original) {
        // Another window may have saved unrelated settings while the editor was open.
        SharedPreferences.Editor edit = atlas.prefs.edit();
        for (int i = 0; i < KEYS.length; i++) {
            if (original == null || colors[i] != original.colors[i]) edit.putInt(KEYS[i] + "Color", colors[i]);
            if (original == null || sizes[i] != original.sizes[i]) edit.putInt(SIZES[i], sizes[i]);
        }
        if (original == null || shape != original.shape) edit.putInt("playerShape", shape);
        if (original == null || areaOpacity != original.areaOpacity) edit.putInt("coverageOpacity", areaOpacity);
        if (original == null || showLine != original.showLine) edit.putBoolean("showLine",showLine);
        if (original == null || showCoverage != original.showCoverage) edit.putBoolean("showCoverage",showCoverage);
        if (original == null || predict != original.predict) edit.putBoolean("predictMotion",predict);
        if (original == null || finishRadius != original.finishRadius) edit.putInt(FINISH_RADIUS,finishRadius);
        edit.apply();
        atlas.trails.style = new MapAppearance(atlas.prefs);
        atlas.trails.changed();
    }

    int coverageColor() {
        return (colors[COVERAGE] & 0x00ffffff) | (Math.round(areaOpacity * 2.55f) << 24);
    }

    void drawPlayer(Canvas canvas, float x, float y, float density, float heading, float aheadX, float aheadY) {
        float r = sizes[PLAYER] * density / 2;
        int color = colors[PLAYER];
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(color);
        if (predict && (aheadX != 0 || aheadY != 0)) {
            for (int i = 1; i <= 3; i++) {
                ink.setAlpha(248 - 42 * i);
                canvas.drawCircle(x + i * aheadX / 3, y + i * aheadY / 3, (3f - i * .4f) * density, ink);
            }
        }
        ink.setAlpha(94);
        canvas.drawCircle(x, y, 1.9f * r, ink);
        ink.setStrokeJoin(Paint.Join.ROUND);
        ink.setStrokeCap(Paint.Cap.ROUND);
        outline.rewind();
        int symbol = shape == ARROW && !Float.isFinite(heading) ? 0 : shape;
        boolean arrow = symbol == ARROW;
        if (arrow) {
            canvas.save();
            canvas.rotate(heading, x, y);
        }
        switch (symbol) {
            case ARROW -> {
                outline.moveTo(x, y - r * 1.25f);
                outline.lineTo(x + r * .88f, y + r);
                outline.lineTo(x, y + r * .54f);
                outline.lineTo(x - r * .88f, y + r);
                outline.close();
            }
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
        if (arrow) canvas.restore();
    }
}
