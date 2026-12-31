package app.apbettermap.mobile;

import android.content.Context;
import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;
import static android.widget.LinearLayout.*;
import static app.apbettermap.mobile.Ui.*;

final class MapOverlay {
    interface Actions {
        void pause(boolean paused);
        void calibration(boolean open);
        void apply(MiniMap.Circle chosen, int width, int height);
        void stop();
    }
    private final Context context;
    private final WindowManager wm;
    private final WindowManager.LayoutParams params;
    private final android.content.SharedPreferences prefs;
    private final LinearLayout panel, controls, header;
    private final TextView state;
    private final MapCanvas map;
    private final MinimapFrame frame;
    private final ImageButton pause, fold, stop;
    private final Actions actions;
    private final float density;
    private final Runnable hide = () -> showMenu(false);
    private final Runnable refreshNavigation = this::refreshNavigation;
    private final Runnable refreshTracking = this::refreshTracking;
    private final Atlas atlas;
    private boolean pixelSkin, located;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener skinListener =
            (preferences, key) -> {
                if (PixelSkin.ENABLED.equals(key) || PixelSkin.FRAME.equals(key)) applySkin();
            };
    private LinearLayout navigation;
    private TextView closeSettings;
    private RouteFiles.Line shownLine;
    private boolean shownDone, shownPaused;
    private Calibration editor;
    private View settings;
    private boolean collapsed, suspended, attached, menu = true;
    private int screenWidth, screenHeight, style, preferredWidth;
    private float anchorX, anchorY;
    private String orientation;

    MapOverlay(Context context, Actions actions, int region) {
        this.context = context;
        this.actions = actions;
        atlas = Atlas.get(context);
        prefs = atlas.prefs;
        density = context.getResources().getDisplayMetrics().density;
        wm = context.getSystemService(WindowManager.class);
        params = new WindowManager.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.setTitle("星原随行 · 地图");
        style = prefs.getInt("overlayStyle",MinimapFrame.WIDE);
        preferredWidth = dp(context,prefs.getFloat("overlayWidth",236f));
        panel = new LinearLayout(context) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) removeCallbacks(hide);
                boolean handled = super.dispatchTouchEvent(event);
                if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) scheduleHide();
                return handled;
            }
        };
        panel.setOrientation(VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        header = group(context,HORIZONTAL,0);
        state = label(context,"正在识别",14,DARK,true);
        state.setContentDescription("拖动浮窗，轻点收起或展开");
        state.setCompoundDrawablesWithIntrinsicBounds(icon(context,R.drawable.ic_move,GREEN),null,null,null);
        state.setCompoundDrawablePadding(dp(context,6));
        state.setSingleLine();
        state.setPadding(dp(context,9),0,0,0);
        draggable(state, this::fold);
        header.addView(state,fill(context,40));
        fold = button(context,R.drawable.ic_minimize_2,"收起地图",DARK,this::fold);
        header.addView(fold,row(context,40,40));
        stop = button(context, R.drawable.ic_x, "结束屏幕共享", CORAL, actions::stop);
        header.addView(stop, row(context, 40, 40));
        panel.addView(header,row(context,MATCH_PARENT,40));
        map = new MapCanvas(context,true);
        map.load(region);
        frame = new MinimapFrame(context);
        frame.setAlpha(1f-Math.max(0,Math.min(80,prefs.getInt("overlayTransparency",0)))/100f);
        frame.setStyle(style);
        frame.addView(map, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        draggable(frame, () -> showMenu(!menu));
        panel.addView(frame,row(context,MATCH_PARENT,150));
        controls = group(context,HORIZONTAL,0);
        controls.addView(button(context,R.drawable.ic_minus,"缩小",DARK,()->map.zoomBy(.8f)),fill(context,40));
        controls.addView(button(context,R.drawable.ic_plus,"放大",DARK,()->map.zoomBy(1.25f)),fill(context,40));
        pause = button(context,R.drawable.ic_pause,"暂停定位",DARK,this::togglePause);
        controls.addView(pause,fill(context,40));
        controls.addView(button(context,R.drawable.ic_settings_2,"悬浮窗设置",GREEN,this::openSettings),fill(context,40));
        panel.addView(controls,row(context,MATCH_PARENT,40));
        updateBounds();
        applySkin();
    }

    private void draggable(View target, Runnable click) {
        target.setOnClickListener(v -> click.run());
        target.setOnTouchListener(new Drag());
    }

    private final class Drag implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(context).getScaledTouchSlop();
        private float downX, downY;
        private int originX, originY, originalWidth, originalLeft, side;
        private boolean dragging;

        @Override public boolean onTouch(View view, MotionEvent event) {
            if (settings != null || editor != null) return true;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = event.getRawX();
                downY = event.getRawY();
                originX = params.x;
                originY = params.y;
                originalWidth = frame.getWidth();
                originalLeft = frame.getLeft();
                side = view == frame ? frame.resizeSide(event.getX(),event.getY()) : 0;
                dragging = false;
                panel.removeCallbacks(hide);
            } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                dragging |= dx*dx + dy*dy > slop*slop;
                if (dragging) {
                    int x = originX, y = originY;
                    if (side == 0) {
                        x += Math.round(dx);
                        y += Math.round(dy);
                    } else {
                        float change = Math.abs(dx) >= Math.abs(dy) ? dx*side : dy/aspect();
                        preferredWidth = constrainWidth(originalWidth + Math.round(change));
                        measurePanel();
                        x += originalLeft - (params.width-preferredWidth)/2;
                        if (side < 0) x += originalWidth-preferredWidth;
                    }
                    place(x,y);
                    if (action == MotionEvent.ACTION_UP) saveGeometry();
                } else if (action == MotionEvent.ACTION_UP) view.performClick();
            }
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) scheduleHide();
            return true;
        }
    }

    private void applySkin() {
        int theme = PixelSkin.activeFrame(prefs);
        pixelSkin = theme != PixelSkin.DEFAULT;
        frame.setTheme(theme);
        PixelSkin.toolbar(header, pixelSkin);
        PixelSkin.toolbar(controls, pixelSkin);
        if (pixelSkin) stop.setColorFilter(PixelSkin.ROSE);
        else {
            header.setBackground(null);
            controls.setBackground(null);
        }
        state.setCompoundDrawablesWithIntrinsicBounds(icon(context, R.drawable.ic_move,
                pixelSkin ? PixelSkin.MOSS : GREEN), null, null, null);
        updateStatusColor();
        layoutPanel();
    }

    private void updateStatusColor() {
        if (pixelSkin) state.setTextColor(located ? PixelSkin.MOSS : PixelSkin.CREAM);
        else state.setTextColor(located ? GREEN : DARK);
    }

    void show() {
        wm.addView(panel,params);
        prefs.registerOnSharedPreferenceChangeListener(skinListener);
        atlas.trails.watch(refreshNavigation);
        atlas.tracking.watch(refreshTracking);
        refreshTracking();
        attached = true;
        scheduleHide();
    }
    void close() {
        prefs.unregisterOnSharedPreferenceChangeListener(skinListener);
        atlas.trails.unwatch(refreshNavigation);
        atlas.tracking.unwatch(refreshTracking);
        panel.removeCallbacks(hide);
        if (attached) wm.removeViewImmediate(panel);
        attached = false;
        if (editor != null) editor.preview.release();
    }
    private void updateBounds() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = wm.getMaximumWindowMetrics();
            Rect bounds = metrics.getBounds();
            Insets insets = metrics.getWindowInsets().getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            screenWidth = bounds.width()-insets.left-insets.right;
            screenHeight = bounds.height()-insets.top-insets.bottom;
        } else {
            Point bounds = new Point();
            wm.getDefaultDisplay().getSize(bounds);
            screenWidth = bounds.x;
            screenHeight = bounds.y;
        }
        orientation = screenWidth > screenHeight ? "_wide" : "_tall";
        anchorX = prefs.getFloat("overlayX"+orientation,.95f);
        anchorY = prefs.getFloat("overlayY"+orientation,.12f);
    }
    private float aspect() { return style == MinimapFrame.WIDE ? 150f/236f : 1f; }
    private int constrainWidth(int value) {
        int available = Math.max(1,screenHeight - (menu ? 2*dp(context,40) : 0));
        int max = Math.min(screenWidth,Math.round(available/aspect()));
        return Math.min(max,Math.max(dp(context,124),value));
    }
    private void measurePanel() {
        boolean editing = editor != null || settings != null;
        boolean bars = !editing && (menu || collapsed);
        frame.setHandlesVisible(bars && !collapsed);
        header.setVisibility(bars ? View.VISIBLE : View.GONE);
        controls.setVisibility(bars && !collapsed ? View.VISIBLE : View.GONE);
        int mapWidth = constrainWidth(preferredWidth);
        int width = bars ? Math.max(dp(context,210),mapWidth) : mapWidth;
        boolean preview = !collapsed && editor == null;
        if (collapsed) width = dp(context,210);
        if (editor != null) width = dp(context,300);
        if (settings != null) {
            boolean appearance = !(settings instanceof ScrollView);
            width = dp(context, appearance ? 344 : 284);
            int editorHeight = dp(context, appearance ? 610 : 414);
            if (settings instanceof SkinPanel) editorHeight = dp(context, SkinPanel.HEIGHT);
            int room = screenHeight - editorHeight;
            preview = !appearance && room >= dp(context,80);
            mapWidth = Math.min(width,Math.min(mapWidth,Math.round(room/aspect())));
            settings.getLayoutParams().height = Math.min(editorHeight,screenHeight);
        }
        params.width = Math.min(width,screenWidth);
        frame.setVisibility(preview ? View.VISIBLE : View.GONE);
        if (preview) {
            android.view.ViewGroup.LayoutParams lp = frame.getLayoutParams();
            lp.width = Math.min(mapWidth,params.width);
            lp.height = Math.round(lp.width*aspect());
            frame.setLayoutParams(lp);
        }
        panel.measure(View.MeasureSpec.makeMeasureSpec(params.width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(screenHeight,View.MeasureSpec.AT_MOST));
        params.height = panel.getMeasuredHeight();
    }
    private void layoutPanel() {
        boolean chrome = menu || collapsed || editor != null || settings != null;
        boolean paper = chrome && (!pixelSkin || editor != null || settings != null);
        panel.setBackground(paper ? bg(context,PAPER,16) : null);
        panel.setClipToOutline(paper);
        measurePanel();
        place(Math.round(anchorX*(screenWidth-params.width)),Math.round(anchorY*(screenHeight-params.height)));
        scheduleHide();
    }
    private void place(int x, int y) {
        params.x = Math.max(0,Math.min(x,screenWidth-params.width));
        params.y = Math.max(0,Math.min(y,screenHeight-params.height));
        if (!attached) return;
        try { wm.updateViewLayout(panel,params); }
        catch (IllegalArgumentException | SecurityException e) { actions.stop(); }
    }
    private void saveGeometry() {
        if (screenWidth > params.width) anchorX = params.x/(float)(screenWidth-params.width);
        if (screenHeight > params.height) anchorY = params.y/(float)(screenHeight-params.height);
        prefs.edit().putFloat("overlayX"+orientation,anchorX).putFloat("overlayY"+orientation,anchorY)
                .putFloat("overlayWidth",preferredWidth/density).apply();
    }
    private void scheduleHide() {
        panel.removeCallbacks(hide);
        if (attached && menu && !suspended && !collapsed && editor == null && settings == null
                && prefs.getBoolean("overlayAutoHide",true)) panel.postDelayed(hide,4000);
    }
    private void showMenu(boolean visible) {
        if (collapsed || editor != null || settings != null) return;
        menu = visible;
        layoutPanel();
    }
    void rotated() {
        updateBounds();
        if (editor != null) closeCalibration();
        else layoutPanel();
    }
    void update(String label, TerrainMatcher.Fix position) {
        state.setText(label);
        located = position != null;
        updateStatusColor();
        if (editor == null) map.update(position);
    }
    private void refreshTracking() {
        state.setText(atlas.tracking.status);
        located = atlas.tracking.fix != null;
        updateStatusColor();
    }
    private void fold() {
        collapsed = !collapsed;
        fold.setImageDrawable(icon(context,collapsed?R.drawable.ic_maximize_2:R.drawable.ic_minimize_2,DARK));
        fold.setContentDescription(collapsed ? "展开地图" : "收起地图");
        menu = true;
        layoutPanel();
    }
    private void togglePause() {
        suspended = !suspended;
        actions.pause(suspended);
        pause.setImageDrawable(icon(context,suspended ? R.drawable.ic_play : R.drawable.ic_pause,DARK));
        pause.setContentDescription(suspended ? "恢复定位" : "暂停定位");
        scheduleHide();
    }
    private void openSettings() {
        ScrollView page = new ScrollView(context);
        settings = page;
        LinearLayout list = group(context,VERTICAL,0);
        list.setPadding(dp(context,12),0,dp(context,12),0);
        page.addView(list);
        LinearLayout title = group(context,HORIZONTAL,0);
        title.addView(label(context,"悬浮窗设置",16,INK,true),fill(context,42));
        TextView close = label(context,"完成",16,GREEN,true);
        closeSettings = close;
        close.setGravity(Gravity.CENTER);
        click(close,() -> {
            removeSettings();
            showMenu(true);
        });
        title.addView(close,row(context,56,42));
        list.addView(title,row(context,MATCH_PARENT,42));
        String[] names = {"横向","方形细框","圆形细框"};
        LinearLayout choices = group(context,HORIZONTAL,0);
        for (int i = 0; i < names.length; i++) {
            int value = i;
            TextView option = label(context,names[i],14,DARK,true);
            option.setGravity(Gravity.CENTER);
            click(option,() -> {
                style = value;
                prefs.edit().putInt("overlayStyle",style).apply();
                frame.setStyle(style);
                selectStyle(choices);
                layoutPanel();
            });
            choices.addView(option,fill(context,38));
        }
        selectStyle(choices);
        list.addView(choices,row(context,MATCH_PARENT,40));
        LinearLayout opacity = group(context,HORIZONTAL,0);
        int percent = prefs.getInt("overlayTransparency",0);
        TextView amount = label(context,context.getString(R.string.transparency,percent),14,DARK,true);
        opacity.addView(amount,row(context,96,44));
        SeekBar slider = new SeekBar(context);
        slider.setContentDescription("地图透明度");
        slider.setMax(80);
        slider.setProgress(percent);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar view) { }
            @Override public void onStopTrackingTouch(SeekBar view) { }
            @Override public void onProgressChanged(SeekBar view, int progress, boolean user) {
                frame.setAlpha(1f-progress/100f);
                amount.setText(context.getString(R.string.transparency,progress));
                prefs.edit().putInt("overlayTransparency",progress).apply();
            }
        });
        opacity.addView(slider,fill(context,44));
        list.addView(opacity,row(context,MATCH_PARENT,44));
        list.addView(new SamplingControl(context),row(context,MATCH_PARENT,WRAP_CONTENT));
        LinearLayout editors = group(context, HORIZONTAL, 0);
        TextView appearance = Ui.option(context, "地图外观", false, () -> openEditor(false));
        appearance.setBackground(bg(context, MINT, 10));
        editors.addView(appearance, fill(context, 44));
        if (prefs.getBoolean(PixelSkin.UNLOCKED, false)) {
            editors.addView(Ui.option(context, "UI 设置", false, () -> openEditor(true)), fill(context, 44));
        }
        list.addView(editors, row(context, MATCH_PARENT, 44));
        TextView calibrate = Ui.option(context, "校准小地图", false, this::openCalibration);
        calibrate.setTextColor(text(context,GREEN));
        list.addView(calibrate, row(context, MATCH_PARENT, 44));
        navigation = group(context, HORIZONTAL, 0);
        navigation.setVisibility(View.GONE);
        list.addView(navigation, row(context, MATCH_PARENT, 44));
        refreshNavigation();
        option(list,"4 秒后隐藏菜单","overlayAutoHide");
        controls(list);
        panel.addView(settings,row(context,MATCH_PARENT,414));
        layoutPanel();
    }
    private void removeSettings() {
        panel.removeView(settings);
        settings = null;
        navigation = null;
        closeSettings = null;
        shownLine = null;
    }
    private void openEditor(boolean skin) {
        removeSettings();
        Runnable back = () -> {
            panel.removeView(settings);
            openSettings();
        };
        settings = skin ? new SkinPanel(context, map, back) : new AppearancePanel(context, back).content();
        panel.addView(settings, row(context, MATCH_PARENT, WRAP_CONTENT));
        layoutPanel();
    }
    private void refreshNavigation() {
        if (navigation == null) return;
        RouteGuide guide = atlas.guide;
        if (shownLine == guide.line() && shownDone == guide.done() && shownPaused == guide.paused()) return;
        shownLine = guide.line();
        shownDone = guide.done();
        shownPaused = guide.paused();
        navigation.removeAllViews();
        navigation.setVisibility(shownLine == null ? View.GONE : View.VISIBLE);
        if (shownLine == null) return;
        if (shownDone && guide.hasFollowing()) {
            navigationAction("下一段", guide::following);
        } else if (!shownDone) {
            navigationAction(shownPaused ? "继续引导" : "暂停引导", guide::pause);
            navigationAction("下一点", () -> guide.move(guide.index() + 1));
        }
        navigationAction("结束引导", guide::stop);
    }
    private void navigationAction(String label, Runnable action) {
        navigation.addView(Ui.option(context, label, false, () -> {
            closeSettings.performClick();
            action.run();
        }), fill(context, 44));
    }
    private void selectStyle(LinearLayout choices) {
        for (int i = 0; i < choices.getChildCount(); i++) {
            TextView option = (TextView)choices.getChildAt(i);
            option.setSelected(i == style);
            option.setBackground(bg(context,i == style ? GREEN : PAPER,10));
            option.setTextColor(i == style ? Color.WHITE : text(context,DARK));
        }
    }
    private void option(LinearLayout list, String title, String key) {
        Switch toggle = new Switch(context);
        toggle.setText(title);
        toggle.setTextColor(text(context,INK));
        toggle.setTextSize(15);
        toggle.setChecked(prefs.getBoolean(key,true));
        toggle.setOnCheckedChangeListener((button,checked) -> prefs.edit().putBoolean(key,checked).apply());
        list.addView(toggle,row(context,MATCH_PARENT,40));
    }
    private void openCalibration() {
        removeSettings();
        editor = new Calibration();
        panel.addView(editor.layout,row(context,MATCH_PARENT,WRAP_CONTENT));
        Ui.controls(editor.layout);
        layoutPanel();
        place(screenWidth-params.width,0);
        actions.calibration(true);
    }
    private void closeCalibration() {
        actions.calibration(false);
        editor.preview.release();
        panel.removeView(editor.layout);
        editor = null;
        openSettings();
    }
    void preview(Bitmap image, MiniMap.Circle initial) {
        if (editor != null) editor.preview.show(image, initial);
        else image.recycle();
    }
    private final class Calibration {
        final LinearLayout layout = group(context,VERTICAL,0);
        final EditorView preview = new EditorView(context);
        Calibration() {
            LinearLayout top = group(context,HORIZONTAL,0);
            TextView title = label(context,"拖动圆心，滑动调半径",14,DARK,true);
            title.setPadding(dp(context,12),0,0,0);
            top.addView(title,fill(context,36));
            top.addView(button(context,R.drawable.ic_x,"关闭校准",DARK,MapOverlay.this::closeCalibration),row(context,40,36));
            layout.addView(top,row(context,MATCH_PARENT,36));
            int available = Math.max(dp(context,68),screenHeight - dp(context,174));
            layout.addView(preview, new LinearLayout.LayoutParams(MATCH_PARENT,Math.min(dp(context,180),available)));
            SeekBar slider = new SeekBar(context);
            slider.setMax(100);
            slider.setProgress(50);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onStartTrackingTouch(SeekBar s) { }
                public void onStopTrackingTouch(SeekBar s) { }
                public void onProgressChanged(SeekBar s, int progress, boolean user) { preview.resize(progress); }
            });
            layout.addView(slider,row(context,MATCH_PARENT,36));
            LinearLayout buttons = group(context,HORIZONTAL,0);
            TextView auto = label(context,"恢复自动",15,DARK,true);
            auto.setGravity(Gravity.CENTER);
            click(auto,()->{
                actions.apply(null,0,0);
                closeCalibration();
            });
            buttons.addView(auto,fill(context,44));
            TextView save = label(context,"保存校准",15,GREEN,true);
            save.setGravity(Gravity.CENTER);
            click(save,()->{
                if (preview.bitmap == null || preview.circle == null) return;
                actions.apply(preview.circle,preview.bitmap.getWidth(),preview.bitmap.getHeight());
                closeCalibration();
            });
            buttons.addView(save,fill(context,44));
            layout.addView(buttons,row(context,MATCH_PARENT,44));
        }
    }
    private static final class EditorView extends View {
        private Bitmap bitmap;
        private MiniMap.Circle circle;
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private float zoom, left, top, originalRadius;
        private float downX, downY;
        private final int slop;
        private boolean dragging;
        EditorView(Context c) {
            super(c);
            setBackgroundColor(DARK);
            setContentDescription("轻点或拖动调整小地图圆心");
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }
        void show(Bitmap image, MiniMap.Circle initial) {
            if (bitmap != null) { image.recycle(); return; }
            bitmap = image;
            // The ring uses raw capture pixels regardless of the window's display density.
            bitmap.setDensity(Bitmap.DENSITY_NONE);
            originalRadius = initial.radius;
            circle = initial;
            invalidate();
        }
        void release() { bitmap = null; circle = null; }
        @Override protected void onDraw(Canvas canvas) {
            if (bitmap == null) {
                brush.setColor(Color.WHITE);
                brush.setTextSize(dp(getContext(),15));
                canvas.drawText("等待横屏游戏画面",dp(getContext(),16),getHeight()/2f,brush);
                return;
            }
            zoom = Math.min(getWidth()/(float)bitmap.getWidth(),getHeight()/(float)bitmap.getHeight());
            left = (getWidth()-zoom*bitmap.getWidth())/2;
            top = (getHeight()-zoom*bitmap.getHeight())/2;
            canvas.translate(left,top);
            canvas.scale(zoom,zoom);
            canvas.drawBitmap(bitmap,0,0,brush);
            brush.setStyle(Paint.Style.STROKE);
            brush.setColor(0xff66ffcb);
            brush.setStrokeWidth(1.5f);
            canvas.drawCircle(circle.x,circle.y,circle.radius,brush);
            canvas.drawCircle(circle.x,circle.y,3,brush);
        }
        private void adjust(float x, float y, float radius) {
            float r = Math.max(16,Math.min(radius,Math.min(bitmap.getWidth(),bitmap.getHeight())*.46f));
            circle = new MiniMap.Circle(Math.max(r+1,Math.min(bitmap.getWidth()-r-2,x)),
                    Math.max(r+1,Math.min(bitmap.getHeight()-r-2,y)),r);
            invalidate();
        }
        void resize(int progress) {
            if (circle != null) adjust(circle.x,circle.y,originalRadius*(.5f+progress/100f));
        }
        @Override public boolean performClick() {
            super.performClick();
            return true;
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (bitmap == null || zoom <= 0) return false;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                dragging = false;
                downX = e.getX();
                downY = e.getY();
            } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                float dx = e.getX()-downX, dy = e.getY()-downY;
                dragging |= dx*dx + dy*dy > slop*slop;
                adjust((e.getX()-left)/zoom,(e.getY()-top)/zoom,circle.radius);
                if (action == MotionEvent.ACTION_UP && !dragging) performClick();
            }
            return true;
        }
    }
}
