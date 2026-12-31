package app.apbettermap.mobile;

/** A visual hint shared by both maps. North is 0 degrees, east is 90. */
final class PlayerMotion {
    private static final int HISTORY = 12;
    private static final long MEMORY_MS = 2200;
    float heading = Float.NaN;
    float aheadX, aheadY;
    private TerrainMatcher.Fix last;
    private long lastTime;
    private final float[] xs = new float[HISTORY], ys = new float[HISTORY];
    private final long[] times = new long[HISTORY];
    private int count;
    private float angularSpeed, rawHeading = Float.NaN, pending = Float.NaN;
    private long headingTime, pendingTime;

    static final class Observation {
        static final Observation NONE = new Observation(Float.NaN, 0);
        final float angle, confidence;
        Observation(float angle, float confidence) {
            this.angle = angle;
            this.confidence = confidence;
        }
    }

    static float readHeading(MiniMap.Frame frame, MiniMap.Circle ring) {
        return observe(frame, ring).angle;
    }

    // The terrain mask deliberately excludes the gold arrow. Analyse its own connected
    // component, using both principal-axis asymmetry and skew to disambiguate the tip.
    static Observation observe(MiniMap.Frame frame, MiniMap.Circle ring) {
        if (!frame.inside(ring) || ring.radius < 34) return Observation.NONE;
        int r = Math.round(ring.radius * .125f);
        int cx = Math.round(ring.x), cy = Math.round(ring.y);
        int side = r * 2 + 1;
        boolean[] mask = new boolean[side * side];
        int[] queue = new int[mask.length], best = null;
        for (int y = -r; y <= r; y++) for (int x = -r; x <= r; x++) {
            mask[(y+r)*side+x+r] = x*x+y*y <= r*r && gold(frame.rgb[(cy+y)*frame.width+cx+x]);
        }
        float nearest = Float.POSITIVE_INFINITY;
        for (int seed = 0; seed < mask.length; seed++) {
            if (!mask[seed]) continue;
            mask[seed] = false;
            queue[0] = seed;
            int total = 1, sumX = 0, sumY = 0;
            for (int at = 0; at < total; at++) {
                int x = queue[at] % side, y = queue[at] / side;
                sumX += x-r;
                sumY += y-r;
                for (int ny = Math.max(0,y-1); ny <= Math.min(side-1,y+1); ny++) {
                    for (int nx = Math.max(0,x-1); nx <= Math.min(side-1,x+1); nx++) {
                        int index = ny*side+nx;
                        if (!mask[index]) continue;
                        mask[index] = false;
                        queue[total++] = index;
                    }
                }
            }
            float distance = (float)Math.hypot((float)sumX/total,(float)sumY/total);
            if (total < r*r*.24f || total > r*r*1.55f || distance > r*.49f || distance >= nearest) continue;
            nearest = distance;
            best = java.util.Arrays.copyOf(queue,total);
        }
        if (best == null) return Observation.NONE;
        int count = 0, sx = 0, sy = 0, xx = 0, xy = 0, yy = 0;
        for (int point : best) {
            int x = point % side-r, y = point / side-r;
            count++;
            sx += x;
            sy += y;
            xx += x*x;
            xy += x*y;
            yy += y*y;
        }
        double mx = (double)sx/count, my = (double)sy/count;
        double a = xx - sx*mx, b = xy - sx*my, c = yy - sy*my;
        double anisotropy = Math.hypot(a-c,2*b) / Math.max(1,a+c);
        if (anisotropy < .12) return Observation.NONE;
        double angle = Math.atan2(2*b,a-c)*.5;
        double dx = Math.cos(angle), dy = Math.sin(angle);
        double min = 0, max = 0, second = 0, third = 0;
        for (int point : best) {
            int x = point % side-r, y = point / side-r;
            double t = (x-mx)*dx+(y-my)*dy;
            min = Math.min(min,t);
            max = Math.max(max,t);
            second += t*t;
            third += t*t*t;
        }
        double skew = third/count / Math.pow(second/count,1.5);
        double asymmetry = (max+min)/r;
        if (Math.abs(skew) < .08 || Math.abs(asymmetry) < .025 || skew*asymmetry <= 0) return Observation.NONE;
        float confidence = (float)(.25 + .4*Math.min(1,Math.abs(skew)/.4)
                + .35*Math.min(1,anisotropy/.35));
        confidence *= 1 - nearest/(r*2);
        float heading = (float)((Math.toDegrees(angle) + (skew < 0 ? 270 : 90) + 360) % 360);
        return new Observation(heading,confidence);
    }

    private static boolean gold(int color) {
        int red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
        return red > 184 && green > 132 && red >= green-15 && green > blue+28 && red > blue+65;
    }

    void update(TerrainMatcher.Fix fix, float observed, long now) {
        update(fix, new Observation(observed, Float.isFinite(observed) ? 1 : 0), now);
    }

    void reset() {
        last = null;
        count = 0;
        heading = rawHeading = pending = Float.NaN;
        angularSpeed = aheadX = aheadY = 0;
        headingTime = pendingTime = lastTime = 0;
    }

    void update(TerrainMatcher.Fix fix, Observation observed, long now) {
        aheadX = aheadY = 0;
        if (fix == null || fix.score < .47f) {
            if (now-lastTime > MEMORY_MS) reset();
            return;
        }
        long gap = now-lastTime;
        if (last == null || gap > MEMORY_MS || gap < 0 || !fix.near(last,12 + (int)(gap*.075))) reset();
        else if (gap == 0) return;
        last = fix;
        lastTime = now;
        append(fix,now);
        float metres = KiboTracker.metresPerPixel(fix.region);
        // Least-squares velocity over several samples suppresses the matcher's 4-pixel lattice.
        float vx = 0, vy = 0, course = Float.NaN;
        if (count >= 3 && now-times[0] >= 400) {
            double meanT = 0, meanX = 0, meanY = 0;
            for (int i = 0; i < count; i++) {
                meanT += (times[i]-now)/1000.;
                meanX += xs[i];
                meanY += ys[i];
            }
            meanT /= count;
            meanX /= count;
            meanY /= count;
            double tt = 0, tx = 0, ty = 0;
            for (int i = 0; i < count; i++) {
                double t = (times[i]-now)/1000.-meanT;
                tt += t*t;
                tx += t*(xs[i]-meanX);
                ty += t*(ys[i]-meanY);
            }
            vx = (float)(tx/tt);
            vy = (float)(ty/tt);
            double error = 0;
            for (int i = 0; i < count; i++) {
                double t = (times[i]-now)/1000.-meanT;
                error += Math.pow(xs[i]-meanX-vx*t,2)+Math.pow(ys[i]-meanY-vy*t,2);
            }
            float distance = (float)Math.hypot(fix.x-xs[0],fix.y-ys[0])*metres;
            double speed = Math.hypot(vx,vy)*metres;
            boolean consistent = Math.sqrt(error/count)*metres <= Math.max(1.2,distance*.22);
            if (distance >= 2.2f && speed >= 1 && speed <= 22 && consistent) {
                course = (float)((Math.toDegrees(Math.atan2(vx,-vy))+360)%360);
            }
        }
        boolean reliable = Float.isFinite(observed.angle) && observed.confidence >= .45f;
        if (reliable) turn(observed.angle,observed.confidence,now);
        else if (Float.isFinite(course)) turn(course,.5f,now);
        if (Float.isFinite(course) && Float.isFinite(heading) && Math.abs(difference(course,heading)) < 60) {
            float seconds = Math.min(.55f,6f/(metres*(float)Math.hypot(vx,vy)));
            aheadX = vx*seconds;
            aheadY = vy*seconds;
        }
    }

    private void append(TerrainMatcher.Fix fix, long now) {
        int drop = 0;
        while (drop < count && (now-times[drop] > MEMORY_MS || count-drop == HISTORY)) drop++;
        if (drop > 0) {
            System.arraycopy(xs,drop,xs,0,count-drop);
            System.arraycopy(ys,drop,ys,0,count-drop);
            System.arraycopy(times,drop,times,0,count-drop);
            count -= drop;
        }
        xs[count] = fix.x;
        ys[count] = fix.y;
        times[count++] = now;
    }

    private void turn(float angle, float confidence, long now) {
        if (!Float.isFinite(heading)) {
            heading = rawHeading = angle;
            headingTime = now;
            return;
        }
        float delta = difference(angle,heading);
        // Confirm abrupt turns in a second independent frame. A lone occluding glyph cannot flip the cursor.
        if (Math.abs(delta) > 80) {
            boolean confirmed = Float.isFinite(pending) && now > pendingTime && now-pendingTime <= MEMORY_MS
                    && Math.abs(difference(angle,pending)) < 30;
            pending = angle;
            pendingTime = now;
            if (!confirmed) return;
        }
        pending = Float.NaN;
        float seconds = Math.max(.03f,Math.min(1.2f,(now-headingTime)/1000f));
        float speed = Math.abs(difference(angle,rawHeading))/seconds;
        angularSpeed += alpha(seconds,1)*(speed-angularSpeed);
        float cutoff = (.8f+.012f*angularSpeed)*confidence;
        heading = (heading+alpha(seconds,cutoff)*delta+360)%360;
        rawHeading = angle;
        headingTime = now;
    }

    private static float alpha(float seconds, float cutoff) {
        return 1f/(1f+1f/((float)(2*Math.PI)*cutoff*seconds));
    }
    private static float difference(float a, float b) {
        return (a-b+540)%360-180;
    }
}
