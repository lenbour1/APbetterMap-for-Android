package app.apbettermap.mobile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A short-lived sequence of HUD observations can refine one persistent world marker. */
final class KiboTracker {
    static final int BEARING = 0, CROSSING = 1, DIRECT = 2;
    private static final float[] WORLD_METRES = {2100, 2500, 1400};
    // At this radius the game can clamp the icon to the rim. Only the bearing is reliable.
    private static final float RIM = .66f;
    private static final double NO_MATCH = Double.POSITIVE_INFINITY;
    private static final long RECENT = 120_000L;
    private static final long MAX_GAP = 2100L;
    final ArrayList<Mark> marks = new ArrayList<>();
    final Set<Long> completed = new HashSet<>();
    private List<Track> previous = Collections.emptyList();
    private TerrainMatcher.Fix lastFix;
    private long lastTime, nextId = 1;

    static float metresPerPixel(int region) { return WORLD_METRES[region] / 8192f; }

    static final class Mark {
        final long id, seen;
        final int region, x, y, fromX, fromY, source;
        Mark(long id, long seen, int region, int x, int y, int fromX, int fromY, int source) {
            this.id = id;
            this.seen = seen;
            this.region = region;
            this.x = x;
            this.y = y;
            this.fromX = fromX;
            this.fromY = fromY;
            this.source = source;
        }
        boolean bearing() { return source == BEARING; }
        private double distance(Mark other) {
            return Math.hypot(x - other.x, y - other.y) * metresPerPixel(region);
        }
        private double angle() { return Math.atan2(y - fromY, x - fromX); }
        private Mark stamped(long key, long time) {
            return new Mark(key,time,region,x,y,fromX,fromY,source);
        }
    }

    private static final class Track {
        Mark last, estimate;
        long time;
        int saved = -1;
        final Mark first;
        double xx, xy, yy, xz, yz;

        Track(Mark point, long now) {
            first = point;
            update(point,now);
        }

        void update(Mark point, long now) {
            time = now;
            last = point;
            if (!point.bearing()) {
                estimate = point;
                return;
            }
            if (estimate != null && estimate.source == DIRECT) return;
            // Least squares over the normals of the sight lines. This gives many
            // independent observations a vote, instead of freezing the first intersection.
            double angle = point.angle();
            double nx = -Math.sin(angle), ny = Math.cos(angle);
            double z = point.fromX*nx + point.fromY*ny;
            xx += nx*nx;
            xy += nx*ny;
            yy += ny*ny;
            xz += nx*z;
            yz += ny*z;
            if (estimate == null || estimate.bearing()) estimate = point;
            double det = xx*yy - xy*xy;
            double samples = xx+yy;
            double minSpread = samples < 2.5 ? .017 : .012;
            if (det < minSpread*samples*samples) return;
            double baseline = Math.hypot(point.fromX-first.fromX,point.fromY-first.fromY);
            if (baseline*metresPerPixel(point.region) < 8) return;
            int x = (int)Math.round((xz*yy-yz*xy)/det);
            int y = (int)Math.round((yz*xx-xz*xy)/det);
            Mark crossing = new Mark(0,0,point.region,x,y,point.fromX,point.fromY,CROSSING);
            if (inside(crossing) && cost(point,crossing) < NO_MATCH && cost(first,crossing) < NO_MATCH) {
                estimate = crossing;
            }
        }

        double match(Mark point) {
            double d = cost(last,point);
            if (!estimate.bearing()) d = Math.min(d,cost(estimate,point));
            if (!last.bearing() || !point.bearing() || d < NO_MATCH) return d;
            // With a blinking rim icon the observer may have moved a substantial
            // distance since the prior visible sample. Bound the angle by that motion.
            double base = Math.hypot(last.fromX-point.fromX,last.fromY-point.fromY);
            double range = Math.min(Math.hypot(last.x-last.fromX,last.y-last.fromY),
                    Math.hypot(point.x-point.fromX,point.y-point.fromY));
            double cosine = Math.cos(last.angle()-point.angle());
            double chord = Math.sqrt(Math.max(0,2-2*cosine))*range;
            return chord <= base + .17*range ? 8 + chord/range : NO_MATCH;
        }
    }

    void restore(Mark mark) {
        marks.add(mark);
        nextId = Math.max(nextId,mark.id+1);
    }
    void disconnect() {
        previous = Collections.emptyList();
        lastFix = null;
    }

    static Mark project(TerrainMatcher.Fix fix, MiniMap.Circle ring, KiboDetector.Hit hit) {
        float dx = hit.x - ring.x, dy = hit.y - ring.y;
        float ratio = 123f * fix.scale / ring.radius;
        boolean rim = dx*dx + dy*dy >= RIM*RIM*ring.radius*ring.radius;
        return new Mark(0,0,fix.region,Math.round(fix.x + dx*ratio),Math.round(fix.y + dy*ratio),
                fix.x,fix.y,rim ? BEARING : DIRECT);
    }

    private static double cost(Mark a, Mark b) {
        if (a.region != b.region) return NO_MATCH;
        if (!a.bearing() && !b.bearing()) {
            double d = a.distance(b);
            return d <= 7 ? d : NO_MATCH;
        }
        if (a.bearing() && b.bearing()) {
            double cosine = Math.cos(a.angle() - b.angle());
            if (cosine < .90) return NO_MATCH;
            return (1 - cosine)*60 + a.distance(b)*.1;
        }
        Mark ray = a.bearing() ? a : b;
        Mark dot = a.bearing() ? b : a;
        double factor = metresPerPixel(ray.region);
        double dx = (dot.x-ray.fromX)*factor, dy = (dot.y-ray.fromY)*factor;
        double angle = ray.angle();
        double along = dx*Math.cos(angle) + dy*Math.sin(angle);
        double across = Math.abs(dx*Math.sin(angle) - dy*Math.cos(angle));
        double lower = Math.hypot(ray.x-ray.fromX,ray.y-ray.fromY)*factor;
        if (along < lower-9 || along > 4*lower || across > Math.max(6,along*.13)) return NO_MATCH;
        return across + 2;
    }

    private int known(Mark point, Set<Integer> used, long wall) {
        int best = -1;
        double distance = NO_MATCH;
        for (int i = marks.size()-1; i >= 0; i--) {
            Mark saved = marks.get(i);
            if (point.region != saved.region || used.contains(i)) continue;
            // A later encounter at a cleared spawn must still be visible on the map.
            if (completed.contains(saved.id) && wall-saved.seen > RECENT) continue;
            if (saved.bearing() || point.bearing()) {
                if (Math.abs(wall - saved.seen) > RECENT && saved.distance(point) > 6) continue;
                if (saved.bearing() && point.bearing() && saved.distance(point) > 20) continue;
            }
            double value = cost(saved, point);
            if (value < distance) {
                distance = value;
                best = i;
            }
        }
        return best;
    }

    private static boolean inside(Mark mark) {
        int min = mark.region == 2 ? 3072 : 0, max = 8192-min;
        return mark.x >= min && mark.y >= min && mark.x < max && mark.y < max;
    }

    /** Called in timestamp order. No vote carries over through a missing or untrusted fix. */
    List<Mark> accept(TerrainMatcher.Fix fix, MiniMap.Circle ring, List<KiboDetector.Hit> hits,
                      long elapsed, long wall) {
        if (fix == null || ring == null || fix.score < .47f) {
            disconnect();
            return Collections.emptyList();
        }
        long gap = elapsed - lastTime;
        if (gap <= 0 || gap > MAX_GAP || !fix.near(lastFix,12 + (int)(gap*.075))) disconnect();
        if (hits.isEmpty()) return Collections.emptyList();
        lastTime = elapsed;
        lastFix = fix;
        List<Track> current = new ArrayList<>(hits.size());
        List<Mark> updates = new ArrayList<>();
        Set<Integer> used = new HashSet<>();
        // Assign the closest pairs first, independent of template score or peak ordering.
        List<Mark> pending = new ArrayList<>();
        for (var hit : hits) {
            Mark point = project(fix,ring,hit);
            if (inside(point)) pending.add(point);
        }
        List<Track> unused = new ArrayList<>();
        for (Track track : previous) if (elapsed-track.time <= MAX_GAP) unused.add(track);
        while (!pending.isEmpty() && !unused.isEmpty()) {
            double best = NO_MATCH;
            int iBest = -1, jBest = -1;
            for (int i = 0; i < pending.size(); i++) for (int j = 0; j < unused.size(); j++) {
                double d = unused.get(j).match(pending.get(i));
                if (d < best) {
                    best = d;
                    iBest = i;
                    jBest = j;
                }
            }
            if (iBest < 0) break;
            Mark point = pending.remove(iBest);
            Track track = unused.remove(jBest);
            track.update(point,elapsed);
            if (track.saved >= 0) used.add(track.saved);
            current.add(track);
        }
        for (Track track : current) {
            Mark point = track.estimate;
            if (track.saved < 0) track.saved = known(point,used,wall);
            if (track.saved < 0) {
                track.saved = marks.size();
                Mark added = point.stamped(nextId++,wall);
                marks.add(added);
                updates.add(added);
            } else {
                Mark old = marks.get(track.saved);
                boolean improve = point.source > old.source;
                if (point.source == old.source) {
                    improve = old.distance(point) >= (point.bearing() ? 5 : 2.5);
                }
                if (improve || Math.abs(wall - old.seen) > 30_000) {
                    Mark fresh = (improve ? point : old).stamped(old.id,wall);
                    marks.set(track.saved,fresh);
                    updates.add(fresh);
                }
            }
            used.add(track.saved);
        }
        for (Mark unconfirmed : pending) current.add(new Track(unconfirmed,elapsed));
        for (Track track : unused) if (!used.contains(track.saved)) current.add(track);
        previous = current;
        return updates;
    }
}
