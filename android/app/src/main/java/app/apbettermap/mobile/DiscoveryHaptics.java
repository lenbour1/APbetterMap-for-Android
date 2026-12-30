package app.apbettermap.mobile;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;

final class DiscoveryHaptics {
    private DiscoveryHaptics() {
    }

    @SuppressWarnings("deprecation")
    static void onNewSpecial(Context context, Atlas atlas) {
        if (!atlas.prefs.getBoolean("vibrateSpecial", true)) {
            return;
        }

        try {
            if (context.checkSelfPermission(Manifest.permission.VIBRATE)
                    != PackageManager.PERMISSION_GRANTED
                    || Settings.System.getInt(context.getContentResolver(),
                            Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) {
                return;
            }

            Vibrator vibrator = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager manager = context.getSystemService(VibratorManager.class);
                if (manager != null) {
                    vibrator = manager.getDefaultVibrator();
                }
            }
            if (vibrator == null) {
                vibrator = context.getSystemService(Vibrator.class);
            }
            if (vibrator == null || !vibrator.hasVibrator()) {
                return;
            }

            VibrationEffect pulse =
                    VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(pulse, new VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_NOTIFICATION)
                        .build());
            } else {
                vibrator.vibrate(pulse, new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .build());
            }
        } catch (RuntimeException ignored) {
            // Some devices restrict vibration for a service while a game is in front.
        }
    }
}
