package app.apbettermap.mobile;

import android.graphics.Bitmap;
import java.nio.ByteBuffer;

/** Optional dense-history accelerator. Used exclusively by the single coverage worker. */
final class TrailCoverage {
    static final int SIDE = 1024;
    private static boolean available = load();
    private static ByteBuffer workspace;

    private TrailCoverage() { }

    private static boolean load() {
        try {
            System.loadLibrary("trail_coverage");
            return true;
        } catch (LinkageError unavailable) {
            return false;
        }
    }

    static boolean available() { return available; }

    static boolean expandMask(Bitmap mask, float radius) {
        if (!available || mask.getRowBytes() != SIDE || mask.getHeight() != SIDE) return false;
        try {
            // One byte of alpha and two bytes of scratch space per pixel, reused across regions.
            if (workspace == null) workspace = ByteBuffer.allocateDirect(3 * SIDE * SIDE);
            workspace.clear();
            mask.copyPixelsToBuffer(workspace);
            workspace.rewind();
            if (!expand(workspace, radius)) return false;
            mask.copyPixelsFromBuffer(workspace);
            return true;
        } catch (LinkageError | OutOfMemoryError unavailable) {
            available = false;
            workspace = null;
            return false;
        }
    }

    private static native boolean expand(ByteBuffer workspace, float radius);
}
