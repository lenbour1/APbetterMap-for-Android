package app.apbettermap.mobile;

import android.app.Dialog;
import android.net.Uri;
import android.view.View;
import android.widget.*;
import java.io.InputStream;
import java.util.List;
import app.apbettermap.mobile.RouteFiles.Line;
import app.apbettermap.mobile.RouteLibrary.Entry;
import static android.view.ViewGroup.LayoutParams.*;
import static android.widget.LinearLayout.*;
import static app.apbettermap.mobile.Ui.*;

final class RoutePanel {
    private final MapActivity activity;
    private final MapCanvas map;
    private final RouteGuide guide;
    private final Dialog dialog;
    private final LinearLayout content, list, bottom;
    private final TextView title;
    private final ScrollView scroll;
    private int request;
    private int shownIndex;
    private boolean libraryVisible;
    private boolean inBook;
    private int libraryScroll;
    private TextView liveProgress;
    private final Runnable refresh = this::refreshProgress;

    RoutePanel(MapActivity activity, MapCanvas map) {
        this.activity = activity;
        this.map = map;
        guide = Atlas.get(activity).guide;
        dialog = new Dialog(activity) {
            @Override public void cancel() {
                if (inBook) home();
                else super.cancel();
            }
        };
        content = group(activity, VERTICAL, PAPER);
        int pad = dp(activity, 12);
        content.setPadding(pad, 0, pad, dp(activity, 8));
        LinearLayout header = group(activity, HORIZONTAL, 0);
        title = label(activity, "跑图路线", 19, INK, true);
        header.addView(title, fill(activity, WRAP_CONTENT));
        header.addView(button(activity, R.drawable.ic_x, "关闭路线", DARK, dialog::dismiss), row(activity, 46, 50));
        content.addView(header, row(activity, MATCH_PARENT, WRAP_CONTENT));
        scroll = new ScrollView(activity);
        list = group(activity, VERTICAL, 0);
        scroll.addView(list);
        content.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        bottom = group(activity, HORIZONTAL, 0);
        bottom.setPadding(0, dp(activity, 8), 0, 0);
        content.addView(bottom);
    }

    void show(View stage, Uri file) {
        showPanel(dialog, stage, content);
        content.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) {
                content.removeCallbacks(refresh);
            }
        });
        if (file == null) {
            home();
        } else {
            inBook = true;
            loading("正在读取路线");
            int serial = request;
            guide.read(() -> {
                try (InputStream input = ImportFiles.open(activity, file)) {
                    return guide.library.save(RouteFiles.read(input));
                }
            }, entry -> {
                if (valid(serial)) open(entry);
            }, message -> error(serial, message));
        }
    }
    private void reset(String name) {
        request++;
        libraryVisible = false;
        content.removeCallbacks(refresh);
        title.setText(name);
        list.removeAllViews();
        bottom.removeAllViews();
        scroll.scrollTo(0, 0);
    }
    private void loading(String message) {
        reset("跑图路线");
        heading(message);
    }
    private boolean valid(int serial) {
        return request == serial && dialog.isShowing() && !activity.isDestroyed() && !activity.isFinishing();
    }
    private void error(int serial, String message) {
        if (!valid(serial)) return;
        reset("无法读取路线");
        list.addView(label(activity, message, 16, CORAL, false));
        bottom.addView(option(activity, "返回路线库", false, this::home), fill(activity, 46));
        bottom.addView(option(activity, "重新选择", true, this::pick), fill(activity, 46));
    }
    private void pick() {
        dialog.dismiss();
        activity.pickRoute();
    }
    private void home() {
        inBook = false;
        loading("正在读取路线库");
        int serial = request;
        guide.read(guide.library::list, books -> {
            if (!valid(serial)) return;
            reset("跑图路线");
            libraryVisible = true;
            if (guide.line() != null) controls();
            books(books, false);
            books(books, true);
            if (books.isEmpty()) heading("可导入 APbetterMap 路线或 OK-AP 工坊 ZIP");
            bottom.addView(option(activity, "社区工坊 ↗", false, () ->
                    activity.openLink("https://ok-ap-workshop.longersausage.com/")), fill(activity, 48));
            bottom.addView(option(activity, "导入路线", true, this::pick), fill(activity, 48));
            int current = request;
            scroll.post(() -> {
                if (valid(current)) scroll.scrollTo(0, libraryScroll);
            });
        }, message -> error(serial, message));
    }
    private void books(List<Entry> entries, boolean presets) {
        boolean first = true;
        for (Entry entry : entries) {
            if (entry.preset() != presets) continue;
            if (first) {
                heading(presets ? "地图预设" : "已导入");
                first = false;
            }
            String detail = entry.credit + "  ·  " + entry.count + " 段";
            card(entry.title, detail, () -> open(entry));
        }
    }
    private void open(Entry entry) {
        if (libraryVisible) libraryScroll = scroll.getScrollY();
        inBook = true;
        loading("正在加载路线");
        int serial = request;
        guide.read(() -> guide.library.load(entry.id), pack -> {
            if (!valid(serial)) return;
            reset("选择路线段");
            heading(pack.name);
            for (int i = 0; i < pack.lines.size(); i++) {
                int index = i;
                Line line = pack.lines.get(i);
                String detail = Atlas.NAMES[line.region] + "  ·  " + line.points.size() + " 个点";
                if (line.points.size() > 1) detail += "  ·  " + line.length() + " 米";
                String label = pack.lines.size() == 1 && line.name.equals(pack.name) ? "开始引导" : line.name;
                card(label, detail, () -> {
                    guide.start(entry.id, pack, index);
                    viewRoute();
                });
            }
            bottom.addView(option(activity, "返回路线库", false, this::home), fill(activity, 48));
        }, message -> error(serial, message));
    }
    private void viewRoute() {
        dialog.dismiss();
        map.showRoute();
    }
    private void controls() {
        Line current = guide.line();
        heading(guide.name());
        String detail = progressText();
        liveProgress = card(current.name + "  ·  查看路线", detail, this::viewRoute);
        shownIndex = guide.index();
        if (!guide.done() && !guide.paused()) content.postDelayed(refresh, 1000);
        LinearLayout controls = group(activity, HORIZONTAL, 0);
        if (guide.done()) {
            controls.addView(option(activity, "从头开始", true, () -> {
                guide.move(0);
                if (guide.paused()) guide.pause();
                viewRoute();
            }), fill(activity, 46));
            if (guide.hasFollowing()) controls.addView(option(activity, "下一段", false, () -> {
                guide.following();
                viewRoute();
            }), fill(activity, 46));
        } else {
            controls.addView(option(activity, "上一点", false, () -> {
                guide.move(guide.index() - 1);
                home();
            }), fill(activity, 46));
            controls.addView(option(activity, guide.paused() ? "继续引导" : "暂停引导", true, () -> {
                guide.pause();
                home();
            }), fill(activity, 46));
            controls.addView(option(activity, "下一点", false, () -> {
                guide.move(guide.index() + 1);
                home();
            }), fill(activity, 46));
        }
        list.addView(controls);
        LinearLayout actions = group(activity, HORIZONTAL, 0);
        actions.addView(option(activity, "从最近点开始", false, () -> {
            int index = guide.nearest(ProjectionService.location());
            if (index < 0) {
                Toast.makeText(activity, "请先在" + Atlas.NAMES[current.region] + "中定位", Toast.LENGTH_SHORT).show();
                return;
            }
            guide.move(index);
            if (guide.paused()) guide.pause();
            viewRoute();
        }), fill(activity, 46));
        TextView end = option(activity, "结束引导", false, () -> {
            guide.stop();
            dialog.dismiss();
        });
        end.setTextColor(text(activity,CORAL));
        actions.addView(end, fill(activity, 46));
        list.addView(actions);
    }
    private String progressText() {
        return activity.getString(R.string.route_status, Atlas.NAMES[guide.line().region],
                guide.summary(ProjectionService.location()));
    }
    private void refreshProgress() {
        if (!libraryVisible || !dialog.isShowing()) return;
        if (guide.line() == null || (guide.done() && shownIndex != guide.index())) {
            home();
            return;
        }
        liveProgress.setText(progressText());
        content.postDelayed(refresh, 1000);
    }
    private void heading(String name) {
        TextView label = label(activity, name, 16, DARK, true);
        label.setPadding(dp(activity, 4), dp(activity, 12), 0, dp(activity, 6));
        list.addView(label, row(activity, MATCH_PARENT, WRAP_CONTENT));
    }
    private TextView card(String name, String detail, Runnable open) {
        LinearLayout item = group(activity, HORIZONTAL, 0);
        item.setContentDescription(name);
        item.setBackground(bg(activity, MINT, 12));
        int pad = dp(activity, 11);
        item.setPadding(pad, pad, pad, pad);
        LinearLayout column = group(activity, VERTICAL, 0);
        column.addView(label(activity, name, 16, INK, true));
        TextView info = label(activity, detail, 15, DARK, false);
        info.setPadding(0, dp(activity, 4), 0, 0);
        column.addView(info);
        item.addView(column, fill(activity, WRAP_CONTENT));
        ImageView arrow = new ImageView(activity);
        arrow.setImageDrawable(icon(activity, R.drawable.ic_chevron_down, GREEN));
        arrow.setRotation(-90);
        item.addView(arrow, row(activity, 24, 24));
        click(item, open);
        LinearLayout.LayoutParams params = row(activity, MATCH_PARENT, WRAP_CONTENT);
        params.bottomMargin = dp(activity, 6);
        list.addView(item, params);
        return info;
    }
}
