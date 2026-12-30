package app.apbettermap.mobile;

import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.*;
import static android.widget.LinearLayout.*;
import static app.apbettermap.mobile.Ui.*;

/** Keep changes local to this dialog until Apply, including collapsed groups. */
final class LayerPanel {
    private static final String[][] GROUPS = {
            {"宝箱与收集", "宝箱", "宝箱刷新候选", "星律", "乌咪", "观景点", "阅读物", "精装典籍", "信件", "闪光调查点"},
            {"挑战与解谜", "挑战", "探索挑战", "奇波解谜", "解谜(水)", "解谜(雷)", "解谜(风)", "元素祭坛", "场景玩法"},
            {"奇波与生物", "可捕捉奇波", "奇波对决", "奇波对决中心", "普通生物", "奇波候选出生位置", "奇波蛋", "奇波蛋刷新候选", "装饰蛋", "投食点"},
            {"地区首领", "地区首领"},
            {"传送与设施", "传送设施", "传送点", "星脉节点", "出生与传送落点", "飞空艇", "商店"},
            {"野外采集", "采集物"},
            {"资源建筑", "伐木场", "采石场", "采矿场", "采集小屋", "采集建筑", "建筑修复点"},
            {"任务与互动", "NPC", "支线任务", "地区委托", "任务配置点", "交互点", "地图标记", "拍照点"}
    };
    private final MapActivity activity;
    private final Atlas atlas;
    private final Atlas.Region region;
    private final Map<String, CheckBox> checks = new LinkedHashMap<>();
    private final Map<String, Set<String>> narrowed = new HashMap<>();
    private final Map<String, TextView> detailButtons = new HashMap<>();
    private final Map<String, TextView> totals = new HashMap<>();
    private final LinearLayout list;

    LayerPanel(MapActivity activity, Atlas.Region region) {
        this.activity = activity;
        this.region = region;
        atlas = Atlas.get(activity);
        list = group(activity, VERTICAL, 0);
        region.types.forEach((key, types) -> {
            if (types.selected != null) narrowed.put(key, types.selected);
        });
    }

    void show(View stage, MapCanvas map) {
        Dialog dialog = new Dialog(activity);
        LinearLayout panel = group(activity, VERTICAL, PAPER);
        LinearLayout heading = group(activity, HORIZONTAL, 0);
        heading.setPadding(dp(activity, 16), 0, dp(activity, 12), 0);
        heading.addView(label(activity, "筛选图层", 19, INK, true), fill(activity, 52));
        CheckBox hide = check("隐藏已完成", atlas.prefs.getBoolean("hideDone", true));
        heading.addView(hide, row(activity, WRAP_CONTENT, 48));
        panel.addView(heading);
        ScrollView scroll = new ScrollView(activity);
        panel.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        scroll.addView(list);
        list.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);
        Map<String, List<String>> categories = new TreeMap<>();
        for (String key : region.counts.keySet()) {
            String main = switch (key) {
                case "金质宝箱" -> "宝箱";
                case "奇波对决" -> key;
                default -> region.layers.get(key).category;
            };
            categories.computeIfAbsent(main, unused -> new ArrayList<>()).add(key);
        }
        for (String[] group : GROUPS) {
            List<String> keys = new ArrayList<>();
            for (int i = 1; i < group.length; i++) {
                List<String> children = categories.remove(group[i]);
                if (children != null) keys.addAll(children);
            }
            if (!keys.isEmpty()) section(group[0], keys);
        }
        if (!categories.isEmpty()) {
            List<String> other = new ArrayList<>();
            for (List<String> children : categories.values()) other.addAll(children);
            section("其他", other);
        }
        LinearLayout actions = group(activity, HORIZONTAL, 0);
        int pad = dp(activity, 6);
        actions.setPadding(pad, pad, pad, pad);
        for (boolean checked : new boolean[]{true, false}) {
            actions.addView(option(activity, checked ? "全选" : "全不选", false, () -> {
                for (String key : checks.keySet()) setWhole(key, checked);
            }), fill(activity, 48));
        }
        actions.addView(option(activity, "取消", false, dialog::dismiss), fill(activity, 48));
        actions.addView(option(activity, "应用", true, () -> {
            SharedPreferences.Editor changes = atlas.prefs.edit().putBoolean("hideDone", hide.isChecked());
            for (Map.Entry<String, CheckBox> item : checks.entrySet()) {
                String key = item.getKey();
                boolean on = item.getValue().isChecked();
                if (on != region.visible.get(key)) atlas.setLayer(key, on, changes);
            }
            region.types.forEach((key, types) -> {
                Set<String> selected = narrowed.get(key);
                if (Objects.equals(types.selected, selected)) return;
                types.select(selected);
                if (selected == null) changes.remove(types.preference);
                else changes.putStringSet(types.preference, selected);
            });
            changes.apply();
            map.setHideDone(hide.isChecked());
            ProjectionService.refreshOverlay();
            dialog.dismiss();
        }), fill(activity, 48));
        panel.addView(actions);
        showPanel(dialog, stage, panel);
    }

    private CheckBox check(String text, boolean checked) {
        CheckBox box = new CheckBox(activity);
        box.setText(text);
        box.setTextSize(15);
        box.setTextColor(INK);
        box.setButtonTintList(ColorStateList.valueOf(GREEN));
        box.setChecked(checked);
        return box;
    }

    static ImageView iconView(MapActivity activity) {
        ImageView icon = new ImageView(activity);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setBackground(bg(activity, DARK, 10));
        int pad = dp(activity, 4);
        icon.setPadding(pad, pad, pad, pad);
        return icon;
    }
    private ImageView iconFor(String key) {
        Atlas.Layer layer = region.layers.get(key);
        ImageView icon = iconView(activity);
        if (layer.icon != null) icon.setImageBitmap(layer.icon);
        else icon.setImageDrawable(bg(activity, layer.color, 16));
        return icon;
    }

    private void setWhole(String key, boolean checked) {
        if (narrowed.remove(key) != null) updateDetail(key);
        checks.get(key).setChecked(checked);
    }
    private void updateDetail(String key) {
        Set<String> selected = narrowed.get(key);
        String text = selected == null ? "细分" : activity.getString(R.string.layer_count,
                selected.size(), region.types.get(key).counts.size());
        detailButtons.get(key).setText(text);
        totals.get(key).setText(String.valueOf(region.types.get(key).pointCount(selected)));
    }
    private void detail(LinearLayout item, String key) {
        LayerTypes types = region.types.get(key);
        TextView open = option(activity, "细分", false, () -> {
            CheckBox box = checks.get(key);
            Set<String> initial = box.isChecked() ? narrowed.get(key) : Collections.emptySet();
            new TypePanel(activity, types, initial).show(activity.getWindow().getDecorView(), key, selected -> {
                box.setChecked(!selected.isEmpty());
                if (selected.isEmpty() || selected.size() == types.counts.size()) narrowed.remove(key);
                else narrowed.put(key, selected);
                updateDetail(key);
            });
        });
        open.setContentDescription(key + "细分");
        open.setTextSize(14);
        detailButtons.put(key, open);
        updateDetail(key);
        item.addView(open, row(activity, 62, 48));
    }
    private void section(String name, List<String> keys) {
        LinearLayout header = group(activity, HORIZONTAL, 0);
        header.setBackground(bg(activity, MINT, 12));
        LinearLayout.LayoutParams margin = row(activity, MATCH_PARENT, WRAP_CONTENT);
        margin.topMargin = dp(activity, 6);
        list.addView(header, margin);
        LinearLayout toggle = group(activity, HORIZONTAL, 0);
        toggle.setContentDescription(name);
        toggle.setMinimumHeight(dp(activity, 52));
        ImageView arrow = new ImageView(activity);
        arrow.setImageDrawable(icon(activity, R.drawable.ic_chevron_down, GREEN));
        arrow.setRotation(-90);
        toggle.addView(arrow, row(activity, 26, 26));
        toggle.addView(iconFor(keys.get(0)), row(activity, 32, 32));
        TextView title = label(activity, name, 16, INK, true);
        title.setPadding(dp(activity, 7), 0, 0, 0);
        toggle.addView(title, fill(activity, WRAP_CONTENT));
        TextView count = label(activity, "", 14, DARK, false);
        toggle.addView(count, row(activity, WRAP_CONTENT, 48));
        header.addView(toggle, fill(activity, WRAP_CONTENT));
        TextView batch = label(activity, "", 14, GREEN, true);
        batch.setContentDescription(name + "整组切换");
        batch.setGravity(Gravity.CENTER);
        header.addView(batch, row(activity, 62, 48));
        LinearLayout children = group(activity, VERTICAL, 0);
        children.setVisibility(View.GONE);
        list.addView(children);
        click(toggle, () -> {
            boolean expand = children.getVisibility() != View.VISIBLE;
            children.setVisibility(expand ? View.VISIBLE : View.GONE);
            arrow.setRotation(expand ? 0 : -90);
        });
        Runnable sync = () -> {
            int n = 0;
            for (String key : keys) if (checks.get(key).isChecked()) n++;
            count.setText(activity.getString(R.string.layer_count, n, keys.size()));
            batch.setText(n == keys.size() ? "清空组" : "选整组");
        };
        click(batch, () -> {
            boolean select = false;
            for (String key : keys) if (!checks.get(key).isChecked()) select = true;
            for (String key : keys) setWhole(key, select);
        });
        for (String key : keys) {
            LinearLayout item = group(activity, HORIZONTAL, 0);
            item.setMinimumHeight(dp(activity, 48));
            item.setPadding(dp(activity, 26), 0, dp(activity, 16), 0);
            item.addView(iconFor(key), row(activity, 32, 32));
            CheckBox box = check(key, Boolean.TRUE.equals(region.visible.get(key)));
            checks.put(key, box);
            box.setOnCheckedChangeListener((v, checked) -> {
                if (!checked && narrowed.remove(key) != null) updateDetail(key);
                sync.run();
            });
            item.addView(box, fill(activity, WRAP_CONTENT));
            TextView total = label(activity, String.valueOf(region.counts.get(key)), 15, DARK, false);
            totals.put(key, total);
            if (region.types.containsKey(key)) detail(item, key);
            item.addView(total);
            click(item, box::toggle);
            children.addView(item, row(activity, MATCH_PARENT, WRAP_CONTENT));
        }
        sync.run();
    }
}
