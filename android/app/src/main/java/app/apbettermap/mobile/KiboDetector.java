package app.apbettermap.mobile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Detect the shared purple-and-gold special Kibo badge in an already located HUD. */
final class KiboDetector {
    static final int SOURCE = 38;
    private static final float MIN_CORRELATION = .62f;
    private static final int MAX_ICONS = 4;
    private final int[] icon;
    private final ArrayList<Hit> peaks = new ArrayList<>();
    private Template[] sizes;
    private int[] integral = new int[0];
    private int stride;

    static final class Hit {
        final float x, y, score;
        Hit(float x, float y, float score) {
            this.x = x;
            this.y = y;
            this.score = score;
        }
    }

    KiboDetector(int[] icon) {
        if (icon.length != SOURCE * SOURCE) throw new IllegalArgumentException("图标尺寸异常");
        this.icon = icon;
    }

    List<Hit> find(MiniMap.Frame frame, MiniMap.Circle ring) {
        if (!frame.inside(ring)) return Collections.emptyList();
        int side = Math.round(ring.radius * SOURCE / 123f);
        if (side < 10) return Collections.emptyList();
        int extent = (int) Math.ceil(ring.radius * 1.12f) + 1;
        int x0 = Math.max(0, Math.round(ring.x) - extent);
        int y0 = Math.max(0, Math.round(ring.y) - extent);
        int width = Math.min(frame.width, Math.round(ring.x) + extent + 1) - x0;
        int height = Math.min(frame.height, Math.round(ring.y) + extent + 1) - y0;
        int counts = colors(frame, x0, y0, width, height);
        if ((counts & 65535) < side * side * .025f || (counts >>> 16) == 0) return Collections.emptyList();
        if (sizes == null || sizes[0].side != side) {
            int step = Math.max(1, Math.round(side * .12f));
            sizes = new Template[]{new Template(icon, side), new Template(icon, side-step), new Template(icon, side+step)};
        }
        peaks.clear();
        float limit = .93f * ring.radius;
        for (Template t : sizes) {
            int n = t.side;
            for (int y = 0; y + n <= height; y++) {
                float cy = y0 + y + n * .5f;
                float dy = cy - ring.y;
                float half = limit * limit - dy * dy;
                if (half < 0) continue;
                int p = y * stride;
                for (int x = 0; x + n <= width; x++, p++) {
                    float cx = x0 + x + n * .5f;
                    float dx = cx - ring.x;
                    if (dx * dx > half) continue;
                    if ((box(p, t.left, t.top, t.right, t.mid) & 65535) < t.purple) continue;
                    int gold = box(p, t.left, t.band, t.right, t.bottom) >>> 16;
                    if (gold == 0) continue;
                    float score = t.correlation(frame, (y0 + y) * frame.width + x0 + x);
                    if (score >= (gold < t.gold ? .70f : MIN_CORRELATION)) keep(cx, cy, score, side * .62f);
                }
            }
        }
        if (peaks.isEmpty()) return Collections.emptyList();
        peaks.sort((a,b) -> Float.compare(b.score, a.score));
        // The capture worker reuses all search buffers on the next frame.
        return new ArrayList<>(peaks.subList(0, Math.min(MAX_ICONS, peaks.size())));
    }

    // Both color counts fit in separate halves of a word in the capture crop.
    // Build one integral image so most frames never need a template comparison.
    private int colors(MiniMap.Frame frame, int x0, int y0, int width, int height) {
        stride = width + 1;
        int length = (height + 1) * stride;
        if (integral.length < length) integral = new int[length];
        java.util.Arrays.fill(integral, 0, stride, 0);
        for (int y = 0; y < height; y++) {
            int src = (y0 + y) * frame.width + x0;
            int prev = y * stride;
            integral[prev + stride] = 0;
            int row = 0;
            for (int x = 1; x <= width; x++) {
                int rgb = frame.rgb[src++];
                int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
                if (b >= 125 && b-g >= 31 && b-r >= 12 && g-r <= 32 && r-g <= 64) row++;
                else if (r > 154 && r-b > 72 && r > g+7 && g >= 100 && g > b+23) row += 65536;
                integral[prev + stride + x] = row + integral[prev + x];
            }
        }
        return integral[length-1];
    }

    private int box(int p, int left, int top, int right, int bottom) {
        int a = p + top * stride, b = p + bottom * stride;
        return integral[b+right] - integral[b+left] - integral[a+right] + integral[a+left];
    }

    private void keep(float x, float y, float score, float spacing) {
        for (int i = 0; i < peaks.size(); i++) {
            Hit h = peaks.get(i);
            float dx = h.x-x, dy = h.y-y;
            if (dx*dx + dy*dy < spacing*spacing && h.score >= score) return;
        }
        for (int i = peaks.size()-1; i >= 0; i--) {
            Hit h = peaks.get(i);
            float dx = h.x-x, dy = h.y-y;
            if (dx*dx + dy*dy < spacing*spacing) peaks.remove(i);
        }
        peaks.add(new Hit(x,y,score));
    }

    /** Per-channel zero-mean normalized correlation, scaled once per HUD size. */
    private static final class Template {
        final int side, left, right, top, mid, band, bottom, purple, gold, pixels;
        final float[] rgb;
        final double energy;

        Template(int[] source, int n) {
            side = n;
            left = Math.round(.10f*n);
            right = Math.round(.72f*n);
            top = Math.round(.12f*n);
            mid = Math.round(.63f*n);
            band = Math.round(.59f*n);
            bottom = Math.round(.88f*n);
            purple = (int) Math.ceil(n*n*.043);
            gold = Math.max(1, Math.round(n*n*.005f));
            // The supplied crop has a strip of unrelated scenery on its right and bottom.
            pixels = (right-left)*bottom;
            rgb = new float[pixels*3];
            float[] mean = new float[3];
            for (int y = 0; y < bottom; y++) for (int x = left; x < right; x++) {
                int pos = 3 * (y*(right-left) + x-left);
                // Area weighting keeps the narrow gold streak at non-integer HUD scales.
                int y0 = y*SOURCE, x0 = x*SOURCE;
                int y1 = y0+SOURCE, x1 = x0+SOURCE;
                for (int sy = y0/n; sy*n < y1; sy++) {
                    int height = Math.min(y1,(sy+1)*n) - Math.max(y0,sy*n);
                    for (int sx = x0/n; sx*n < x1; sx++) {
                        int weight = height * (Math.min(x1,(sx+1)*n) - Math.max(x0,sx*n));
                        int color = source[sy*SOURCE + sx];
                        rgb[pos] += ((color >> 16) & 255) * weight;
                        rgb[pos+1] += ((color >> 8) & 255) * weight;
                        rgb[pos+2] += (color & 255) * weight;
                    }
                }
                for (int c = 0; c < 3; c++) {
                    rgb[pos+c] /= SOURCE * SOURCE;
                    mean[c] += rgb[pos+c];
                }
            }
            double sum = 0;
            for (int i = 0; i < rgb.length; i++) {
                rgb[i] -= mean[i%3] / pixels;
                sum += rgb[i]*rgb[i];
            }
            energy = sum;
        }

        float correlation(MiniMap.Frame frame, int start) {
            int sr = 0, sg = 0, sb = 0, squares = 0, k = 0;
            double product = 0;
            for (int y = 0; y < bottom; y++) {
                int p = start + y * frame.width + left;
                for (int x = left; x < right; x++) {
                    int color = frame.rgb[p++];
                    int r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
                    sr += r;
                    sg += g;
                    sb += b;
                    squares += r*r + g*g + b*b;
                    product += r*rgb[k] + g*rgb[k+1] + b*rgb[k+2];
                    k += 3;
                }
            }
            double norm = squares - ((double)sr*sr + (double)sg*sg + (double)sb*sb) / pixels;
            return norm > 0 ? (float) (product / Math.sqrt(norm*energy)) : 0;
        }
    }
}
