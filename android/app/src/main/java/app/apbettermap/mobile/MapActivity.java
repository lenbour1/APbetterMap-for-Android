package app.apbettermap.mobile;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;

import static android.view.Gravity.*;
import static android.view.ViewGroup.LayoutParams.*;
import static android.widget.LinearLayout.*;
import static app.apbettermap.mobile.Ui.*;

public final class MapActivity extends Activity {
    private static final int OVERLAY = 11, CAPTURE = 12, NOTIFICATIONS = 13, MAP_PACK = 14, ROUTES = 15;
    private TextView choosePackage, packageMessage;
    private Atlas atlas;
    private MapCanvas map;
    private TextView region, search, start, status, trailLegend;
    private FrameLayout stage;
    private LinearLayout toolbar, locationPanel, details, trailPanel;
    private int current;
    private boolean authorizing;
    private final Runnable observer = this::refresh;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!MapPackage.ready(this)) {
            firstRun();
            return;
        }
        atlas = Atlas.get(this);
        authorizing = state != null && state.getBoolean("authorizing");
        FrameLayout root = new FrameLayout(this);
        stage = new FrameLayout(this);
        map = new MapCanvas(this);
        root.addView(map,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        root.addView(stage,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((view,insets) -> {
                android.graphics.Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                stage.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return insets;
            });
        }
        setContentView(root);
        topControls();
        bottomControls();
        map.onPoint = this::pointDetails;
        map.onSpecial = this::specialDetails;
        map.onLoaded = () -> {
            current = map.data.index;
            atlas.prefs.edit().putInt("region",current).apply();
            region.setText(Atlas.NAMES[current]);
            search.setText("搜索点位");
        };
        current = atlas.prefs.getInt("region",0);
        region.setText(Atlas.NAMES[current]);
        map.load(current);
    }

    private void firstRun() {
        ScrollView page = new ScrollView(this);
        page.setBackgroundColor(PAPER);
        page.setFillViewport(true);
        LinearLayout column = group(this,VERTICAL,0);
        column.setGravity(CENTER);
        column.setPadding(dp(this,26),dp(this,52),dp(this,26),dp(this,52));
        TextView title = label(this,"星原随行",30,DARK,true);
        title.setGravity(CENTER);
        column.addView(title,row(this,MATCH_PARENT,58));
        TextView intro = label(this,"首次使用，请导入用电脑版 APbetterMap 制作的个人地图包。导入后即可离线浏览三张地图和预设路线。",16,INK,false);
        intro.setMaxWidth(dp(this,420));
        intro.setLineSpacing(dp(this,4),1f);
        intro.setPadding(0,dp(this,12),0,dp(this,26));
        column.addView(intro,row(this,WRAP_CONTENT,WRAP_CONTENT));
        choosePackage = action(this,R.drawable.ic_map,"选择个人地图包",Color.WHITE,GREEN,()->pickFile(MAP_PACK));
        column.addView(choosePackage,row(this,WRAP_CONTENT,52));
        TextView help = action(this,R.drawable.ic_info,"查看制作方法",DARK,MINT,
                ()->openLink("https://github.com/lenbour1/APbetterMap/tree/main/android#准备个人地图包"));
        LinearLayout.LayoutParams p = row(this,WRAP_CONTENT,48);
        p.topMargin = dp(this,14);
        column.addView(help,p);
        packageMessage = label(this,"",15,DARK,true);
        packageMessage.setGravity(CENTER);
        packageMessage.setPadding(0,dp(this,12),0,0);
        column.addView(packageMessage,row(this,WRAP_CONTENT,WRAP_CONTENT));
        page.addView(column);
        setContentView(page);
    }

    void openLink(String address) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address)));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this,"请先安装浏览器",Toast.LENGTH_LONG).show();
        }
    }
    void pickRoute() { pickFile(ROUTES); }
    private void pickFile(int request) {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),request);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this,"无法打开系统文件选择器",Toast.LENGTH_LONG).show();
        }
    }
    private void importPackage(Uri uri) {
        choosePackage.setEnabled(false);
        packageMessage.setTextColor(DARK);
        packageMessage.setText("正在校验地图、定位索引和点位…");
        Context app = getApplicationContext();
        new Thread(() -> {
            try (InputStream input = ImportFiles.open(app,uri)) {
                MapPackage.install(app,input);
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    choosePackage.setEnabled(true);
                    packageMessage.setTextColor(CORAL);
                    packageMessage.setText(R.string.atlas_failed);
                });
                return;
            }
            runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) recreate(); });
        },"map-import").start();
    }

    private void topControls() {
        LinearLayout top = group(this,HORIZONTAL,PAPER);
        region = label(this,"",17,INK,true);
        region.setPadding(dp(this,16),0,dp(this,10),0);
        region.setCompoundDrawablePadding(dp(this,4));
        region.setCompoundDrawablesWithIntrinsicBounds(null,null,icon(this,R.drawable.ic_chevron_down,GREEN),null);
        click(region,this::pickRegion);
        top.addView(region,row(this,WRAP_CONTENT,52));
        View line = new View(this);
        line.setBackgroundColor(0xffcbd6d1);
        top.addView(line,row(this,1,24));
        search = label(this,"载入中",15,0xff3d5d55,false);
        search.setPadding(dp(this,12),0,0,0);
        search.setSingleLine();
        search.setCompoundDrawablePadding(dp(this,6));
        search.setCompoundDrawablesWithIntrinsicBounds(icon(this,R.drawable.ic_search,GREEN),null,null,null);
        click(search,this::find);
        top.addView(search,fill(this,52));
        top.addView(button(this,R.drawable.ic_settings_2,"定位设置",GREEN,this::options),row(this,50,52));
        stage.addView(top,place(this,MATCH_PARENT,52,TOP|CENTER_HORIZONTAL,14,12));
        toolbar = group(this,VERTICAL,PAPER);
        toolbar.addView(button(this,R.drawable.ic_layers,"筛选图层",GREEN,()->{
            exitTrail();
            pointDetails(null);
            layers();
        }),row(this,48,48));
        toolbar.addView(button(this, R.drawable.ic_map_pinned, "跑图路线", GREEN, () -> {
            exitTrail();
            new RoutePanel(this, map).show(stage, null);
        }), row(this,48,48));
        toolbar.addView(button(this,R.drawable.ic_plus,"放大",INK,()->map.zoomBy(1.5f)),row(this,48,48));
        toolbar.addView(button(this,R.drawable.ic_minus,"缩小",INK,()->map.zoomBy(1/1.5f)),row(this,48,48));
        toolbar.addView(button(this,R.drawable.ic_locate_fixed,"回到角色或地图中心",GREEN,()->{
            exitTrail();
            pointDetails(null);
            map.follow();
        }),row(this,48,48));
        FrameLayout.LayoutParams buttons = place(this,48,WRAP_CONTENT,END|TOP,14,0);
        buttons.topMargin = dp(this,78);
        stage.addView(toolbar,buttons);
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            int space = r-l-stage.getPaddingLeft()-stage.getPaddingRight();
            boolean wide = r-l > b-t && space >= dp(this,560);
            toolbar.setOrientation(wide ? HORIZONTAL : VERTICAL);
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) toolbar.getLayoutParams();
            int w = dp(this,wide ? 240 : 48);
            if (p.width != w) {
                p.width = w;
                p.gravity = wide ? END|BOTTOM : END|TOP;
                p.topMargin = wide ? 0 : dp(this,78);
                p.bottomMargin = wide ? dp(this,18) : 0;
                toolbar.setLayoutParams(p);
            }
            status.setVisibility(space >= dp(this,340) ? View.VISIBLE : View.GONE);
        });
    }

    private void bottomControls() {
        locationPanel = group(this,HORIZONTAL,PAPER);
        locationPanel.setPadding(dp(this,6),dp(this,6),dp(this,6),dp(this,6));
        status = label(this,"离线浏览",15,DARK,true);
        status.setGravity(CENTER);
        status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);
        locationPanel.addView(status,row(this,94,46));
        TextView trail = action(this,R.drawable.ic_route,"足迹",GREEN,MINT,this::footprints);
        trail.setPadding(dp(this,8),0,dp(this,8),0);
        LinearLayout.LayoutParams trailParams = row(this,WRAP_CONTENT,46);
        trailParams.setMarginEnd(dp(this,6));
        locationPanel.addView(trail,trailParams);
        start = action(this,R.drawable.ic_scan,"悬浮定位",Color.WHITE,GREEN,this::startOrStop);
        start.setPadding(dp(this,10),0,dp(this,10),0);
        locationPanel.addView(start,row(this,WRAP_CONTENT,46));
        stage.addView(locationPanel,place(this,WRAP_CONTENT,WRAP_CONTENT,BOTTOM|START,14,16));
        trailPanel = group(this,HORIZONTAL,PAPER);
        trailPanel.setPadding(dp(this,12),dp(this,6),dp(this,6),dp(this,6));
        trailLegend = label(this,"",14,DARK,true);
        click(trailLegend,this::footprints);
        trailPanel.addView(trailLegend,row(this,144,46));
        trailPanel.addView(action(this,R.drawable.ic_x,"退出总览",Color.WHITE,GREEN,this::exitTrail),row(this,WRAP_CONTENT,46));
        trailPanel.setVisibility(View.GONE);
        stage.addView(trailPanel,place(this,WRAP_CONTENT,WRAP_CONTENT,BOTTOM|START,14,16));
    }
    private void updateLegend() {
        trailLegend.setText(getString(R.string.trail_legend, atlas.trails.style.sizes[MapAppearance.COVERAGE]));
    }
    private void exitTrail() {
        if (trailPanel.getVisibility() != View.VISIBLE) return;
        map.endTrail();
        trailPanel.setVisibility(View.GONE);
        locationPanel.setVisibility(View.VISIBLE);
    }
    private void showTrail() {
        TrailStore.Layer layer = atlas.trails.layer(current);
        if (layer == null || map.data == null) {
            Toast.makeText(this,"正在读取本区轨迹",Toast.LENGTH_SHORT).show();
            return;
        }
        if (layer.bounds.isEmpty()) {
            Toast.makeText(this,"本区还没有足迹。开启悬浮定位后，连续定位成功就会记录。",Toast.LENGTH_LONG).show();
            return;
        }
        pointDetails(null);
        map.showTrail(layer.bounds);
        updateLegend();
        locationPanel.setVisibility(View.GONE);
        trailPanel.setVisibility(View.VISIBLE);
    }
    private void trailOption(LinearLayout list, String title, String key, boolean value) {
        Switch toggle = new Switch(this);
        toggle.setText(title);
        toggle.setTextColor(INK);
        toggle.setTextSize(16);
        toggle.setChecked(value);
        toggle.setOnCheckedChangeListener((button,enabled) -> {
            atlas.prefs.edit().putBoolean(key,enabled).apply();
            switch (key) {
                case "recordTrail" -> ProjectionService.setRecording(enabled);
                case "showLine" -> atlas.trails.showLine = enabled;
                case "showCoverage" -> atlas.trails.showCoverage = enabled;
                case "showSpecial" -> atlas.trails.showSpecial = enabled;
            }
            atlas.trails.changed();
        });
        list.addView(toggle,row(this,MATCH_PARENT,48));
    }
    private void footprints() {
        LinearLayout list = group(this,VERTICAL,0);
        list.setPadding(dp(this,22),dp(this,8),dp(this,22),dp(this,8));
        int count = 0;
        for (var mark : atlas.trails.special.marks) if (mark.region == current) count++;
        TextView special = label(this,"本区特殊奇波   ·   "+count,16,GREEN,true);
        special.setBackground(bg(this,MINT,12));
        special.setPadding(dp(this,12),0,dp(this,12),0);
        special.setContentDescription("查看特殊奇波");
        special.setCompoundDrawablesWithIntrinsicBounds(null,null,icon(this,R.drawable.ic_locate_fixed,GREEN),null);
        list.addView(special,row(this,MATCH_PARENT,48));
        trailOption(list,"地图显示特殊奇波","showSpecial",atlas.trails.showSpecial);
        trailOption(list,"发现特殊奇波时震动","vibrateSpecial",atlas.prefs.getBoolean("vibrateSpecial",true));
        TextView completed = label(this,"本区已识别的挑战",16,GREEN,true);
        completed.setBackground(bg(this,MINT,12));
        completed.setPadding(dp(this,12),0,dp(this,12),0);
        completed.setCompoundDrawablesWithIntrinsicBounds(null,null,icon(this,R.drawable.ic_check,GREEN),null);
        list.addView(completed,row(this,MATCH_PARENT,48));
        trailOption(list,"自动记录挑战绿勾","autoChallenges",atlas.prefs.getBoolean("autoChallenges",true));
        trailOption(list,"自动记录轨迹","recordTrail",atlas.prefs.getBoolean("recordTrail",true));
        trailOption(list,"地图显示轨迹","showLine",atlas.trails.showLine);
        trailOption(list,"地图显示足迹范围","showCoverage",atlas.trails.showCoverage);
        TextView customize = label(this, "地图外观", 16, GREEN, true);
        customize.setBackground(bg(this, MINT, 12));
        customize.setPadding(dp(this,12), 0, dp(this,12), 0);
        customize.setCompoundDrawablesWithIntrinsicBounds(null,null,icon(this,R.drawable.ic_settings_2,GREEN),null);
        list.addView(customize,row(this,MATCH_PARENT,48));
        list.addView(label(this,"估算半径",16,INK,true),row(this,MATCH_PARENT,42));
        RadioGroup radii = new RadioGroup(this);
        String[] names = {"35 米   步行参考","80 米   低空保守估计","100 米   平地骑乘参考"};
        for (int i=0; i<TrailStore.RADII.length; i++) {
            RadioButton radio = new RadioButton(this);
            radio.setText(names[i]);
            radio.setTextSize(16);
            radio.setTextColor(INK);
            radio.setId(View.generateViewId());
            int metres = TrailStore.RADII[i];
            radii.addView(radio,new RadioGroup.LayoutParams(MATCH_PARENT,dp(this,44)));
            if (metres == atlas.trails.style.sizes[MapAppearance.COVERAGE]) radii.check(radio.getId());
            radio.setOnClickListener(v -> {
                atlas.trails.style.sizes[MapAppearance.COVERAGE] = metres;
                atlas.prefs.edit().putInt("trailRadius",metres).apply();
                atlas.trails.changed();
                updateLegend();
            });
        }
        list.addView(radii);
        TextView hint = label(this,"在地图外观中可自定义半径。足迹范围按历史轨迹估算，实际扫描还受高度和时机影响。",14,DARK,false);
        hint.setPadding(0,dp(this,8),0,0);
        list.addView(hint);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        AlertDialog sheet = new AlertDialog.Builder(this).setTitle(Atlas.NAMES[current] + " · 足迹").setView(scroll)
                .setPositiveButton("查看本区足迹",(d,b)->showTrail()).setNegativeButton("关闭",null).show();
        click(customize, () -> {
            sheet.dismiss();
            appearance();
        });
        click(special,()->{
            sheet.dismiss();
            discoveries();
        });
        click(completed,()->{
            sheet.dismiss();
            completedChallenges();
        });
    }
    private void completedChallenges() {
        Atlas.Region data = map.data;
        if (data == null || data.index != current) {
            Toast.makeText(this,"当前地图正在载入",Toast.LENGTH_SHORT).show();
            return;
        }
        List<Atlas.Point> recorded = new ArrayList<>();
        for (Atlas.Point p : data.all) {
            if ((p.layer.name.equals("挑战") || p.layer.name.equals("探索挑战")) && p.recordedAt() > 0) recorded.add(p);
        }
        var dialog = new AlertDialog.Builder(this).setTitle(Atlas.NAMES[current]+" · 已识别的挑战")
                .setNegativeButton("关闭",null);
        if (recorded.isEmpty()) {
            dialog.setMessage("定位时连续看清挑战图标右下角的绿色对勾，就会记录在这里。").show();
            return;
        }
        recorded.sort(Comparator.comparingLong(Atlas.Point::recordedAt).reversed());
        var time = new java.text.SimpleDateFormat("MM-dd HH:mm",Locale.CHINA);
        String[] rows = new String[recorded.size()];
        for (int i=0; i<rows.length; i++) {
            Atlas.Point p = recorded.get(i);
            rows[i] = p.name + "   ·   " + p.x + ", " + p.y + "\n" + time.format(new Date(p.recordedAt()));
        }
        dialog.setItems(rows,(dialogView,i)->{
            Atlas.Point point = recorded.get(i);
            exitTrail();
            map.show(point);
            pointDetails(point);
        }).show();
    }
    private String position(KiboTracker.Mark mark) {
        if (mark.bearing()) return "仅方向 · 从 " + mark.fromX + ", " + mark.fromY + " 出发";
        return "估算位置 · " + mark.x + ", " + mark.y;
    }
    private void discoveries() {
        List<KiboTracker.Mark> local = new ArrayList<>();
        for (var mark : atlas.trails.special.marks) if (mark.region == current) local.add(mark);
        local.sort(Comparator.comparingLong((KiboTracker.Mark mark) -> mark.seen).reversed());
        var dialog = new AlertDialog.Builder(this).setTitle(Atlas.NAMES[current]+" · 特殊奇波").setNegativeButton("关闭",null);
        if (local.isEmpty()) {
            dialog.setMessage("开启悬浮定位后，小地图连续出现的特殊奇波会自动标在这里。贴边图标用箭头指示方向。").show();
            return;
        }
        String[] items = new String[local.size()];
        var time = new java.text.SimpleDateFormat("MM-dd HH:mm",Locale.CHINA);
        for (int i=0; i<items.length; i++) {
            var mark = local.get(i);
            String done = atlas.trails.special.completed.contains(mark.id) ? "  ·  已完成" : "";
            items[i] = time.format(new Date(mark.seen)) + done + "\n" + position(mark);
        }
        dialog.setItems(items,(d,i)->{
            var mark = local.get(i);
            exitTrail();
            pointDetails(null);
            if (!atlas.trails.showSpecial) {
                atlas.trails.showSpecial = true;
                atlas.prefs.edit().putBoolean("showSpecial",true).apply();
                atlas.trails.changed();
            }
            map.show(mark);
            if (atlas.trails.special.completed.contains(mark.id)) specialDetails(mark);
        }).show();
    }
    private void specialDetails(KiboTracker.Mark mark) {
        pointDetails(null);
        boolean done = atlas.trails.special.completed.contains(mark.id);
        String seen = new java.text.SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(mark.seen));
        String description = position(mark)+"\n最近发现  "+seen;
        if (mark.bearing()) description += "\n图标贴在小地图边缘，沿金色箭头方向寻找。靠近后会更新位置。";
        new AlertDialog.Builder(this).setTitle("特殊奇波").setMessage(description)
                .setPositiveButton(done ? "撤销完成" : "标为完成",(d,b)->atlas.trails.setCompleted(mark.id,!done))
                .setNegativeButton("关闭",null).show();
    }
    private void showRegion(int index) {
        exitTrail();
        pointDetails(null);
        current = index;
        region.setText(Atlas.NAMES[index]);
        map.browse(index);
    }
    private void pickRegion() {
        new AlertDialog.Builder(this).setTitle("地图区域").setSingleChoiceItems(Atlas.NAMES,current,(dlg,which)->{
            showRegion(which);
            dlg.dismiss();
        }).setNegativeButton("取消",null).show();
    }
    private void pointDetails(Atlas.Point point) {
        if (point == null && trailPanel.getVisibility() == View.VISIBLE) return;
        if (details != null) stage.removeView(details);
        details = null;
        toolbar.setVisibility(point==null ? View.VISIBLE : View.GONE);
        locationPanel.setVisibility(point==null ? View.VISIBLE : View.GONE);
        if (point == null) {
            map.clearSelection();
            return;
        }
        details = group(this,HORIZONTAL,PAPER);
        details.setPadding(dp(this,14),dp(this,8),dp(this,4),dp(this,8));
        LinearLayout title = group(this,VERTICAL,0);
        TextView name = label(this,point.name,16,INK,true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        title.addView(name);
        String kind = point.name.equals(point.layer.name) ? point.layer.category : point.layer.name;
        title.addView(label(this,kind + "  ·  " + point.x + ", " + point.y,14,0xff466660,false));
        details.addView(title,fill(this,WRAP_CONTENT));
        boolean wasDone = point.done();
        TextView done = action(this,R.drawable.ic_check,wasDone ? "撤销完成" : "标为完成",Color.WHITE,GREEN,() -> {
            atlas.setDone(point,!wasDone);
            pointDetails(null);
            ProjectionService.refreshOverlay();
        });
        details.addView(done,row(this,WRAP_CONTENT,46));
        details.addView(button(this,R.drawable.ic_x,"关闭详情",DARK,()->pointDetails(null)),row(this,42,46));
        stage.addView(details,place(this,MATCH_PARENT,WRAP_CONTENT,BOTTOM,14,16));
    }
    private void layers() {
        if (map.data != null) new LayerPanel(this, map.data).show(stage, map);
    }

    private void find() {
        exitTrail();
        Atlas.Region data = map.data;
        if (data == null) return;
        LinearLayout column = group(this,VERTICAL,0);
        column.setPadding(dp(this,18),dp(this,8),dp(this,18),0);
        EditText text = new EditText(this);
        text.setHint("输入名称或分类");
        text.setSingleLine();
        text.setTextSize(16);
        column.addView(text,row(this,MATCH_PARENT,52));
        ListView list = new ListView(this);
        List<Atlas.Point> matches = new ArrayList<>();
        ArrayAdapter<String> rows = new ArrayAdapter<>(this,android.R.layout.simple_list_item_1);
        list.setAdapter(rows);
        column.addView(list,row(this,MATCH_PARENT,320));
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(Atlas.NAMES[data.index]).setView(column)
                .setNegativeButton("关闭",null).create();
        text.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int a,int b,int c) { }
            public void afterTextChanged(Editable s) { }
            public void onTextChanged(CharSequence seq,int a,int b,int c) {
                matches.clear();
                rows.setNotifyOnChange(false);
                rows.clear();
                String q = seq.toString().trim().toLowerCase(Locale.ROOT);
                for (Atlas.Point point : data.all) {
                    if (!point.layer.name.toLowerCase(Locale.ROOT).contains(q)
                            && !point.layer.category.toLowerCase(Locale.ROOT).contains(q)
                            && !point.name.toLowerCase(Locale.ROOT).contains(q)
                            && !point.originalName.toLowerCase(Locale.ROOT).contains(q)) continue;
                    matches.add(point);
                    rows.add((point.done() ? "✓ " : "") + point.name + "  ·  " + point.x + ", " + point.y);
                }
                if (matches.isEmpty()) rows.add("没有匹配的点位");
                rows.notifyDataSetChanged();
            }
        });
        list.setOnItemClickListener((parent,v,i,id) -> {
            if (i >= matches.size()) return;
            Atlas.Point p = matches.get(i);
            dlg.dismiss();
            map.show(p);
            pointDetails(p);
        });
        dlg.show();
        text.setText("");
        text.requestFocus();
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void options() {
        String[] labels = {"省电   ·   每秒最多 1 次", "均衡   ·   每秒最多 2 次", "流畅   ·   每秒最多 4 次"};
        new AlertDialog.Builder(this).setTitle("定位频率").setSingleChoiceItems(labels,atlas.prefs.getInt("mode",1),(d,which)->{
            atlas.prefs.edit().putInt("mode",which).apply();
            d.dismiss();
        }).setNeutralButton("素材来源",(d,b)->sources()).setNegativeButton("关闭",null)
                .setPositiveButton("地图外观", (d,b) -> appearance()).show();
    }
    private void appearance() {
        Dialog dialog = new Dialog(this);
        AppearancePanel editor = new AppearancePanel(this, () -> {
            updateLegend();
            dialog.dismiss();
        });
        showPanel(dialog, stage, editor.content());
    }
    private void sources() {
        new SourcePanel(this).show();
    }
    private void startOrStop() {
        if (ProjectionService.active()) {
            stopService(new Intent(this,ProjectionService.class));
            return;
        }
        if (authorizing) return;
        new AlertDialog.Builder(this).setIcon(R.drawable.ic_map).setTitle("在游戏上方显示地图")
                .setMessage("允许悬浮窗后，选择共享《蓝色星原》。横屏进入游戏，小地图设为「锁定方向」，保持左上角可见。\n\n特殊奇波会自动标在地图上，金色箭头表示方向。点「足迹」回看。画面仅在本机内存中识别。点浮窗方形按钮结束共享。")
                .setPositiveButton("继续",(d,w)->requestOverlay()).setNegativeButton("取消",null).show();
    }
    private void requestOverlay() {
        authorizing = true;
        if (Settings.canDrawOverlays(this)) { requestNotification(); return; }
        try {
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:" + getPackageName())),OVERLAY);
        } catch (ActivityNotFoundException ex) { failed("请到系统设置为星原随行开启悬浮窗"); }
    }
    private void requestNotification() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !atlas.prefs.getBoolean("askedNotify",false)) {
            atlas.prefs.edit().putBoolean("askedNotify",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);
        } else requestShare();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (code == NOTIFICATIONS && authorizing) requestShare();
    }
    private void requestShare() {
        try {
            MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
            startActivityForResult(manager.createScreenCaptureIntent(), CAPTURE);
        } catch (RuntimeException error) { failed("此设备无法打开屏幕共享"); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if (request == MAP_PACK) {
            if (atlas == null && result == RESULT_OK && data != null && data.getData() != null) {
                importPackage(data.getData());
            }
            return;
        }
        if (atlas == null) return;
        if (request == ROUTES) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                new RoutePanel(this, map).show(stage, data.getData());
            }
        } else if (request == OVERLAY) {
            if (Settings.canDrawOverlays(this)) requestNotification();
            else failed("请先允许悬浮窗，再启动定位");
        } else if (request == CAPTURE) {
            authorizing = false;
            if (result != RESULT_OK || data == null) { failed("已取消共享"); return; }
            try {
                startForegroundService(new Intent(this,ProjectionService.class).putExtra("grant",data));
            } catch (RuntimeException e) { failed("系统未允许启动定位服务"); }
        }
    }
    private void failed(String reason) {
        authorizing = false;
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show();
    }
    private void refresh() {
        boolean active = ProjectionService.active();
        status.setText(active ? ProjectionService.state() : "离线浏览");
        start.setText(active ? "停止定位" : "悬浮定位");
        start.setBackground(bg(this,active?CORAL:GREEN,18));
        start.setCompoundDrawablesWithIntrinsicBounds(icon(this,active?R.drawable.ic_square:R.drawable.ic_scan,Color.WHITE),null,null,null);
        map.update(active ? ProjectionService.location() : null);
    }
    @Override protected void onStart() {
        super.onStart();
        if (atlas == null) {
            if (MapPackage.ready(this)) recreate();
            return;
        }
        ProjectionService.observer = observer;
        refresh();
    }
    @Override protected void onStop() {
        if (ProjectionService.observer == observer) ProjectionService.observer = null;
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle bundle) {
        bundle.putBoolean("authorizing",authorizing);
        super.onSaveInstanceState(bundle);
    }
}
