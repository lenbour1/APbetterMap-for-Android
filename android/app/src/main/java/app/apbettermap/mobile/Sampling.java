package app.apbettermap.mobile;

/** Shared capture limits and start-to-start scheduling. */
final class Sampling {
    static final String KEY = "samplingHz";
    static final int MIN_HZ = 1, MAX_HZ = 8, DEFAULT_HZ = 2;

    static int interval(int hz) {
        return (1000+hz-1)/hz;
    }
    static long remaining(long started, long now, int interval) {
        return Math.max(16,interval-Math.max(0,now-started));
    }
    private Sampling() { }
}
