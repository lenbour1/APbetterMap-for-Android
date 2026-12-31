package app.apbettermap.mobile;

/** A visual hint shared by both maps. North is 0 degrees, east is 90. */
final class PlayerMotion {
    float heading = Float.NaN;
    float aheadX, aheadY;
    private TerrainMatcher.Fix last;
    private long lastTime;
    private float vx, vy;

    // Adapted from APbetterMap's bsm/heading.py for the smaller Android capture.
    // The gold arrow's principal axis extends farther on its pointed side.
    static float readHeading(MiniMap.Frame frame, MiniMap.Circle ring) {
        if (!frame.inside(ring) || ring.radius < 34) return Float.NaN;
        int r = Math.round(ring.radius * .125f);
        int cx = Math.round(ring.x), cy = Math.round(ring.y);
        int count = 0, sx = 0, sy = 0, xx = 0, xy = 0, yy = 0;
        for (int y = -r; y <= r; y++) for (int x = -r; x <= r; x++) {
            if (x*x+y*y > r*r || !gold(frame.rgb[(cy+y)*frame.width+cx+x])) continue;
            count++;
            sx += x;
            sy += y;
            xx += x*x;
            xy += x*y;
            yy += y*y;
        }
        if (count < r*r*.24f || count > r*r*1.55f) return Float.NaN;
        double mx = (double)sx/count, my = (double)sy/count;
        if (Math.hypot(mx,my) > r*.49) return Float.NaN;
        double a = xx - sx*mx, b = xy - sx*my, c = yy - sy*my;
        if (Math.hypot(a-c,2*b) < (a+c)*.1) return Float.NaN;
        double angle = Math.atan2(2*b,a-c)*.5;
        double dx = Math.cos(angle), dy = Math.sin(angle);
        double min = 0, max = 0;
        for (int y = -r; y <= r; y++) for (int x = -r; x <= r; x++) {
            if (x*x+y*y > r*r || !gold(frame.rgb[(cy+y)*frame.width+cx+x])) continue;
            double t = (x-mx)*dx+(y-my)*dy;
            min = Math.min(min,t);
            max = Math.max(max,t);
        }
        if (Math.abs(max+min) < r*.035) return Float.NaN;
        return (float)((Math.toDegrees(angle) + (max < -min ? 270 : 90) + 360) % 360);
    }

    private static boolean gold(int color) {
        int red = color >> 16, green = color >> 8 & 255, blue = color & 255;
        return red > 184 && green > 132 && red >= green-15 && green > blue+28 && red > blue+65;
    }

    void update(TerrainMatcher.Fix fix, float observed, long now) {
        aheadX = aheadY = 0;
        long gap = now - lastTime;
        TerrainMatcher.Fix from = last;
        last = fix != null && fix.score >= .47f ? fix : null;
        lastTime = now;
        if (last == null || gap < 100 || gap > 1600 || !last.near(from,12 + (int)(gap*.075))) {
            vx = vy = 0;
            heading = last == null ? Float.NaN : observed;
            return;
        }
        float dx = fix.x - from.x, dy = fix.y - from.y;
        float metres = KiboTracker.metresPerPixel(fix.region);
        float length = (float)Math.hypot(dx,dy);
        boolean moving = length * metres >= 1.25f;
        if (Float.isFinite(observed)) heading = observed;
        else if (moving) heading = (float)((Math.toDegrees(Math.atan2(dx,-dy))+360)%360);
        if (!moving) {
            vx = vy = 0;
            return;
        }
        float speedX = dx * 1000f / gap, speedY = dy * 1000f / gap;
        double previousSpeed = Math.hypot(vx,vy);
        if (previousSpeed > 0 && dx*vx+dy*vy > .75 * length * previousSpeed) {
            float x = (speedX+vx)*.5f, y = (speedY+vy)*.5f;
            float seconds = Math.min(.6f,7f / (metres * (float)Math.hypot(x,y)));
            aheadX = x*seconds;
            aheadY = y*seconds;
        }
        vx = speedX;
        vy = speedY;
    }
}
