package app.apbettermap.mobile;

import android.graphics.Bitmap;
import java.util.*;

/** Counts shared habitats once per species, but draws each location only once. */
final class LayerTypes {
    private static final Set<String> DETAILED = new HashSet<>(Arrays.asList("宝箱", "挑战", "奇波解谜",
            "可捕捉奇波", "普通生物", "奇波候选出生位置", "奇波蛋", "阅读物", "商店", "采集物",
            "宝箱刷新候选", "支线任务", "NPC", "解谜(雷)", "传送设施"));
    final Map<String, Integer> counts = new TreeMap<>();
    final Map<String, Bitmap> icons = new HashMap<>();
    private final List<Atlas.Point> points = new ArrayList<>();
    final String preference;
    Set<String> selected;

    private LayerTypes(int region, String layer) {
        preference = "types_" + region + "_" + layer;
    }

    static void collect(Atlas.Region region, Atlas.Point point) {
        if (!DETAILED.contains(point.layer.category) || point.layer.name.equals("其他采集物")) return;
        LayerTypes types = region.types.computeIfAbsent(point.layer.name, key -> new LayerTypes(region.index, key));
        types.points.add(point);
        if (point.habitat == null) {
            types.counts.merge(point.name, 1, Integer::sum);
            types.icons.put(point.name, point.icon);
        } else {
            for (String species : point.habitat) {
                types.counts.merge(species, 1, Integer::sum);
                types.icons.putIfAbsent(species, point.layer.variants.getOrDefault(species, point.icon));
            }
        }
    }

    void select(Set<String> names) {
        if (Objects.equals(names, selected)) return;
        selected = names;
        for (Atlas.Point point : points) point.selectTypes(names);
    }

    int pointCount(Set<String> names) {
        if (names == null) return points.size();
        int count = 0;
        for (Atlas.Point point : points) {
            if (point.habitat == null) {
                if (names.contains(point.name)) count++;
            } else {
                for (String species : point.habitat) {
                    if (names.contains(species)) {
                        count++;
                        break;
                    }
                }
            }
        }
        return count;
    }
}
