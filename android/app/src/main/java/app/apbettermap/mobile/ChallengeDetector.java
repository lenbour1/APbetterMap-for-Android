package app.apbettermap.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Matches the flag first, then its lower-right green check, on the capture worker. */
final class ChallengeDetector {
    static final class Target {
        final String key;
        final int x, y;

        Target(String key, int x, int y) {
            this.key = key;
            this.x = x;
            this.y = y;
        }
    }

    // At a 540 px capture height a tick on its dark disc occupies about five pixels.
    // Anti-aliased strokes let compressed frames retain a short left and a long right arm.
    private static final float[] TICK = {
            .12f,.04f,  0f,  0f,.12f,
            .16f,.07f,  0f,.28f,.67f,
            .56f,.51f,.54f,  1f,.36f,
            .40f,  1f,  1f,.32f,.10f,
            .16f,.24f,.12f,  0f,  0f
    };
    private static final float[] CHECK = normalized(TICK);
    private static final float[] SLASH = normalized(new float[] {
            0,0,0,10,40,  0,0,20,68,95,  5,28,84,95,41,  32,96,88,22,1,  71,65,10,0,0
    });
    private static final float[] VEE = normalized(new float[] {
            0,0,0,0,0,  60,22,2,57,40,  92,67,73,95,33,  34,95,100,44,4,  0,41,40,5,0
    });
    private static final int CONFIRM = 3;
    private final Template[] icons = new Template[26];
    private final int[] gray = new int[25];
    private List<Target> targets = Collections.emptyList();
    private int[] counts = new int[0];
    private TerrainMatcher.Fix previous;
    private long lastTime;

    ChallengeDetector(int[] pixels, int width, int height) {
        for (int h = 8; h < icons.length; h++) icons[h] = new Template(pixels,width,height,h);
    }

    void reset() {
        Arrays.fill(counts,0);
        previous = null;
    }

    List<String> sample(MiniMap.Frame frame, MiniMap.Circle ring, TerrainMatcher.Fix fix,
                        List<Target> points, long now) {
        if (fix == null || fix.score < .47f || !(fix.scale > 0) || !frame.inside(ring)
                || ring.radius < 34 || points == null || points.isEmpty()) {
            reset();
            return Collections.emptyList();
        }
        if (targets != points) {
            targets = points;
            counts = new int[points.size()];
        } else if (!fix.near(previous,300) || now <= lastTime || now-lastTime > 1600) {
            reset();
        }
        previous = fix;
        lastTime = now;
        float scale = ring.radius / (123f * fix.scale);
        float radius2 = ring.radius * ring.radius;
        ArrayList<String> confirmed = null;
        for (int i = 0; i < targets.size(); i++) {
            Target point = targets.get(i);
            float dx = (point.x-fix.x)*scale, dy = (point.y-fix.y)*scale;
            float distance = dx*dx + dy*dy;
            if (distance > .86f*.86f*radius2 || distance < .2f*.2f*radius2) {
                counts[i] = 0;
                continue;
            }
            if (counts[i] == CONFIRM) continue;
            if (!matches(frame,ring,fix,point,scale,ring.x+dx,ring.y+dy)) {
                counts[i] = 0;
            } else if (++counts[i] == CONFIRM) {
                if (confirmed == null) confirmed = new ArrayList<>();
                confirmed.add(point.key);
            }
        }
        return confirmed == null ? Collections.emptyList() : confirmed;
    }

    private boolean matches(MiniMap.Frame frame, MiniMap.Circle ring, TerrainMatcher.Fix fix,
                            Target target, float scale, float x, float y) {
        int search = Math.round(ring.radius * .07f);
        int left = Math.round(x)-search, top = Math.round(y)-search;
        float best = .47f;
        int cx = 0, cy = 0;
        int start = Math.max(8, Math.round(ring.radius * .21f));
        int end = Math.min(icons.length-1, Math.round(ring.radius * .28f));
        for (int h = start; h <= end; h++) {
            Template flag = icons[h];
            for (int py = top; py <= top + 2*search; py++) {
                for (int px = left; px <= left + 2*search; px++) {
                    float score = flag.score(frame,px,py);
                    if (score > best) {
                        best = score;
                        cx = px;
                        cy = py;
                    }
                }
            }
        }
        if (cx == 0) return false;
        // A flag near another projected challenge must have one unambiguous owner.
        double distance = Math.hypot(cx-x,cy-y);
        for (Target other : targets) {
            if (other == target || Math.abs(other.x-target.x) > 64 || Math.abs(other.y-target.y) > 64) continue;
            float ox = ring.x + (other.x-fix.x)*scale, oy = ring.y + (other.y-fix.y)*scale;
            if (Math.hypot(cx-ox,cy-oy) <= distance + ring.radius*.035f) return false;
        }
        return greenCheck(frame,cx,cy,ring.radius/58f);
    }

    private boolean greenCheck(MiniMap.Frame f, int x, int y, float unit) {
        if (x + 8*unit + 1 >= f.width || y + 8*unit + 1 >= f.height) return false;
        float best = 0, alternative = 0;
        boolean accepted = false;
        for (int row = 0; row < 6; row++) for (int col = 0; col < 6; col++) {
            float left = x + (1.25f + col*.5f)*unit;
            float top = y + (1.25f + row*.5f)*unit;
            int green = 0, count = 0, background = 0, backdropCount = 0, stroke = 0;
            for (int i = 0; i < 25; i++) {
                int rgb = color(f,left + (i%5)*unit,top + (i/5)*unit);
                int red = rgb >> 16, g = rgb >> 8 & 255, blue = rgb & 255;
                gray[i] = (77*red + 150*g + 29*blue) >> 8;
                if (TICK[i] > .5f) {
                    if (g > 98 && g-red > 25 && g-blue >= -4 && blue-red > -6) green++;
                    stroke += gray[i];
                    count++;
                } else if (TICK[i] < .19f) {
                    background += gray[i];
                    backdropCount++;
                }
            }
            float score = correlation(gray,CHECK);
            alternative = Math.max(alternative, Math.max(correlation(gray,SLASH),correlation(gray,VEE)));
            if (score <= best) continue;
            best = score;
            float dark = background / (float)backdropCount;
            accepted = green >= 3 && dark < 132 && stroke/(float)count > dark+17;
        }
        return best >= .66f && best > alternative && accepted;
    }

    private static int color(MiniMap.Frame f, float x, float y) {
        int i = (int)y*f.width + (int)x;
        float dx = x-(int)x, dy = y-(int)y;
        int value = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            float top = (f.rgb[i] >> shift & 255)*(1-dx) + (f.rgb[i+1] >> shift & 255)*dx;
            float bottom = (f.rgb[i+f.width] >> shift & 255)*(1-dx) + (f.rgb[i+f.width+1] >> shift & 255)*dx;
            value |= Math.round(top*(1-dy)+bottom*dy) << shift;
        }
        return value;
    }

    private static float[] normalized(float[] pixels) {
        float sum = 0, squares = 0;
        for (float p : pixels) sum += p;
        float[] values = new float[pixels.length];
        for (int i = 0; i < values.length; i++) {
            values[i] = pixels[i] - sum/pixels.length;
            squares += values[i]*values[i];
        }
        float norm = (float)Math.sqrt(Math.max(1e-6f,squares));
        for (int i = 0; i < values.length; i++) values[i] /= norm;
        return values;
    }

    private static float correlation(int[] patch, float[] weights) {
        int sum = 0, squares = 0;
        float dot = 0;
        for (int i = 0; i < patch.length; i++) {
            int p = patch[i];
            dot += weights[i]*p;
            sum += p;
            squares += p*p;
        }
        float variance = squares - (float)sum*sum/patch.length;
        return variance > 16*patch.length ? dot/(float)Math.sqrt(variance) : 0;
    }

    private static final class Template {
        final int w, h;
        final int[] patch;
        final float[] weights;

        Template(int[] pixels, int width, int height, int size) {
            w = Math.round((float)size*width/height);
            h = size;
            // Omit the lower-right quadrant so a tick cannot be required by the flag match.
            int n = w*(h/2) + (h-h/2)*(w/2);
            patch = new int[n];
            float[] values = new float[n];
            int i = 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < (y < h/2 ? w : w/2); x++) {
                int sum = 0;
                for (int v = 0; v < 4; v++) for (int u = 0; u < 4; u++) {
                    int sx = (8*x + 2*u + 1)*width/(8*w);
                    int sy = (8*y + 2*v + 1)*height/(8*h);
                    int p = pixels[sy*width+sx];
                    int gray = (77*(p >> 16 & 255) + 150*(p >> 8 & 255) + 29*(p & 255)) >> 8;
                    sum += 80 + (gray-80)*(p >>> 24)/255;
                }
                values[i++] = sum/16f;
            }
            weights = normalized(values);
        }

        float score(MiniMap.Frame frame, int cx, int cy) {
            int left = cx - w/2, top = cy - h/2;
            if (left < 0 || top < 0 || left+w > frame.width || top+h > frame.height) return 0;
            int i = 0;
            for (int y = 0; y < h; y++) {
                int row = (top+y)*frame.width+left;
                int columns = y < h/2 ? w : w/2;
                for (int x = 0; x < columns; x++) patch[i++] = frame.gray[row+x] & 255;
            }
            return correlation(patch,weights);
        }
    }
}
