package app.apbettermap.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;
import static android.view.ViewGroup.LayoutParams.*;
import static app.apbettermap.mobile.Ui.*;

/** The same preference editor in the activity and the floating settings page. */
@android.annotation.SuppressLint("ViewConstructor")
final class SamplingControl extends LinearLayout {
    private final Atlas atlas;
    private final TextView title, effective;
    private final SeekBar slider;
    private final Runnable refresh = this::refresh;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferences = (prefs,key) -> {
        if (Sampling.KEY.equals(key) || "mode".equals(key)) refresh();
    };

    static int rate(SharedPreferences prefs) {
        int legacy = switch (prefs.getInt("mode",1)) {
            case 0 -> 1;
            case 2 -> 4;
            default -> Sampling.DEFAULT_HZ;
        };
        return Math.max(Sampling.MIN_HZ,Math.min(Sampling.MAX_HZ,prefs.getInt(Sampling.KEY,legacy)));
    }

    SamplingControl(Context context) {
        super(context);
        atlas = Atlas.get(context);
        setOrientation(VERTICAL);
        title = label(context,"",16,DARK,true);
        addView(title,row(context,MATCH_PARENT,36));
        slider = new SeekBar(context);
        slider.setContentDescription("采样更新频率");
        slider.setMin(Sampling.MIN_HZ);
        slider.setMax(Sampling.MAX_HZ);
        slider.setProgress(rate(atlas.prefs));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar view) { }
            @Override public void onStopTrackingTouch(SeekBar view) { }
            @Override public void onProgressChanged(SeekBar view, int progress, boolean user) {
                if (user) atlas.prefs.edit().putInt(Sampling.KEY,progress).apply();
                refresh();
            }
        });
        addView(slider,row(context,MATCH_PARENT,44));
        effective = label(context,"",14,INK,false);
        effective.setMinHeight(dp(context,34));
        addView(effective,row(context,MATCH_PARENT,WRAP_CONTENT));
        refresh();
    }

    private void refresh() {
        int hz = rate(atlas.prefs);
        title.setText(getContext().getString(R.string.sampling_rate,hz));
        if (!slider.isPressed()) slider.setProgress(hz);
        TrackingState state = atlas.tracking;
        if (!state.active || state.interval <= 0) {
            effective.setText("开启定位后显示当前更新频率");
            return;
        }
        String frequency = String.format(Locale.ROOT,"%.1f",1000f/state.interval);
        effective.setText(getContext().getString(R.string.sampling_effective,frequency,state.limit));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        atlas.prefs.registerOnSharedPreferenceChangeListener(preferences);
        atlas.tracking.watch(refresh);
        refresh();
    }
    @Override protected void onDetachedFromWindow() {
        atlas.prefs.unregisterOnSharedPreferenceChangeListener(preferences);
        atlas.tracking.unwatch(refresh);
        super.onDetachedFromWindow();
    }
}
