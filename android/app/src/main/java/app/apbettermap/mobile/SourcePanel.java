package app.apbettermap.mobile;

import android.app.AlertDialog;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import static android.view.ViewGroup.LayoutParams.*;
import static app.apbettermap.mobile.Ui.*;

final class SourcePanel {
    private final MapActivity activity;
    private final LinearLayout list;

    SourcePanel(MapActivity activity) {
        this.activity = activity;
        list = group(activity, LinearLayout.VERTICAL, 0);
        list.setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), dp(activity, 18));
    }
    void about() {
        section("星原随行  v" + UpdatePanel.version(activity));
        paragraph("《蓝色星原：旅谣》非官方安卓外置地图", list);
        link("GitHub 仓库", "lenbour1 / APbetterMap-for-Android", UpdatePanel.REPOSITORY);
        section("致谢");
        link("KaCarl19 / APbetterMap", "感谢上游作者 KaCarl19 提供坐标系、点位格式和预设路线。本项目是其安卓适配分支。",
                "https://github.com/KaCarl19/APbetterMap");
        paragraph("感谢蓝色星原 WIKI、星原档案室、素素地图、故障杭州人、OK-AP 社区路线作者和 Lucide 图标项目。", list);
        if (Atlas.get(activity).prefs.getBoolean(PixelSkin.UNLOCKED, false)) {
            paragraph("像素探险的密叶和细枝边框参考了 Re-Logic《泰拉瑞亚》的 Leaf 与 TwigLeaf。", list);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        AlertDialog about = new AlertDialog.Builder(activity).setTitle("关于").setView(scroll)
                .setNeutralButton("素材来源与致谢", null)
                .setPositiveButton("关闭", null).show();
        about.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> new SourcePanel(activity).show());
    }
    void show() {
        section("项目与适配");
        link("KaCarl19 / APbetterMap", "星原随行的直接上游。电脑版提供地图坐标、点位格式和预设路线。",
                "https://github.com/KaCarl19/APbetterMap");
        link("星原随行 · Android " + UpdatePanel.version(activity), "安卓适配分支，提供本机定位、悬浮地图与跑图引导。",
                UpdatePanel.REPOSITORY + "/tree/main/android");
        section("地图与点位");
        link("蓝色星原：旅谣 WIKI", "新芽山谷、弗利斯城邦的底图瓦片。", "https://wiki.biligame.com/ap");
        link("星原档案室", "夏露露村底图、互动点位、点位图标、区域轮廓和地名。", "https://promilia.wiki/");
        link("素素地图", "游戏图标、点位与图层对应关系。部分图标按位置叠加头像和原有边框。游戏图片版权归上海蛮啾。", "https://lsxy.susudesu.com/");
        link("CC BY-NC 4.0", "素素地图内容采用署名、非商业性使用许可。", "https://creativecommons.org/licenses/by-nc/4.0/deed.zh-hans");
        paragraph("星原随行由玩家制作，独立于游戏官方和各素材站。社区点位、识别结果与游戏实际情况可能有出入。", list);
        section("跑图路线");
        link("故障杭州人 · 预设路线", "完整扫图、极简扫图、Boss 和幻蝶与影蝠路线由上游根据视频整理。",
                "https://www.bilibili.com/video/BV1Db1rzeEpw/");
        link("OK-AP 创意工坊", "社区路线与巡游由各自作者制作。导入时仅提取地图坐标和路线信息。",
                "https://ok-ap-workshop.longersausage.com/");
        section("界面与使用说明");
        link("Xaero’s Minimap", "方形与圆形小地图参考了此模组的视觉布局。", "https://www.mcmod.cn/class/1701.html");
        paragraph("《蓝色星原：旅谣》由积咪网络开发、蛮啾网络发行。各项美术素材归原权利人所有。个人地图包仅供个人非商业使用，请勿二次分发。", list);
        disclosure("上游素材说明", "sources.txt");
        disclosure("Lucide 图标许可", "Lucide-LICENSE.txt");
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        new AlertDialog.Builder(activity).setTitle("素材来源与致谢").setView(scroll)
                .setPositiveButton("关闭", null).show();
    }
    private void section(String title) {
        TextView heading = label(activity, title, 18, INK, true);
        heading.setPadding(0, dp(activity, 16), 0, dp(activity, 6));
        list.addView(heading, row(activity, MATCH_PARENT, WRAP_CONTENT));
    }
    private void paragraph(String text, LinearLayout target) {
        TextView body = label(activity, text, 15, INK, false);
        body.setLineSpacing(dp(activity, 3), 1);
        body.setPadding(0, dp(activity, 3), 0, dp(activity, 8));
        target.addView(body, row(activity, MATCH_PARENT, WRAP_CONTENT));
    }
    private void link(String title, String description, String url) {
        LinearLayout item = group(activity, LinearLayout.VERTICAL, 0);
        item.setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 4));
        item.setBackground(bg(activity, 0xffedf7f0, 12));
        item.addView(label(activity, title + "  ↗", 16, GREEN, true), row(activity, MATCH_PARENT, WRAP_CONTENT));
        paragraph(description, item);
        click(item, () -> activity.openLink(url));
        LinearLayout.LayoutParams layout = row(activity, MATCH_PARENT, WRAP_CONTENT);
        layout.topMargin = dp(activity, 7);
        list.addView(item, layout);
    }
    private void disclosure(String title, String file) {
        TextView toggle = label(activity, activity.getString(R.string.disclosure_closed, title), 16, GREEN, true);
        TextView body = label(activity, "", 15, INK, false);
        body.setLineSpacing(dp(activity, 3), 1);
        body.setVisibility(View.GONE);
        click(toggle, () -> {
            boolean opening = body.getVisibility() != View.VISIBLE;
            if (opening && body.length() == 0) {
                try {
                    String original = Atlas.get(activity).text(file);
                    body.setText(file.equals("sources.txt") ? readableNotice(original) : original);
                } catch (IOException missing) {
                    body.setText("此地图包缺少该说明，可通过上方项目链接查阅。");
                }
            }
            toggle.setText(activity.getString(opening ? R.string.disclosure_open : R.string.disclosure_closed, title));
            body.setVisibility(opening ? View.VISIBLE : View.GONE);
        });
        list.addView(toggle, row(activity, MATCH_PARENT, 48));
        list.addView(body, row(activity, MATCH_PARENT, WRAP_CONTENT));
    }
    static String readableNotice(String original) {
        StringBuilder result = new StringBuilder();
        for (String raw : original.split("\n")) {
            String line = raw.trim().replace("**", "").replace("\u0060", "")
                    .replaceAll("\\[([^]]+)]\\((https?://[^)]+)\\)", "$1（$2）");
            if (line.isEmpty() || line.startsWith("| 素材 |") || line.startsWith("| ---")) continue;
            if (line.startsWith("|")) {
                for (String column : line.split("\\|")) {
                    if (!column.trim().isEmpty()) result.append(column.trim()).append('\n');
                }
                result.append('\n');
            } else result.append(line.startsWith("- ") ? line.substring(2) : line).append("\n\n");
        }
        return result.toString().trim();
    }
}
