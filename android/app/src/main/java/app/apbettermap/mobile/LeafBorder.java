package app.apbettermap.mobile;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;

/** Builds a transparent, low-resolution frame once per size and theme. */
final class LeafBorder {
    private static final int[] FOREST = {0xff04381c, 0xff08753b, 0xff14b85a, 0xff57ec83};
    private static final int[] SHADE = {0xff032a1b, 0xff075229, 0xff0a9140, 0xff19c05e};
    private static final int[] LIME = {0xff263913, 0xff558911, 0xff91c727, 0xffd6f154};
    private static final String[] LEAF = {
            "   0000", "  02320", " 022210", "021110 ", " 0000  "
    };
    private static final Bitmap GREEN_LEAF = sprite(LEAF, FOREST);
    private static final Bitmap DARK_LEAF = sprite(LEAF, SHADE);
    private static final Bitmap LIME_LEAF = sprite(LEAF, LIME);
    private static final Bitmap BUD = sprite(new String[]{"  000", " 0320", "0210 ", "00   "}, LIME);
    private static final float[] SCATTER = {0, .4f, -.2f, .65f, .08f, -.6f, .3f, -.33f, .15f};
    private final Paint paint = new Paint();
    private final Canvas canvas;
    private final float[] point = new float[2];
    private final float[] tangent = new float[2];

    static Bitmap create(int width, int height, float density, boolean round, int style) {
        int w = Math.max(30, Math.round(width / density));
        int h = Math.max(30, Math.round(height / density));
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        new LeafBorder(bitmap, round, style == PixelSkin.TWIG_LEAF);
        return bitmap;
    }

    private LeafBorder(Bitmap image, boolean round, boolean twigs) {
        canvas = new Canvas(image);
        int w = image.getWidth(), h = image.getHeight();
        RectF bounds = new RectF(6, 6, w - 6, h - 6);
        Path rim = new Path();
        if (round) rim.addOval(bounds, Path.Direction.CW);
        else rim.addRoundRect(bounds, 7, 7, Path.Direction.CW);
        PathMeasure path = new PathMeasure(rim, true);
        if (twigs) branch(path);
        else {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(FOREST[0]);
            paint.setStrokeWidth(6);
            canvas.drawPath(rim, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        float length = path.getLength();
        int count = Math.round(length / (twigs ? 10.2f : 3.8f));
        for (int i = 0; i < count; i++) {
            float variation = SCATTER[i % SCATTER.length];
            path.getPosTan(length * (i + .5f * variation) / count, point, tangent);
            int side = (i % 2 == 0) ? 1 : -1;
            float offset = side * (twigs ? 3.1f : 1.6f) + variation;
            float angle = (float) Math.toDegrees(Math.atan2(tangent[1], tangent[0]));
            float x = point[0] - tangent[1] * offset;
            float y = point[1] + tangent[0] * offset;
            if (twigs) {
                leaf(x, y, angle + side * 78 + variation * 40, BUD, 1.2f);
            } else {
                leaf(point[0], point[1], angle - 30, DARK_LEAF, 1.2f);
                leaf(x, y, angle + side * 66 + variation * 65, i % 5 == 0 ? DARK_LEAF : GREEN_LEAF, 1.24f);
            }
        }
        for (int i = 0; i < 3; i++) {
            float x = w * .72f + (i - 1) * 10;
            float y = h - 6;
            if (round) {
                double angle = 1.08 + (i - 1) * 10 / (double) bounds.width() * 2;
                x = bounds.centerX() + (float) Math.cos(angle) * bounds.width() / 2;
                y = bounds.centerY() + (float) Math.sin(angle) * bounds.height() / 2;
            }
            leaf(x, y, -16, twigs ? LIME_LEAF : GREEN_LEAF, 1.75f);
        }
    }

    private void branch(PathMeasure path) {
        Path stem = new Path();
        float length = path.getLength();
        int steps = Math.round(length / 3);
        for (int i = 0; i < steps; i++) {
            path.getPosTan(length * i / steps, point, tangent);
            float bend = (float) Math.sin(i * 1.64) * .63f + SCATTER[i % SCATTER.length] * .6f;
            float x = point[0] - tangent[1] * bend;
            float y = point[1] + tangent[0] * bend;
            if (i == 0) stem.moveTo(x, y);
            else stem.lineTo(x, y);
        }
        stem.close();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(3.8f);
        paint.setColor(0xff39212c);
        canvas.drawPath(stem, paint);
        paint.setStrokeWidth(2.2f);
        paint.setColor(0xff8c5261);
        canvas.drawPath(stem, paint);
        paint.setStrokeWidth(1);
        paint.setColor(0xffc17b81);
        canvas.translate(-.6f, -.6f);
        canvas.drawPath(stem, paint);
        canvas.translate(.6f, .6f);
        paint.setStyle(Paint.Style.FILL);
    }

    private static Bitmap sprite(String[] shape, int[] palette) {
        Bitmap bitmap = Bitmap.createBitmap(shape[0].length(), shape.length, Bitmap.Config.ARGB_8888);
        for (int row = 0; row < shape.length; row++) {
            String pixels = shape[row];
            for (int col = 0; col < pixels.length(); col++) {
                char index = pixels.charAt(col);
                if (index != ' ') bitmap.setPixel(col, row, palette[index - '0']);
            }
        }
        return bitmap;
    }

    private void leaf(float x, float y, float angle, Bitmap sprite, float scale) {
        int saved = canvas.save();
        canvas.translate(Math.round(x), Math.round(y));
        canvas.rotate(angle);
        canvas.scale(scale, scale);
        canvas.drawBitmap(sprite, -sprite.getWidth() * .5f, -sprite.getHeight() * .5f, null);
        canvas.restoreToCount(saved);
    }
}
