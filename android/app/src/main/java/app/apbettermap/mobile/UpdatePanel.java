package app.apbettermap.mobile;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.view.View;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static android.view.ViewGroup.LayoutParams.*;
import static app.apbettermap.mobile.Ui.*;

/** Only an explicit check reads the public release manifest. The browser handles APK downloads. */
final class UpdatePanel {
    private static final String PROJECT = "lenbour1/APbetterMap-for-Android";
    static final String REPOSITORY = "https://github.com/" + PROJECT;
    private static final String MIRROR = "https://gh-proxy.com/";
    private static final Pattern PACKAGE = Pattern.compile(
            "([0-9a-fA-F]{64}) +APbetterMap-Android-v([0-9]{1,6}[.][0-9]{1,6}[.][0-9]{1,6})[.]apk");
    private final MapActivity activity;
    private final SharedPreferences prefs;
    private final String installed;
    private TextView result, check, download;
    private boolean mirror;
    private int request;

    UpdatePanel(MapActivity activity) {
        this.activity = activity;
        installed = version(activity);
        prefs = activity.getSharedPreferences("updates", Context.MODE_PRIVATE);
        mirror = prefs.getBoolean("mirror", true);
    }

    static String version(Context context) {
        try {
            String name = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            return name == null ? "未知" : name;
        } catch (PackageManager.NameNotFoundException missing) {
            return "未知";
        }
    }

    void show() {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = group(activity, LinearLayout.VERTICAL, 0);
        int pad = dp(activity, 20);
        body.setPadding(pad, dp(activity, 10), pad, 0);
        scroll.addView(body);
        body.addView(label(activity, "当前版本  v" + installed, 16, DARK, true), row(activity, MATCH_PARENT, 42));
        RadioGroup sources = new RadioGroup(activity);
        RadioButton accelerated = source(sources, "国内加速 · gh-proxy.com");
        RadioButton official = source(sources, "GitHub 官方源");
        sources.check((mirror ? accelerated : official).getId());
        body.addView(sources);
        result = label(activity, "", 15, INK, false);
        result.setLineSpacing(dp(activity, 3), 1);
        result.setPadding(0, dp(activity, 12), 0, dp(activity, 12));
        result.setTextIsSelectable(true);
        body.addView(result, row(activity, MATCH_PARENT, WRAP_CONTENT));
        check = option(activity, "检查更新", true, this::check);
        body.addView(check, row(activity, MATCH_PARENT, 48));
        download = label(activity, "", 16, GREEN, true);
        download.setGravity(android.view.Gravity.CENTER);
        body.addView(download, row(activity, MATCH_PARENT, 48));
        reset();
        sources.setOnCheckedChangeListener((group, id) -> {
            mirror = id == accelerated.getId();
            prefs.edit().putBoolean("mirror", mirror).apply();
            reset();
        });
        AlertDialog dialog = alert(activity).setTitle("软件更新").setView(scroll)
                .setNeutralButton("发布记录", (d, b) -> activity.openLink(REPOSITORY + "/releases"))
                .setPositiveButton("关闭", null).create();
        dialog.setOnDismissListener(d -> request++);
        dialog.show();
    }

    private RadioButton source(RadioGroup group, String name) {
        RadioButton button = new RadioButton(activity);
        button.setText(name);
        button.setTextSize(16);
        button.setTextColor(text(activity,INK));
        control(button);
        group.addView(button, MATCH_PARENT, dp(activity, 48));
        return button;
    }

    private void reset() {
        request++;
        check.setEnabled(true);
        download.setVisibility(View.GONE);
        result.setText("手动检查公开版，安装包由浏览器下载。");
    }

    private void check() {
        int id = ++request;
        boolean useMirror = mirror;
        String releases = (useMirror ? MIRROR : "") + REPOSITORY + "/releases/";
        check.setEnabled(false);
        download.setVisibility(View.GONE);
        result.setText("正在检查公开版…");
        new Thread(() -> {
            try {
                String manifest = manifest(releases, useMirror);
                activity.runOnUiThread(() -> {
                    if (id == request && !activity.isDestroyed()) showRelease(manifest, releases);
                });
            } catch (IOException | SecurityException failure) {
                activity.runOnUiThread(() -> {
                    if (id != request || activity.isDestroyed()) return;
                    check.setEnabled(true);
                    result.setText("连接失败，请切换更新源或稍后重试。");
                });
            }
        }, "check-android-release").start();
    }

    private static String manifest(String releases, boolean useMirror) throws IOException {
        try {
            String text = fetch(releases + "latest/download/SHA256SUMS", 512);
            if (PACKAGE.matcher(text).matches() || useMirror) return text;
        } catch (IOException unavailable) {
            if (useMirror) throw unavailable;
        }
        String json = fetch("https://api.github.com/repos/" + PROJECT + "/releases/latest", 128 * 1024);
        try {
            JSONObject release = new JSONObject(json);
            String expected = "APbetterMap-Android-" + release.getString("tag_name").replaceFirst("^android-", "") + ".apk";
            JSONArray assets = release.getJSONArray("assets");
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                String digest = asset.optString("digest");
                if (expected.equals(asset.getString("name")) && digest.startsWith("sha256:")) {
                    return digest.substring(7) + "  " + expected;
                }
            }
            return "";
        } catch (JSONException invalid) {
            throw new IOException("Invalid release metadata", invalid);
        }
    }

    private static String fetch(String address, int limit) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(6000);
        connection.setUseCaches(false);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Release unavailable");
            try (InputStream input = connection.getInputStream()) {
                byte[] bytes = new byte[limit];
                int used = 0;
                while (used < bytes.length) {
                    int count = input.read(bytes, used, bytes.length - used);
                    if (count < 0) return new String(bytes, 0, used, StandardCharsets.US_ASCII).trim();
                    used += count;
                }
                throw new IOException("Unexpected manifest size");
            }
        } finally {
            connection.disconnect();
        }
    }

    private void showRelease(String manifest, String releases) {
        check.setEnabled(true);
        Matcher match = PACKAGE.matcher(manifest);
        if (!match.matches()) {
            result.setText("版本清单格式异常，请切换更新源。");
            return;
        }
        String latest = match.group(2);
        String status;
        if (!activity.getPackageName().equals("app.apbettermap.mobile.release")) {
            status = "公开版 v" + latest + " 与当前体验版独立安装。";
        } else if (installed.equals(latest)) {
            status = "已是最新公开版 v" + latest;
        } else if (newer(latest, installed)) {
            status = "发现新版本 v" + latest;
        } else {
            result.setText(activity.getString(R.string.release_older, latest));
            return;
        }
        result.setText(activity.getString(R.string.release_digest, status, match.group(1)));
        String file = "APbetterMap-Android-v" + latest + ".apk";
        download.setText(activity.getString(R.string.release_download, latest));
        click(download, () -> activity.openLink(releases + "download/android-v" + latest + "/" + file));
        download.setVisibility(View.VISIBLE);
    }

    static boolean newer(String latest, String installed) {
        String[] a = latest.split("[.]");
        String[] b = installed.split("[-+]", 2)[0].split("[.]");
        if (b.length != 3) return false;
        for (int i = 0; i < 3; i++) {
            if (!b[i].matches("[0-9]{1,6}")) return false;
            int diff = Integer.parseInt(a[i]) - Integer.parseInt(b[i]);
            if (diff != 0) return diff > 0;
        }
        return installed.contains("-");
    }
}
