package app.apbettermap.mobile;

import java.util.HashSet;
import java.util.Set;

/** Main-thread state consumed by the activity, map windows and sampling controls. */
final class TrackingState {
    private final Set<Runnable> viewers = new HashSet<>();
    TerrainMatcher.Fix fix;
    String status = "离线浏览", limit = "";
    boolean active;
    int interval;

    void watch(Runnable viewer) { viewers.add(viewer); }
    void unwatch(Runnable viewer) { viewers.remove(viewer); }

    void publish(boolean active, String status, TerrainMatcher.Fix fix, int interval, String limit) {
        this.active = active;
        this.status = status;
        this.fix = fix;
        this.interval = interval;
        this.limit = limit;
        // A callback can detach a dialog or window while another observer is still pending.
        for (Runnable viewer : viewers.toArray(new Runnable[0])) viewer.run();
    }
}
