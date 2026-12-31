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
    private TextView region, search, start, status, trailLegend, trail;
    private FrameLayout stage;
    private LinearLayout top, toolbar, locationPanel, details, trailPanel;
    private Runnable detailReturn, unregisterMapBack;
    private TerrariaEasterEgg easterEgg;
    private boolean pixelSkin, showingStop;
    private final SharedPreferences.OnSharedPreferenceChangeListener skinListener = (prefs, key) -> {
        if (PixelSkin.ENABLED.equals(key)) applySkin();
    };
    private int current;
    private MapAppearance legendStyle;
    private boolean authorizing;
    private final Runnable observer = this::refresh;
    private final Runnable trailObserver = () -> {
        if (trailPanel.getVisibility() != View.VISIBLE) return;
        TrailStore.Layer layer = atlas.trails.layer(current);
        MapAppearance style = atlas.trails.style;
        if ((layer != null && layer.bounds.isEmpty()) || (!style.showLine && !style.showCoverage)) exitTrail();
        else updateLegend();
    };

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
        watchSequence();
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

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void watchSequence() {
        if (atlas.prefs.getBoolean(PixelSkin.UNLOCKED, false)) return;
        easterEgg = new TerrariaEasterEgg(stage, atlas.prefs);
        map.setOnTouchListener((view, event) -> {
            easterEgg.touch(event);
            return false;
        });
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (easterEgg != null && easterEgg.key(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused && easterEgg != null) easterEgg.reset();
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
                ()->openLink(UpdatePanel.REPOSITORY + "/tree/main/android#准备个人地图包"));
        LinearLayout.LayoutParams p = row(this,WRAP_CONTENT,48);
        p.topMargin = dp(this,14);
        column.addView(help,p);
        column.addView(option(this, "软件更新", false, () -> new UpdatePanel(this).show()), row(this, 150, 48));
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
        top = group(this,HORIZONTAL,PAPER);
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
        trail = action(this,R.drawable.ic_route,"足迹",GREEN,MINT,this::footprints);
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

    private void applySkin() {
        if (easterEgg != null && atlas.prefs.getBoolean(PixelSkin.UNLOCKED, false)) {
            easterEgg.reset();
            easterEgg = null;
            map.setOnTouchListener(null);
        }
        pixelSkin = PixelSkin.activeFrame(atlas.prefs) != PixelSkin.DEFAULT;
        PixelSkin.toolbar(top, pixelSkin);
        PixelSkin.toolbar(toolbar, pixelSkin);
        PixelSkin.toolbar(locationPanel, pixelSkin);
        PixelSkin.toolbar(trailPanel, pixelSkin);
        region.setTextColor(pixelSkin ? PixelSkin.CREAM : INK);
        search.setTextColor(pixelSkin ? PixelSkin.SKY : 0xff3d5d55);
        trailLegend.setTextColor(pixelSkin ? PixelSkin.CREAM : DARK);
        status.setTextColor(pixelSkin ? PixelSkin.MOSS : DARK);
        int accent = pixelSkin ? PixelSkin.MOSS : GREEN;
        region.setCompoundDrawablesWithIntrinsicBounds(null, null, icon(this, R.drawable.ic_chevron_down, accent), null);
        search.setCompoundDrawablesWithIntrinsicBounds(icon(this, R.drawable.ic_search, accent), null, null, null);
        trail.setBackground(pixelSkin ? PixelSkin.panel(this, PixelSkin.INDIGO) : bg(this, MINT, 18));
        trail.setTextColor(pixelSkin ? PixelSkin.CREAM : GREEN);
        trail.setCompoundDrawablesWithIntrinsicBounds(icon(this, R.drawable.ic_route, accent), null, null, null);
        updateStart(ProjectionService.active());
    }
    private void updateLegend() {
        MapAppearance style = atlas.trails.style;
        if (style == legendStyle) return;
        legendStyle = style;
        if (!style.showCoverage) {
            trailLegend.setText("行走轨迹");
            return;
        }
        int title = style.showLine ? R.string.trail_legend : R.string.coverage_legend;
        trailLegend.setText(getString(title, style.sizes[MapAppearance.COVERAGE]));
    }
    private void exitTrail() {
        if (trailPanel.getVisibility() != View.VISIBLE) return;
        map.endTrail();
        trailPanel.setVisibility(View.GONE);
        locationPanel.setVisibility(View.VISIBLE);
        updateMapBack();
    }
    private void showTrail() {
        if (!atlas.trails.style.showLine && !atlas.trails.style.showCoverage) {
            Toast.makeText(this,"轨迹和足迹范围均已隐藏",Toast.LENGTH_SHORT).show();
            appearance();
            return;
        }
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
        updateMapBack();
    }
    private void trailOption(LinearLayout list, String title, String key, boolean value) {
        Switch toggle = new Switch(this);
        toggle.setText(title);
        toggle.setTextColor(INK);
        toggle.setTextSize(16);
        toggle.setChecked(value);
        toggle.setOnCheckedChangeListener((button,enabled) -> {
            if (TrailStore.DAILY_CLEAR.equals(key)) {
                atlas.trails.setDailyClear(enabled);
                if (enabled) Toast.makeText(this,"每天本地时间 00:00 清除全部地图的足迹",Toast.LENGTH_LONG).show();
                return;
            }
            atlas.prefs.edit().putBoolean(key,enabled).apply();
            switch (key) {
                case "recordTrail" -> ProjectionService.setRecording(enabled);
                case "showSpecial" -> atlas.trails.showSpecial = enabled;
            }
            atlas.trails.changed();
        });
        list.addView(toggle,row(this,MATCH_PARENT,48));
    }
    private AlertDialog footprints() {
        atlas.trails.checkDailyClear();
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
        TextView completed = label(this,"本区挑战与解谜记录",16,GREEN,true);
        completed.setBackground(bg(this,MINT,12));
        completed.setPadding(dp(this,12),0,dp(this,12),0);
        completed.setCompoundDrawablesWithIntrinsicBounds(null,null,icon(this,R.drawable.ic_check,GREEN),null);
        list.addView(completed,row(this,MATCH_PARENT,48));
        trailOption(list,"自动记录挑战与解谜","autoChallenges",atlas.prefs.getBoolean("autoChallenges",true));
        trailOption(list,"自动记录轨迹","recordTrail",atlas.prefs.getBoolean("recordTrail",true));
        trailOption(list,"每天自动清除足迹",TrailStore.DAILY_CLEAR,atlas.prefs.getBoolean(TrailStore.DAILY_CLEAR,false));
        TextView clear = label(this,"清除全部足迹",16,CORAL,true);
        clear.setGravity(CENTER);
        clear.setBackground(bg(this,0xffffe2dc,12));
        list.addView(clear,row(this,MATCH_PARENT,48));
        click(clear,this::confirmClearTrails);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        AlertDialog sheet = new AlertDialog.Builder(this).setTitle(Atlas.NAMES[current] + " · 足迹").setView(scroll)
                .setPositiveButton("查看本区足迹",(d,b)->showTrail()).setNegativeButton("关闭",null).show();
        click(special, () -> discoveries(sheet, 0));
        click(completed, () -> completedChallenges(sheet, 0));
        return sheet;
    }
    private void confirmClearTrails() {
        new AlertDialog.Builder(this).setTitle("清除全部足迹？")
                .setMessage("将永久清除三张地图的轨迹线和足迹范围。保留特殊奇波标记、挑战与解谜记录和路线进度。")
                .setNegativeButton("取消",null)
                .setPositiveButton("清除",(d,b) -> atlas.trails.clearTrails()).show()
                .getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(CORAL);
    }
    private void completedChallenges(AlertDialog sheet, int selected) {
        Atlas.Region data = map.data;
        if (data == null || data.index != current) {
            Toast.makeText(this,"当前地图正在载入",Toast.LENGTH_SHORT).show();
            return;
        }
        List<Atlas.Point> recorded = new ArrayList<>();
        for (Atlas.Point p : data.all) {
            if (Atlas.isChallenge(p.layer.name) && p.recordedAt() > 0) recorded.add(p);
        }
        var dialog = new AlertDialog.Builder(this).setTitle(Atlas.NAMES[current]+" · 挑战与解谜")
                .setNegativeButton("关闭",null);
        if (recorded.isEmpty()) {
            dialog.setMessage(atlas.prefs.getBoolean("autoChallenges",true)
                    ? "本区尚未识别到挑战或解谜图标右下角的绿勾。" : "自动记录挑战与解谜已关闭。").show();
            return;
        }
        recorded.sort(Comparator.comparingLong(Atlas.Point::recordedAt).reversed());
        var time = new java.text.SimpleDateFormat("MM-dd HH:mm",Locale.CHINA);
        String[] rows = new String[recorded.size()];
        for (int i=0; i<rows.length; i++) {
            Atlas.Point p = recorded.get(i);
            String name = p.layer.name.equals(p.name) ? p.name : p.layer.name + " · " + p.name;
            rows[i] = name + "\n" + p.x + ", " + p.y + "   ·   " + time.format(new Date(p.recordedAt()));
        }
        AlertDialog history = dialog.setItems(rows,(dialogView,i)->{
            sheet.dismiss();
            Atlas.Point point = recorded.get(i);
            exitTrail();
            map.show(point);
            pointDetails(point);
            detailReturn = () -> completedChallenges(footprints(), i);
        }).show();
        history.getListView().setSelection(Math.min(selected,rows.length-1));
    }
    private String position(KiboTracker.Mark mark) {
        if (mark.bearing()) return "仅方向 · 从 " + mark.fromX + ", " + mark.fromY + " 出发";
        return "估算位置 · " + mark.x + ", " + mark.y;
    }
    private void discoveries(AlertDialog sheet, int selected) {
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
        AlertDialog history = dialog.setItems(items,(d,i)->{
            sheet.dismiss();
            var mark = local.get(i);
            exitTrail();
            pointDetails(null);
            if (!atlas.trails.showSpecial) {
                atlas.trails.showSpecial = true;
                atlas.prefs.edit().putBoolean("showSpecial",true).apply();
                atlas.trails.changed();
            }
            map.show(mark);
            specialDetails(mark).setOnDismissListener(ignored -> {
                if (!isDestroyed() && !isFinishing()) discoveries(footprints(), i);
            });
        }).show();
        history.getListView().setSelection(Math.min(selected,items.length-1));
    }
    private AlertDialog specialDetails(KiboTracker.Mark mark) {
        pointDetails(null);
        boolean done = atlas.trails.special.completed.contains(mark.id);
        String seen = new java.text.SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(mark.seen));
        String description = position(mark)+"\n最近发现  "+seen;
        if (mark.bearing()) description += "\n图标贴在小地图边缘，沿金色箭头方向寻找。靠近后会更新位置。";
        return new AlertDialog.Builder(this).setTitle("特殊奇波").setMessage(description)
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
    private void updateMapBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        boolean active = details != null || trailPanel.getVisibility() == View.VISIBLE;
        if (active && unregisterMapBack == null) {
            android.window.OnBackInvokedCallback callback = this::backFromMap;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            unregisterMapBack = () -> getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(callback);
        } else if (!active && unregisterMapBack != null) {
            unregisterMapBack.run();
            unregisterMapBack = null;
        }
    }
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() {
        if (details != null || (trailPanel != null && trailPanel.getVisibility() == View.VISIBLE)) backFromMap();
        else super.onBackPressed();
    }
    private void backFromMap() {
        if (details == null) {
            exitTrail();
            return;
        }
        Runnable parent = detailReturn;
        pointDetails(null);
        if (parent != null) parent.run();
    }
    private void pointDetails(Atlas.Point point) {
        if (point == null && trailPanel.getVisibility() == View.VISIBLE) return;
        detailReturn = null;
        if (details != null) stage.removeView(details);
        details = null;
        toolbar.setVisibility(point==null ? View.VISIBLE : View.GONE);
        locationPanel.setVisibility(point==null ? View.VISIBLE : View.GONE);
        if (point == null) {
            map.clearSelection();
            updateMapBack();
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
            backFromMap();
        });
        details.addView(done,row(this,WRAP_CONTENT,46));
        details.addView(button(this,R.drawable.ic_x,"关闭详情",DARK,this::backFromMap),row(this,42,46));
        stage.addView(details,place(this,MATCH_PARENT,WRAP_CONTENT,BOTTOM,14,16));
        updateMapBack();
    }
    private void layers() {
        if (map.data != null) new LayerPanel(this, map.data).show(stage);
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
            detailReturn = () -> {
                if (map.data != data) return;
                dlg.show();
                text.setText(text.getText().toString());
                list.setSelection(i);
                list.requestFocus();
            };
        });
        dlg.show();
        text.setText("");
        text.requestFocus();
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void options() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout menu = group(this, VERTICAL, 0);
        int margin = dp(this, 18);
        menu.setPadding(margin, 0, margin, dp(this, 6));
        scroll.addView(menu);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("设置").setView(scroll)
                .setNegativeButton("关闭", null).create();
        menu.addView(label(this, "定位频率", 16, DARK, true), row(this, MATCH_PARENT, 38));
        String[] labels = {"省电   ·   每秒最多 1 次", "均衡   ·   每秒最多 2 次", "流畅   ·   每秒最多 4 次"};
        ListView frequency = new ListView(this);
        frequency.setDivider(null);
        frequency.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        frequency.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_single_choice, labels));
        frequency.setItemChecked(atlas.prefs.getInt("mode", 1), true);
        frequency.setOnItemClickListener((group, view, mode, id) -> {
            atlas.prefs.edit().putInt("mode", mode).apply();
            dialog.dismiss();
        });
        menu.addView(frequency, row(this, MATCH_PARENT, 156));
        View divider = new View(this);
        divider.setBackgroundColor(0xffdce6df);
        menu.addView(divider, row(this, MATCH_PARENT, 1));
        setting(menu, R.drawable.ic_route, "地图外观", this::appearance);
        if (atlas.prefs.getBoolean(PixelSkin.UNLOCKED, false)) {
            setting(menu, R.drawable.ic_settings_2, "UI 设置", () -> {
                Dialog editor = new Dialog(this);
                showPanel(editor, stage, new SkinPanel(this, map, editor::dismiss), SkinPanel.HEIGHT);
            });
        }
        setting(menu, R.drawable.ic_download, "软件更新", () -> new UpdatePanel(this).show());
        setting(menu, R.drawable.ic_info, "关于", () -> new SourcePanel(this).about());
        dialog.show();
    }
    private void setting(LinearLayout menu, int drawable, String title, Runnable open) {
        TextView row = label(this, title, 16, GREEN, true);
        row.setPadding(dp(this, 6), 0, dp(this, 6), 0);
        row.setCompoundDrawablesWithIntrinsicBounds(icon(this, drawable, GREEN), null, null, null);
        row.setCompoundDrawablePadding(dp(this, 12));
        click(row, open);
        menu.addView(row, row(this, MATCH_PARENT, 48));
    }
    private void appearance() {
        Dialog dialog = new Dialog(this);
        AppearancePanel editor = new AppearancePanel(this, () -> {
            updateLegend();
            dialog.dismiss();
        });
        showPanel(dialog, stage, editor.content());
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
    private void updateStart(boolean active) {
        showingStop = active;
        start.setText(active ? "停止定位" : "悬浮定位");
        start.setBackground(pixelSkin ? PixelSkin.panel(this, active ? PixelSkin.BERRY : PixelSkin.JADE)
                : bg(this, active ? CORAL : GREEN, 18));
        start.setCompoundDrawablesWithIntrinsicBounds(icon(this,active?R.drawable.ic_square:R.drawable.ic_scan,Color.WHITE),null,null,null);
    }
    private void refresh() {
        boolean active = ProjectionService.active();
        status.setText(active ? ProjectionService.state() : "离线浏览");
        if (showingStop != active) updateStart(active);
        map.update(active ? ProjectionService.location() : null);
    }
    @Override protected void onStart() {
        super.onStart();
        if (atlas == null) {
            if (MapPackage.ready(this)) recreate();
            return;
        }
        ProjectionService.observer = observer;
        atlas.trails.checkDailyClear();
        atlas.trails.watch(trailObserver);
        trailObserver.run();
        atlas.prefs.registerOnSharedPreferenceChangeListener(skinListener);
        applySkin();
        refresh();
    }
    @Override protected void onStop() {
        if (atlas != null) {
            atlas.prefs.unregisterOnSharedPreferenceChangeListener(skinListener);
            atlas.trails.unwatch(trailObserver);
        }
        if (easterEgg != null) easterEgg.reset();
        if (ProjectionService.observer == observer) ProjectionService.observer = null;
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle bundle) {
        bundle.putBoolean("authorizing",authorizing);
        super.onSaveInstanceState(bundle);
    }
}
