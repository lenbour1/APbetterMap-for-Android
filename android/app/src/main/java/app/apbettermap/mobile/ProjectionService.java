package app.apbettermap.mobile;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.provider.Settings;
import android.view.Display;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.IOException;
import java.lang.ref.WeakReference;

public final class ProjectionService extends Service implements MapOverlay.Actions {
    private static final String STOP = "app.apbettermap.mobile.END";
    private static final int NOTICE = 101;
    private static final String CHANNEL = "map_tracking";
    private static WeakReference<ProjectionService> running = new WeakReference<>(null);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("AP Map", android.os.Process.THREAD_PRIORITY_BACKGROUND);
    private Handler worker;
    private MapOverlay overlay;
    private Context windowContext;
    private String label = "准备共享";
    private TerrainMatcher.Fix current;
    private Atlas atlas;
    private PowerManager power;
    private volatile boolean ending;
    private volatile int captureEpoch;
    private final SharedPreferences.OnSharedPreferenceChangeListener sampling = (prefs,key) -> {
        if (!Sampling.KEY.equals(key) && !"mode".equals(key)) return;
        worker.post(this::resample);
    };
    // Projection and image resources are owned exclusively by the worker thread.
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Tracker tracker;
    private KiboDetector detector;
    private final ChallengeDetector challenges = new ChallengeDetector();
    private boolean hadBadge;
    private final TrailRecorder recorder = new TrailRecorder();
    private long recorderGeneration;
    private boolean recording;
    private MiniMap.Frame frame;
    private MiniMap.Circle manual;
    private boolean paused, hidden, editing, sentPreview, attached;
    private int base, width, height;
    private final Runnable tick = this::process;
    private void resample() {
        if (ending || paused || hidden || (editing && sentPreview) || reader == null) return;
        worker.removeCallbacks(tick);
        worker.post(tick);
    }
    private final MediaProjection.Callback callback = new MediaProjection.Callback() {
        @Override public void onStop() { main.post(ProjectionService.this::stop); }
        @Override public void onCapturedContentResize(int w, int h) {
            if (w > 0 && h > 0 && !ending) resize(w,h);
        }
        @Override public void onCapturedContentVisibilityChanged(boolean visible) {
            if (hidden == !visible) return;
            hidden = !visible;
            syncCapture();
        }
    };
    static boolean active() { return running.get() != null; }
    static String state() {
        ProjectionService service = running.get();
        return service == null ? "" : service.label;
    }
    static TerrainMatcher.Fix location() {
        ProjectionService service = running.get();
        return service == null ? null : service.current;
    }
    static void setRecording(boolean enabled) {
        ProjectionService service = running.get();
        if (service != null) service.worker.post(() -> {
            service.recording = enabled;
            service.breakTrail();
        });
    }
    private void breakTrail() {
        recorder.disconnect();
        main.post(atlas.trails::flush);
    }
    private void clearBadge() {
        challenges.reset();
        if (hadBadge) main.post(atlas.trails.special::disconnect);
        hadBadge = false;
    }

    private void checkChallenges(long now) {
        var fix = tracker.fix;
        if (fix == null || !atlas.prefs.getBoolean("autoChallenges",true)) {
            challenges.reset();
            return;
        }
        var keys = challenges.sample(frame,tracker.readHint(),fix,atlas.challenges(fix.region),now);
        if (keys.isEmpty()) return;
        long when = System.currentTimeMillis();
        int epoch = captureEpoch;
        main.post(() -> {
            if (!ending && running.get() == this && epoch == captureEpoch) atlas.recordChallenges(keys,when);
        });
    }
    private void checkBadges(long now) {
        var hits = tracker.findSpecial(frame,detector);
        if (hits.isEmpty()) {
            if (tracker.fix == null || tracker.fix.score < .47f) clearBadge();
            return;
        }
        hadBadge = true;
        var fix = tracker.fix;
        var ring = tracker.readHint();
        long wall = System.currentTimeMillis();
        int epoch = captureEpoch;
        main.post(() -> {
            if (ending || running.get() != this || epoch != captureEpoch) return;
            if (atlas.trails.observe(fix,ring,hits,now,wall)) DiscoveryHaptics.onNewSpecial(this,atlas);
        });
    }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        thread.start();
        worker = new Handler(thread.getLooper());
        atlas = Atlas.get(this);
        recording = atlas.prefs.getBoolean("recordTrail",true);
        atlas.prefs.registerOnSharedPreferenceChangeListener(sampling);
        power = getSystemService(PowerManager.class);
    }
    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"游戏地图定位",NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this,0,new Intent(this,ProjectionService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this,0,new Intent(this,MapActivity.class),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_map_pinned)
                .setContentTitle("星原随行 · 悬浮定位").setContentText("本机屏幕共享中，点此打开地图")
                .setOngoing(true).setContentIntent(open).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,R.drawable.ic_x),
                        "停止共享",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) { stop(); return START_NOT_STICKY; }
        if (active() || ending) return START_NOT_STICKY;
        Intent grant = intent.getParcelableExtra("grant");
        if (grant == null || !Settings.canDrawOverlays(this)) { stop(); return START_NOT_STICKY; }
        try {
            startForeground(NOTICE,notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            windowContext = this;
            if (Build.VERSION.SDK_INT >= 30) {
                Display screen = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
                windowContext = createDisplayContext(screen).createWindowContext(
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
                windowContext.setTheme(R.style.AppTheme);
            }
            overlay = new MapOverlay(windowContext,this,atlas.prefs.getInt("region",0));
            overlay.show();
            running = new WeakReference<>(this);
            atlas.motion.reset();
            atlas.tracking.publish(true,label,null,0,"");
            Point size = displaySize();
            worker.post(() -> startCapture(grant,size));
        } catch (RuntimeException e) { fail("无法显示地图，请检查悬浮窗权限"); }
        return START_NOT_STICKY;
    }
    private Point displaySize() {
        WindowManager wm = windowContext.getSystemService(WindowManager.class);
        if (Build.VERSION.SDK_INT >= 30) {
            Rect bounds = wm.getMaximumWindowMetrics().getBounds();
            return new Point(bounds.width(),bounds.height());
        }
        Point result = new Point();
        wm.getDefaultDisplay().getRealSize(result);
        return result;
    }
    private void startCapture(Intent grant, Point dimensions) {
        if (ending) return;
        try {
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK,grant);
            if (projection == null) { fail("共享已结束，请重新选择游戏"); return; }
            projection.registerCallback(callback,worker);
            tracker = new Tracker(new TerrainMatcher(atlas::open));
            detector = atlas.newDetector();
            resize(dimensions.x,dimensions.y);
        } catch (IOException e) { fail("定位索引无法加载"); }
        catch (RuntimeException e) { fail("无法启动采集，请重新授权共享"); }
    }
    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (overlay != null) overlay.rotated();
        if (Build.VERSION.SDK_INT < 34 && windowContext != null) {
            Point size = displaySize();
            worker.post(() -> resize(size.x,size.y));
        }
    }
    private void resize(int sourceWidth, int sourceHeight) {
        if (ending || projection == null || sourceWidth <= 0 || sourceHeight <= 0) return;
        float scale = Math.min(1,Math.min(540f/Math.min(sourceWidth,sourceHeight),1440f/Math.max(sourceWidth,sourceHeight)));
        int w = Math.max(2,Math.round(sourceWidth*scale/2)*2);
        int h = Math.max(2,Math.round(sourceHeight*scale/2)*2);
        if (w == width && h == height) return;
        int dpi = getResources().getDisplayMetrics().densityDpi;
        try {
            worker.removeCallbacks(tick);
            if (display != null) attach(false);
            if (reader != null) reader.close();
            width = w;
            height = h;
            reader = ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2);
            if (display == null) {
                display = projection.createVirtualDisplay("星原随行",w,h,dpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.getSurface(),null,worker);
                if (display == null) { fail("系统无法建立共享画面"); return; }
                attached = true;
            } else display.resize(w,h,dpi);
            base = Math.min(h, Math.round(w * 9f / 16));
            frame = new MiniMap.Frame(Math.min(w,Math.round(base * .49f)), Math.min(h,Math.round(base * .40f)));
            manual = readCalibration();
            sentPreview = false;
            syncCapture();
        } catch (RuntimeException e) { fail("共享画面尺寸调整失败"); }
    }
    private void attach(boolean enabled) {
        if (enabled == attached) return;
        display.setSurface(enabled ? reader.getSurface() : null);
        attached = enabled;
    }
    private void syncCapture() {
        if (display == null || reader == null || ending) return;
        worker.removeCallbacks(tick);
        captureEpoch++;
        tracker.reset();
        clearBadge();
        breakTrail();
        boolean portrait = width < height || base < 200;
        boolean freeze = (paused && !editing) || (editing && sentPreview);
        boolean waiting = hidden || portrait;
        try {
            // Android 14+ reports visible/resize only while recording. A detached surface
            // could otherwise strand a session that began in portrait or in the background.
            attach(!freeze && (!waiting || Build.VERSION.SDK_INT >= 34));
        } catch (RuntimeException error) { fail("共享已停止"); return; }
        if (freeze || waiting) {
            publish(editing ? "正在校准" : paused ? "已暂停" : hidden ? "等待游戏" : "请横屏",null);
        } else {
            publish(editing ? "正在校准" : "等待小地图",null);
            worker.postDelayed(tick,100);
        }
    }
    private MiniMap.Circle readCalibration() {
        String key = "ring_" + width + "x" + height;
        if (!atlas.prefs.contains(key+"_r")) return null;
        MiniMap.Circle chosen = new MiniMap.Circle(atlas.prefs.getFloat(key+"_x",0),atlas.prefs.getFloat(key+"_y",0),
                atlas.prefs.getFloat(key+"_r",0));
        return frame.inside(chosen) ? chosen : null;
    }
    @Override public void apply(MiniMap.Circle chosen, int cropWidth, int cropHeight) {
        worker.post(() -> {
            if (frame == null || (chosen != null && (frame.width != cropWidth || frame.height != cropHeight || !frame.inside(chosen)))) return;
            String key = "ring_" + width + "x" + height;
            SharedPreferences.Editor change = atlas.prefs.edit();
            if (chosen == null) change.remove(key+"_x").remove(key+"_y").remove(key+"_r");
            else change.putFloat(key+"_x",chosen.x).putFloat(key+"_y",chosen.y).putFloat(key+"_r",chosen.radius);
            change.apply();
            manual = chosen;
            syncCapture();
        });
    }
    @Override public void pause(boolean value) {
        worker.post(() -> { paused = value; syncCapture(); });
    }
    @Override public void calibration(boolean open) {
        worker.post(() -> {
            editing = open;
            sentPreview = false;
            syncCapture();
        });
    }
    private void publish(String status, TerrainMatcher.Fix fix) {
        publish(status,fix,PlayerMotion.Observation.NONE,SystemClock.elapsedRealtime(),0,"");
    }
    private void publishSample(String status, TerrainMatcher.Fix fix, long sampleTime, int interval, String limit) {
        PlayerMotion.Observation heading = fix == null ? PlayerMotion.Observation.NONE
                : PlayerMotion.observe(frame,tracker.readHint());
        int effective = (int)Math.max(interval,SystemClock.elapsedRealtime()-sampleTime+16);
        if (effective > interval+30 && limit.isEmpty()) limit = " · 识别耗时";
        publish(status,fix,heading,sampleTime,effective,limit);
    }
    private void publish(String status, TerrainMatcher.Fix fix, PlayerMotion.Observation heading,
                         long now, int interval, String limit) {
        int epoch = captureEpoch;
        main.post(() -> {
            if (ending || running.get() != this || epoch != captureEpoch) return;
            if (interval == 0) atlas.motion.reset();
            atlas.motion.update(fix,heading,now);
            atlas.guide.update(fix,now);
            label = status;
            current = fix;
            atlas.tracking.publish(true,status,fix,interval,limit);
        });
    }
    private void schedule(long started, int interval) {
        worker.postDelayed(tick,Sampling.remaining(started,SystemClock.elapsedRealtime(),interval));
    }
    private void sendPreview() {
        int[] pixels = new int[frame.gray.length];
        for (int i = 0; i < pixels.length; i++) pixels[i] = 0xff000000 | (frame.gray[i]&255) * 0x010101;
        Bitmap image = Bitmap.createBitmap(pixels,frame.width,frame.height,Bitmap.Config.ARGB_8888);
        MiniMap.Circle initial = manual == null ? tracker.circle(base) : manual;
        int epoch = captureEpoch;
        main.post(() -> {
            if (!ending && overlay != null && epoch == captureEpoch) overlay.preview(image,initial);
            else image.recycle();
        });
        sentPreview = true;
        attach(false);
    }
    private void process() {
        if (ending || (paused && !editing) || hidden || reader == null || width < height || base < 200) return;
        if (!Settings.canDrawOverlays(this)) { fail("悬浮窗权限已关闭"); return; }
        long now = SystemClock.elapsedRealtime();
        long generation = atlas.trails.generation();
        int interval = Sampling.interval(SamplingControl.rate(atlas.prefs));
        String limit = "";
        if (power.isPowerSaveMode()) {
            interval = 1000;
            limit = " · 系统省电";
        }
        if (power.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_MODERATE) {
            interval = 1000;
            limit = " · 温控限频";
        }
        try {
            try (Image image = reader.acquireLatestImage()) {
                if (image == null) {
                    recorder.disconnect();
                    clearBadge();
                    publishSample("等待画面",null,now,interval," · 等待画面");
                    schedule(now,interval);
                    return;
                }
                Image.Plane plane = image.getPlanes()[0];
                Rect crop = image.getCropRect();
                if (crop.width() < frame.width || crop.height() < frame.height) {
                    recorder.disconnect();
                    clearBadge();
                    publishSample("等待画面",null,now,interval," · 等待画面");
                    schedule(now,interval);
                    return;
                }
                frame.read(plane.getBuffer(),plane.getRowStride(),plane.getPixelStride(),crop.left,crop.top,
                        editing ? null : tracker.readHint());
            }
            if (editing) {
                if (!sentPreview) sendPreview();
                return;
            }
            tracker.step(frame,base,manual,now,interval);
            checkBadges(now);
            checkChallenges(now);
            if (recording) {
                if (generation != recorderGeneration) {
                    recorder.disconnect();
                    recorderGeneration = generation;
                }
                TrailRecorder.Segment part = recorder.accept(tracker.fix,now);
                int epoch = captureEpoch;
                if (part != null) main.post(() -> {
                    if (!ending && running.get() == this && epoch == captureEpoch) atlas.trails.add(part,generation);
                });
            }
            if (tracker.nextDelay > interval && limit.isEmpty()) limit = " · 搜索降频";
            publishSample(tracker.fix == null ? tracker.state : Atlas.NAMES[tracker.fix.region],
                    tracker.fix,now,tracker.nextDelay,limit);
            schedule(now,tracker.nextDelay);
        } catch (RuntimeException e) { fail("画面采集失败，请重新选择游戏"); }
    }
    private void fail(String message) {
        main.post(() -> {
            if (ending) return;
            Toast.makeText(this,message,Toast.LENGTH_LONG).show();
            stop();
        });
    }
    @Override public void stop() { stopSelf(); }
    @Override public void onDestroy() {
        ending = true;
        atlas.prefs.unregisterOnSharedPreferenceChangeListener(sampling);
        if (running.get() == this) {
            running.clear();
            atlas.motion.reset();
            atlas.guide.update(null);
            atlas.tracking.publish(false,"离线浏览",null,0,"");
        }
        atlas.trails.special.disconnect();
        atlas.trails.flush();
        if (overlay != null) overlay.close();
        worker.removeCallbacksAndMessages(null);
        worker.post(() -> {
            if (projection != null) projection.unregisterCallback(callback);
            if (display != null) display.release();
            if (reader != null) reader.close();
            if (projection != null) projection.stop();
            thread.quitSafely();
        });
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
