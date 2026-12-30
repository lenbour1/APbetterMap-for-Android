package app.apbettermap.mobile;

/** Single-worker, time-based tracking. Retain the old position only as a search hint. */
final class Tracker {
    private final TerrainMatcher matcher;
    private MiniMap.Circle circle, knownRing;
    private TerrainMatcher.Fix last;
    private long lastTime, nextFull, nextDetect;
    private int staticSamples, lost;
    private byte[] prior;
    String state = "等待小地图";
    TerrainMatcher.Fix fix;
    int nextDelay;

    Tracker(TerrainMatcher matcher) { this.matcher = matcher; }
    MiniMap.Circle readHint() { return fix == null ? null : circle; }
    java.util.List<KiboDetector.Hit> findSpecial(MiniMap.Frame frame, KiboDetector detector) {
        if (fix == null || fix.score < .47f) return java.util.Collections.emptyList();
        return detector.find(frame,circle);
    }
    void reset() {
        circle = knownRing = null;
        fix = last = null;
        lastTime = nextFull = nextDetect = 0;
        staticSamples = lost = 0;
        prior = null;
    }
    private boolean unchanged(MiniMap.Frame frame, MiniMap.Circle c) {
        boolean ready = prior != null && prior.length == frame.gray.length;
        if (!ready) prior = new byte[frame.gray.length];
        int change = 0, count = 0;
        int extent = Math.round(c.radius * .68f);
        for (int dy = -extent; dy <= extent; dy += 3) {
            for (int dx = -extent; dx <= extent; dx += 3) {
                if (dx*dx + dy*dy < c.radius*c.radius*.1f) continue;
                int p = (Math.round(c.y) + dy) * frame.width + Math.round(c.x) + dx;
                change += Math.abs((frame.gray[p]&255) - (prior[p]&255));
                prior[p] = frame.gray[p];
                count++;
            }
        }
        return ready && change < count * 1.15;
    }

    void step(MiniMap.Frame frame, int base, MiniMap.Circle manual, long now, int interval) {
        nextDelay = interval;
        boolean locked = fix != null;
        fix = null;
        if (knownRing != null && MiniMap.visible(frame,knownRing)) {
            // Menus can contain circular terrain and the same map texture as the HUD.
            // Once tracking is established, only trust the verified location of the rim.
            circle = knownRing;
        } else if (knownRing != null && now-lastTime < 3500) {
            circle = null;
        } else if (!MiniMap.visible(frame,circle)) {
            circle = null;
            // A restricted read contains no current pixels outside the last ring.
            if (frame.full && now >= nextDetect) {
                circle = manual == null ? MiniMap.detect(frame,base) : MiniMap.calibrated(frame,manual);
                nextDetect = now + 1400;
            }
        }
        if (!frame.inside(circle)) {
            state = "等待小地图";
            nextDelay = Math.max(interval,1000);
            return;
        }
        boolean same = unchanged(frame,circle);
        staticSamples = same ? staticSamples + 1 : 0;
        long elapsed = now - lastTime;
        if (locked && same) {
            if (staticSamples >= 3) nextDelay = Math.max(1000,interval);
            if (elapsed < 4000) {
                fix = last;
                return;
            }
            // Recheck the same patch periodically, without scanning the entire atlas.
            fix = matcher.local(frame,circle,last,12);
        } else if (last != null && elapsed < 3600 && lost < 3) {
            int radius = 12 + (int)(elapsed * .075);
            fix = matcher.local(frame,circle,last,radius);
            if (fix != null && !fix.near(last,radius)) fix = null;
        }
        if (fix == null && now >= nextFull) {
            fix = matcher.global(frame,circle,-1);
            if (last != null && elapsed < 3500 && fix != null && !fix.near(last,16 + (int)(elapsed*.08))) fix = null;
            nextFull = now + (lost > 4 ? 2400 : 950);
        }
        if (fix != null) {
            state = "已定位";
            if (locked) knownRing = circle;
            last = fix;
            lastTime = now;
            lost = 0;
        } else {
            state = lost >= 3 ? "请校准小地图" : "搜索位置中";
            lost++;
            nextDelay = Math.max(interval,500);
        }
    }
    MiniMap.Circle circle(int base) {
        return circle == null ? MiniMap.defaultCircle(base) : circle;
    }
}
