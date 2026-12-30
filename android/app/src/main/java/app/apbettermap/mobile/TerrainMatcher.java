package app.apbettermap.mobile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.LongBuffer;
import java.util.Arrays;

/** Coarse binary retrieval followed by masked, normalized correlation on AP's z7 map. */
final class TerrainMatcher {
    interface Assets { ByteBuffer open(String path) throws IOException; }
    static final String[] REGIONS = {"xysg", "fls", "xll"};
    static final class Fix {
        final int region, x, y;
        final float score, scale;
        Fix(int region, int x, int y, float score, float scale) {
            this.region = region;
            this.x = x;
            this.y = y;
            this.score = score;
            this.scale = scale;
        }
        boolean near(Fix other, int radius) {
            return other != null && region == other.region
                    && (x-other.x)*(x-other.x) + (y-other.y)*(y-other.y) <= radius*radius;
        }
    }

    static final class Atlas {
        final int side, origin;
        final LongBuffer keys;
        final ByteBuffer gray;
        Atlas(Assets assets, String region) throws IOException {
            side = region.equals("xll") ? 512 : 2048;
            origin = (2048 - side) * 2;
            keys = assets.open(region + "/coarse.idx").order(ByteOrder.LITTLE_ENDIAN).asLongBuffer();
            gray = assets.open(region + "/terrain.atlas");
            if (keys.remaining()*8 != side*side || gray.remaining() != side*side) throw new IOException("地图索引尺寸异常");
        }
    }

    private static final float[] SCALES = {1.71f, 1.58f, 1.92f};
    private static final int TOP = 28;
    private final byte[] pairs = new byte[512];
    private final Atlas[] maps = new Atlas[REGIONS.length];
    private final int[] bestCosts = new int[TOP], candidates = new int[TOP];
    private final int[] sampleX = new int[900], sampleY = new int[900], values = new int[900];
    private final long[] keyBlock = new long[8192];
    private final int[] offsets = new int[900];
    private byte[] patch = new byte[128 * 128];
    private int count, sum;
    private double variance;
    private Fix best, second;

    TerrainMatcher(Assets assets) throws IOException {
        assets.open("pairs.idx").get(pairs);
        for (int i = 0; i < maps.length; i++) maps[i] = new Atlas(assets, REGIONS[i]);
    }

    private static int average(MiniMap.Frame f, int x, int y, int radius) {
        int sum = 0, n = 0;
        for (int py = y-radius; py <= y+radius; py++) {
            for (int px = x-radius; px <= x+radius; px++) {
                int i = py * f.width + px;
                if (f.occluded[i]) continue;
                sum += f.gray[i] & 255;
                n++;
            }
        }
        int side = 2 * radius + 1;
        return n * 4 < side * side * 3 ? -1 : sum / n;
    }

    private int readPair(MiniMap.Frame frame, MiniMap.Circle circle, int offset, float pixels) {
        int x = Math.round(circle.x + pairs[offset] * pixels);
        int y = Math.round(circle.y + pairs[offset+1] * pixels);
        return average(frame, x, y, Math.max(1, Math.round(2.8f * pixels)));
    }

    private boolean shortlist(MiniMap.Frame f, MiniMap.Circle circle, float pixels, int region) {
        long a = 0, b = 0, maskA = 0, maskB = 0;
        for (int bit = 0; bit < 128; bit++) {
            int p = readPair(f, circle, 4*bit, pixels);
            int q = readPair(f, circle, 4*bit+2, pixels);
            if (p < 0 || q < 0 || Math.abs(p-q) < 3) continue;
            long flag = 1L << (bit & 63);
            if (bit < 64) {
                maskA |= flag;
                if (p > q) a |= flag;
            } else {
                maskB |= flag;
                if (p > q) b |= flag;
            }
        }
        if (Long.bitCount(maskA) + Long.bitCount(maskB) < 46) return false;
        Arrays.fill(bestCosts, 129);
        for (int r = 0; r < maps.length; r++) {
            if (region >= 0 && region != r) continue;
            LongBuffer keys = maps[r].keys;
            keys.rewind();
            while (keys.hasRemaining()) {
                int base = keys.position();
                int length = Math.min(keys.remaining(),keyBlock.length);
                keys.get(keyBlock,0,length);
                for (int i = 0; i < length; i += 2) {
                    long first = keyBlock[i], last = keyBlock[i+1];
                    if ((first | last) == 0) continue;
                    int cost = Long.bitCount((first ^ a) & maskA) + Long.bitCount((last ^ b) & maskB);
                    if (cost < bestCosts[TOP-1]) offer(cost, (base+i)/2 * 4 + r);
                }
            }
        }
        return true;
    }

    private void offer(int cost, int candidate) {
        int j = TOP - 1;
        while (j > 0 && cost < bestCosts[j-1]) {
            bestCosts[j] = bestCosts[j-1];
            candidates[j] = candidates[j-1];
            j--;
        }
        bestCosts[j] = cost;
        candidates[j] = candidate;
    }

    private boolean template(MiniMap.Frame f, MiniMap.Circle c, float scale, int stride) {
        count = sum = 0;
        int squared = 0;
        float pixels = c.radius * 4 / (123 * scale);
        int radius = Math.round(103 * scale / 4);
        int inner = Math.round(39 * scale / 4);
        int blur = Math.max(0, Math.round(.72f * pixels));
        for (int dy = -radius; dy <= radius; dy += stride) {
            for (int dx = -radius; dx <= radius; dx += stride) {
                int rr = dx*dx + dy*dy;
                if (rr < inner*inner || rr > radius*radius) continue;
                if (dx < -.82f * radius && Math.abs(dy) > .3f * radius) continue;
                int x = Math.round(c.x + dx * pixels), y = Math.round(c.y + dy * pixels);
                if (f.occluded[y * f.width + x]) continue;
                int v = average(f, x, y, blur);
                if (v < 0) continue;
                sampleX[count] = dx;
                sampleY[count] = dy;
                values[count++] = v;
                sum += v;
                squared += v * v;
            }
        }
        variance = (double) count * squared - (double) sum * sum;
        return count >= 80 && variance > 25.0 * count * count;
    }

    private float score(int center) {
        int total = 0, squared = 0, cross = 0;
        for (int i = 0; i < count; i++) {
            int value = patch[center + offsets[i]] & 255;
            total += value;
            squared += value * value;
            cross += value * values[i];
        }
        double spread = (double) count * squared - (double) total * total;
        if (spread < 9.0 * count * count || spread < variance * .17) return -1;
        return (float) ((count * (double) cross - (double) total * sum) / Math.sqrt(variance * spread));
    }

    private Fix search(int region, int x, int y, int radius, int step, float scale) {
        Atlas map = maps[region];
        int bound = Math.round(103 * scale / 4);
        // Bulk reads keep the hot correlation loop on a small, reusable Java array.
        int left = Math.max(0,x-radius-bound), top = Math.max(0,y-radius-bound);
        int width = Math.min(map.side,x+radius+bound+1)-left;
        int height = Math.min(map.side,y+radius+bound+1)-top;
        if (width*height > patch.length) patch = new byte[width*height];
        for (int row = 0; row < height; row++) {
            map.gray.position((top+row)*map.side+left);
            map.gray.get(patch,row*width,width);
        }
        for (int i = 0; i < count; i++) offsets[i] = sampleX[i] + sampleY[i]*width;
        float peak = -1;
        int bx = x, by = y;
        for (int sy = y-radius; sy <= y+radius; sy += step) {
            if (sy < bound || sy >= map.side - bound) continue;
            for (int sx = x-radius; sx <= x+radius; sx += step) {
                if (sx < bound || sx >= map.side - bound) continue;
                float score = score((sy-top)*width + sx-left);
                if (score > peak) {
                    peak = score;
                    bx = sx;
                    by = sy;
                }
            }
        }
        return new Fix(region, map.origin + bx * 4 + 2, map.origin + by * 4 + 2, peak, scale);
    }

    private void consider(Fix hit) {
        if (best == null || hit.score > best.score) {
            if (!hit.near(best, 44)) second = best;
            best = hit;
        } else if (!hit.near(best, 44) && (second == null || hit.score > second.score)) {
            second = hit;
        }
    }

    private Fix nearby(Fix seed, int radius, int step, float scale) {
        int origin = maps[seed.region].origin;
        return search(seed.region, (seed.x-origin)/4, (seed.y-origin)/4, radius, step, scale);
    }

    private Fix refine(MiniMap.Frame f, MiniMap.Circle c, Fix seed) {
        Fix winner = null;
        for (int n = -2; n <= 2; n++) {
            float scale = seed.scale + n * .035f;
            if (!template(f, c, scale, 4)) continue;
            Fix hit = nearby(seed, 2, 1, scale);
            if (winner == null || hit.score > winner.score) winner = hit;
        }
        return winner;
    }

    Fix global(MiniMap.Frame f, MiniMap.Circle c, int region) {
        if (!f.inside(c)) return null;
        best = second = null;
        for (float scale : SCALES) {
            float pixels = c.radius * 4 / (123 * scale);
            if (!template(f, c, scale, 6) || !shortlist(f, c, pixels, region)) continue;
            for (int j = 0; j < TOP && bestCosts[j] < 129; j++) {
                int r = candidates[j] % 4, position = candidates[j] / 4;
                int width = maps[r].side / 4;
                consider(search(r, (position % width) * 4, (position / width) * 4, 2, 2, scale));
            }
            if (best != null && best.score >= .80f && (second == null || best.score - second.score >= .14f)) break;
        }
        if (best == null || best.score < .45f) return null;
        Fix result = refine(f, c, best);
        if (result == null || result.score < .52f) return null;
        if (second != null && result.score - second.score < .09f) {
            Fix other = refine(f, c, second);
            if (other != null && result.score - other.score < .055f) return null;
        }
        return result;
    }

    Fix local(MiniMap.Frame f, MiniMap.Circle c, Fix last, int worldRadius) {
        if (!f.inside(c) || last == null || !template(f, c, last.scale, 5)) return null;
        int radius = Math.min(36, Math.max(4, (worldRadius+7)/8*2));
        Fix coarse = nearby(last, radius, 2, last.scale);
        Fix hit = nearby(coarse, 1, 1, last.scale);
        if (hit.score < .64f && template(f,c,last.scale,4)) {
            Fix dense = nearby(last,radius,2,last.scale);
            Fix finer = nearby(dense,1,1,last.scale);
            if (finer.score > hit.score) hit = finer;
        }
        return hit.score >= .43f ? hit : null;
    }
}
