package app.apbettermap.mobile;

/** A trail needs two consecutive fixes. Never bridge a menu, pause, teleport or region switch. */
final class TrailRecorder {
    static final class Segment {
        final int region, x0, y0, x1, y1;
        Segment(int region, int x0, int y0, int x1, int y1) {
            this.region = region;
            this.x0 = x0;
            this.y0 = y0;
            this.x1 = x1;
            this.y1 = y1;
        }
    }

    private TerrainMatcher.Fix previous;
    private long previousTime;
    private boolean started;
    private int anchorX, anchorY;

    void disconnect() {
        previous = null;
        started = false;
    }

    Segment accept(TerrainMatcher.Fix point, long now) {
        if (point == null || point.score < .47f) {
            disconnect();
            return null;
        }
        long gap = now - previousTime;
        TerrainMatcher.Fix from = previous;
        previousTime = now;
        previous = point;
        if (from == null || gap <= 0 || gap > 2100 || !point.near(from,12+(int)(gap*.075))) {
            started = false;
            anchorX = point.x;
            anchorY = point.y;
            return null;
        }
        // Smooth a single noisy observation. Stationary fixes stay in the same footprint.
        int x = (point.x + from.x) / 2;
        int y = (point.y + from.y) / 2;
        int dx = x-anchorX, dy = y-anchorY;
        if (started && dx*dx + dy*dy < 100) return null;
        Segment segment = new Segment(point.region,anchorX,anchorY,x,y);
        started = true;
        anchorX = x;
        anchorY = y;
        return segment;
    }
}
