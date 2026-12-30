package app.apbettermap.mobile;

import java.nio.ByteBuffer;

/** CPU sampling is limited to the upper left corner of the projection. */
final class MiniMap {
    static final class Circle {
        final float x, y, radius;

        Circle(float x, float y, float radius) {
            this.x = x;
            this.y = y;
            this.radius = radius;
        }
    }

    static final class Frame {
        final int width, height;
        final byte[] gray;
        final int[] rgb;
        final boolean[] occluded;
        private byte[] row;
        boolean full = true;

        Frame(int width, int height) {
            this.width = width;
            this.height = height;
            gray = new byte[width * height];
            rgb = new int[gray.length];
            occluded = new boolean[gray.length];
            row = new byte[width * 4];
        }

        void read(ByteBuffer rgba, int rowStride, int pixelStride, int left, int top, Circle hint) {
            if (pixelStride < 3) throw new IllegalArgumentException("Unsupported pixel stride");
            int x0 = 0, y0 = 0, x1 = width, y1 = height;
            full = !inside(hint);
            if (!full) {
                // Include enough of the outer rim to verify that the HUD is still visible.
                int extent = (int) Math.ceil(hint.radius * 1.12) + 2;
                x0 = Math.max(0, Math.round(hint.x) - extent);
                x1 = Math.min(width, Math.round(hint.x) + extent + 1);
                y0 = Math.max(0, Math.round(hint.y) - extent);
                y1 = Math.min(height, Math.round(hint.y) + extent + 1);
            }
            int origin = rgba.position();
            int start = origin + top * rowStride + (left+x0) * pixelStride;
            int bytes = (x1-x0-1) * pixelStride + 3;
            if (row.length < bytes) row = new byte[bytes];
            for (int y = y0; y < y1; y++) {
                rgba.position(start + y * rowStride);
                rgba.get(row,0,bytes);
                int i = y * width + x0;
                for (int offset = 0; offset < bytes; offset += pixelStride) {
                    int red = row[offset] & 255;
                    int green = row[offset+1] & 255;
                    int blue = row[offset+2] & 255;
                    rgb[i] = (red << 16) | (green << 8) | blue;
                    gray[i] = (byte) ((77 * red + 150 * green + 29 * blue + 128) >> 8);
                    // Discard UI glyphs, quest markers and fog.
                    occluded[i++] = (red > 198 && green > 198 && blue > 198)
                            || (red > 210 && green > 155 && blue < 148)
                            || (red > 175 && green + 45 < red && blue + 60 < red)
                            || (red < 35 && green < 35 && blue < 35);
                }
            }
            rgba.position(origin);
        }

        boolean inside(Circle c) {
            return c != null && c.radius >= 14 && c.x - c.radius >= 0 && c.y - c.radius >= 0
                    && c.x + c.radius < width && c.y + c.radius < height;
        }

        int pixel(int x, int y) {
            return gray[y * width + x] & 255;
        }
    }

    private static final int ANGLES = 64;
    private static final float[] COS = new float[ANGLES], SIN = new float[ANGLES];
    static {
        for (int i = 0; i < ANGLES; i++) {
            COS[i] = (float) Math.cos(i * 2 * Math.PI / ANGLES);
            SIN[i] = (float) Math.sin(i * 2 * Math.PI / ANGLES);
        }
    }

    static Circle defaultCircle(int base) {
        return new Circle(.1849f * base, .1568f * base, .1065f * base);
    }

    private static int sample(Frame f, float x, float y, int a, float r) {
        return f.pixel(Math.round(x + COS[a] * r), Math.round(y + SIN[a] * r));
    }

    // A white rim has a positive radial second difference in at least three quadrants.
    private static float rim(Frame f, float x, float y, float radius, int step) {
        float offset = Math.max(2, radius * .035f);
        float border = radius + offset + 1;
        if (x < border || y < border || x + border >= f.width || y + border >= f.height) return -1;
        int sum = 0, quadrants = 0, count = 0, peaks = 0;
        for (int i = 0; i < ANGLES; i += step) {
            int ring = Math.max(sample(f, x, y, i, radius - .45f), sample(f, x, y, i, radius + .45f));
            int inner = sample(f, x, y, i, radius - offset);
            int outer = sample(f, x, y, i, radius + offset);
            int delta = ring - (inner + outer) / 2;
            if (delta >= 6) count++;
            if (ring - Math.max(inner,outer) >= 5) peaks++;
            sum += Math.max(-10, Math.min(30, delta));
            if ((i + step) % 16 == 0) {
                if (count * step >= 6) quadrants++;
                count = 0;
            }
        }
        if (quadrants < 3 || (step == 1 && peaks < 26)) return -1;
        return (float) sum * step / ANGLES;
    }

    static boolean visible(Frame f, Circle c) {
        return f.inside(c) && rim(f, c.x, c.y - c.radius / 123, c.radius * .996f, 1) >= 8f;
    }

    // A hand-drawn circle can be a few capture pixels off. Always require the
    // actual rim, since the adventure map contains the same terrain as the HUD.
    static Circle calibrated(Frame f, Circle preferred) {
        if (visible(f,preferred)) return preferred;
        float best = 12f;
        Circle result = null;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dr = -3; dr <= 3; dr++) {
                    float x = preferred.x+dx, y = preferred.y+dy, r = preferred.radius+dr;
                    float score = rim(f,x,y-r/123,r*.996f,1);
                    if (score > best) {
                        best = score;
                        result = new Circle(x,y,r);
                    }
                }
            }
        }
        return result;
    }

    static Circle detect(Frame f, int base) {
        float best = 13;
        Circle result = null;
        // The two AP layouts differ in HUD inset and minimap radius. Reserve extra X for cutouts.
        for (Circle expected : new Circle[]{defaultCircle(base), new Circle(.1338f * base, .1144f * base, .0855f * base)}) {
            int maxInset = (int) Math.min(base * .19f, f.width - expected.x - expected.radius - 3);
            for (int dx = -10; dx <= maxInset; dx += 2) {
                for (int dy = -10; dy <= 12; dy += 2) {
                    float x = expected.x + dx, y = expected.y + dy;
                    for (int dr = -6; dr <= 6; dr += 2) {
                        float r = expected.radius + dr;
                        if (rim(f, x, y, r, 4) < 6) continue;
                        float score = rim(f, x, y, r, 1);
                        if (score > best) {
                            best = score;
                            result = new Circle(x, y, r);
                        }
                    }
                }
            }
        }
        if (result == null) return null;
        Circle coarse = result;
        for (float x = coarse.x - 1.5f; x <= coarse.x + 1.5f; x += .5f) {
            for (float y = coarse.y - 1.5f; y <= coarse.y + 1.5f; y += .5f) {
                for (float r = coarse.radius - 1.5f; r <= coarse.radius + 1.5f; r += .5f) {
                    float score = rim(f, x, y, r, 1);
                    if (score > best) {
                        result = new Circle(x, y, r);
                        best = score;
                    }
                }
            }
        }
        return new Circle(result.x, result.y + result.radius / 122.5f, result.radius / .996f);
    }
}
