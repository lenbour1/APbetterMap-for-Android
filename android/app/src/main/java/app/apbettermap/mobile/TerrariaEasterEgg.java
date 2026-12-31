package app.apbettermap.mobile;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static app.apbettermap.mobile.Ui.*;

/** Watches single-finger strokes on the main map, never the draggable overlay. */
final class TerrariaEasterEgg {
    private static final String CODE = "UUDDLRLRBA";
    private static final long TIMEOUT = 5000;
    private final FrameLayout stage;
    private final SharedPreferences prefs;
    private final float minimum;
    private final Runnable expire = this::reset;
    private LinearLayout pad;
    private int progress;
    private float downX, downY;
    private boolean tracking;

    TerrariaEasterEgg(FrameLayout stage, SharedPreferences prefs) {
        this.stage = stage;
        this.prefs = prefs;
        minimum = dp(stage.getContext(), 32);
    }

    void touch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                downX = event.getX();
                downY = event.getY();
                tracking = true;
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> reset();
            case MotionEvent.ACTION_UP -> {
                if (!tracking) return;
                tracking = false;
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                float x = Math.abs(dx), y = Math.abs(dy);
                if (Math.max(x, y) < minimum || Math.max(x, y) < 1.5f * Math.min(x, y)) {
                    reset();
                } else if (x > y) {
                    enter(dx < 0 ? 'L' : 'R');
                } else {
                    enter(dy < 0 ? 'U' : 'D');
                }
            }
        }
    }

    boolean key(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() != 0) return false;
        char symbol = switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP -> 'U';
            case KeyEvent.KEYCODE_DPAD_DOWN -> 'D';
            case KeyEvent.KEYCODE_DPAD_LEFT -> 'L';
            case KeyEvent.KEYCODE_DPAD_RIGHT -> 'R';
            case KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_B -> 'B';
            case KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_A -> 'A';
            default -> 0;
        };
        boolean choosing = pad != null;
        enter(symbol);
        return choosing && (symbol == 'B' || symbol == 'A');
    }

    private void enter(char symbol) {
        if (prefs.getBoolean(PixelSkin.UNLOCKED, false)) return;
        stage.removeCallbacks(expire);
        if (CODE.charAt(progress) == symbol) {
            progress++;
        } else {
            boolean doubleUp = progress == 2 && symbol == 'U';
            reset();
            if (symbol != 'U') return;
            progress = doubleUp ? 2 : 1;
        }
        if (progress == CODE.length()) {
            reset();
            prefs.edit().putBoolean(PixelSkin.UNLOCKED, true).putBoolean(PixelSkin.ENABLED, true).apply();
            Toast.makeText(stage.getContext(), "已解锁「像素探险」", Toast.LENGTH_SHORT).show();
            return;
        }
        if (CODE.charAt(progress) == 'B') showButtons();
        if (CODE.charAt(progress) == 'A') pad.getChildAt(0).setAlpha(.55f);
        stage.postDelayed(expire, TIMEOUT);
    }

    private void showButtons() {
        var context = stage.getContext();
        pad = group(context, LinearLayout.HORIZONTAL, 0);
        for (char letter : new char[]{'B', 'A'}) {
            TextView button = label(context, String.valueOf(letter), 25, PixelSkin.CREAM, true);
            button.setGravity(Gravity.CENTER);
            button.setBackground(PixelSkin.panel(context, letter == 'B' ? PixelSkin.BERRY : PixelSkin.JADE));
            click(button, () -> enter(letter));
            var layout = row(context, 64, 60);
            layout.setMargins(dp(context, 6), 0, dp(context, 6), 0);
            pad.addView(button, layout);
        }
        stage.addView(pad, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));
    }

    void reset() {
        tracking = false;
        progress = 0;
        stage.removeCallbacks(expire);
        if (pad != null) {
            stage.removeView(pad);
            pad = null;
        }
    }
}
