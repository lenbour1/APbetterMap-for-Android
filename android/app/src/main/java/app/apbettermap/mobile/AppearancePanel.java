package app.apbettermap.mobile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Locale;
import java.util.function.IntConsumer;
import static android.view.ViewGroup.LayoutParams.*;
import static android.widget.LinearLayout.*;
import static app.apbettermap.mobile.MapAppearance.*;
import static app.apbettermap.mobile.Ui.*;

/** One editor for both the activity and the system overlay. Nothing is persisted until Apply. */
final class AppearancePanel {
    private static final String[] TABS = {"轨迹", "足迹范围", "引导线", "人物"};
    private static final String[] SHAPES = {"圆点", "圆环", "十字", "菱形", "箭头"};
    private static final int[] TINT = {0xffbe3636, 0xff138350, 0xff2863c6};
    private final Context context;
    private final Atlas atlas;
    private final LinearLayout root, body;
    private final ScrollView scroll;
    private final TextView[] tabs = new TextView[4];
    private final TextView[] labels = new TextView[3];
    private final SeekBar[] rgb = new SeekBar[3];
    private final ColorWheel wheel;
    private final TextView hex;
    private final View swatch, preview;
    private MapAppearance draft, original;
    private int tab;
    private boolean syncing;

    AppearancePanel(Context context, Runnable close) {
        this.context = context;
        atlas = Atlas.get(context);
        draft = new MapAppearance(atlas.prefs);
        original = new MapAppearance(atlas.prefs);
        root = group(context, VERTICAL, PAPER);
        LinearLayout head = group(context, HORIZONTAL, 0);
        int pad = dp(context, 12);
        head.setPadding(pad, 0, pad, 0);
        head.addView(label(context, "地图外观", 18, INK, true), fill(context, 46));
        head.addView(option(context, "恢复默认", false, () -> {
            draft = new MapAppearance();
            original = null;
            select(tab);
        }), row(context, 80, 46));
        root.addView(head);
        LinearLayout strip = group(context, HORIZONTAL, 0);
        strip.setPadding(dp(context, 6), 0, dp(context, 6), 0);
        for (int i = 0; i < tabs.length; i++) {
            int index = i;
            tabs[i] = label(context, TABS[i], 15, INK, true);
            tabs[i].setContentDescription("外观" + TABS[i]);
            tabs[i].setGravity(Gravity.CENTER);
            click(tabs[i], () -> select(index));
            strip.addView(tabs[i], fill(context, 44));
        }
        root.addView(strip);
        scroll = new ScrollView(context);
        body = group(context, VERTICAL, 0);
        body.setPadding(pad, dp(context, 6), pad, dp(context, 6));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        LinearLayout actions = group(context, HORIZONTAL, 0);
        int gap = dp(context, 6);
        actions.setPadding(gap, gap, gap, gap);
        actions.addView(option(context, "取消", false, close), fill(context, 46));
        actions.addView(option(context, "应用", true, () -> {
            draft.apply(atlas, original);
            close.run();
        }), fill(context, 46));
        root.addView(actions);
        preview = new Sample(context);
        preview.setBackground(bg(context, DARK, 12));
        wheel = new ColorWheel(context);
        wheel.setOnColorChanged(this::color);
        hex = label(context, "", 16, DARK, true);
        hex.setGravity(Gravity.CENTER);
        swatch = new View(context);
        for (int i = 0; i < 3; i++) {
            int channel = i;
            labels[i] = label(context, "", 15, INK, true);
            rgb[i] = slider("RGB".substring(i, i + 1), 0, 255, 0, value -> {
                if (syncing) return;
                int shift = 16 - channel * 8;
                color((draft.colors[tab] & ~(255 << shift)) | (value << shift));
            });
            ColorStateList tint = ColorStateList.valueOf(TINT[i]);
            rgb[i].setProgressTintList(tint);
            rgb[i].setThumbTintList(tint);
        }
        select(TRACK);
    }
    View content() { return root; }

    private SeekBar slider(String title, int min, int max, int current, IntConsumer update) {
        SeekBar bar = new SeekBar(context);
        bar.setContentDescription(title);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(current);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar view) { }
            @Override public void onStopTrackingTouch(SeekBar view) { }
            @Override public void onProgressChanged(SeekBar view, int progress, boolean user) {
                update.accept(progress);
            }
        });
        return bar;
    }

    private void color(int value) {
        draft.colors[tab] = value;
        syncing = true;
        for (int i = 0; i < 3; i++) {
            int level = (value >> (16 - 8 * i)) & 255;
            rgb[i].setProgress(level);
            labels[i].setText(context.getString(R.string.rgb_channel, "RGB".charAt(i), level));
        }
        syncing = false;
        wheel.setColor(value);
        hex.setText(String.format(Locale.ROOT, "#%06X", value & 0xffffff));
        swatch.setBackground(solid(context,value,12));
        preview.invalidate();
    }

    private void select(int which) {
        tab = which;
        for (int i = 0; i < tabs.length; i++) {
            boolean chosen = i == which;
            tabs[i].setSelected(chosen);
            tabs[i].setBackground(bg(context, chosen ? GREEN : MINT, 10));
            tabs[i].setTextColor(chosen ? Color.WHITE : text(context,DARK));
        }
        body.removeAllViews();
        body.addView(preview, row(context, MATCH_PARENT, 78));
        if (tab == TRACK) toggle("地图显示轨迹", draft.showLine, value -> draft.showLine = value);
        if (tab == COVERAGE) toggle("地图显示足迹范围", draft.showCoverage, value -> draft.showCoverage = value);
        if (tab == PLAYER) {
            LinearLayout choices = group(context, HORIZONTAL, 0);
            for (int i = 0; i < SHAPES.length; i++) {
                int index = i;
                choices.addView(option(context, SHAPES[i], draft.shape == i, () -> {
                    draft.shape = index;
                    select(PLAYER);
                }), fill(context, 42));
            }
            body.addView(choices);
            toggle("短程轨迹预测", draft.predict, value -> draft.predict = value);
        }
        String sizeName = switch (tab) {
            case COVERAGE -> "半径";
            case PLAYER -> "大小";
            default -> "线宽";
        };
        TextView size = label(context, sizeText(sizeName), 15, INK, true);
        line(size, 106, slider(TABS[tab] + sizeName, MIN[tab], MAX[tab], draft.sizes[tab], value -> {
            draft.sizes[tab] = value;
            size.setText(sizeText(sizeName));
            preview.invalidate();
        }));
        if (tab == GUIDE) {
            TextView radius = label(context,context.getString(R.string.finish_radius,draft.finishRadius),15,INK,true);
            line(radius,126,slider("段尾到达半径",MIN_FINISH,MAX_FINISH,draft.finishRadius,value -> {
                draft.finishRadius = value;
                radius.setText(context.getString(R.string.finish_radius,value));
                preview.invalidate();
            }));
            body.addView(label(context,"终点光圈与实际到达判定使用同一半径",14,INK,false),
                    row(context,MATCH_PARENT,40));
        }
        if (tab == COVERAGE) {
            LinearLayout radii = group(context, HORIZONTAL, 0);
            for (int metres : TrailStore.RADII) {
                radii.addView(option(context, metres + " 米", false, () -> {
                    draft.sizes[COVERAGE] = metres;
                    select(COVERAGE);
                }), fill(context, 42));
            }
            body.addView(radii);
            TextView opacity = label(context, context.getString(R.string.coverage_opacity, draft.areaOpacity), 15, INK, true);
            line(opacity, 106, slider("足迹浓度", 5, 100, draft.areaOpacity, value -> {
                draft.areaOpacity = value;
                opacity.setText(context.getString(R.string.coverage_opacity, value));
                preview.invalidate();
            }));
        }
        detach(wheel);
        detach(swatch);
        detach(hex);
        LinearLayout palette = group(context, HORIZONTAL, 0);
        palette.addView(wheel, fill(context, 150));
        LinearLayout sample = group(context, VERTICAL, 0);
        sample.setGravity(Gravity.CENTER);
        sample.addView(swatch, row(context, 74, 52));
        sample.addView(hex, row(context, MATCH_PARENT, 38));
        palette.addView(sample, row(context, 96, WRAP_CONTENT));
        body.addView(palette);
        for (int i = 0; i < 3; i++) line(labels[i], 68, rgb[i]);
        color(draft.colors[tab]);
        scroll.scrollTo(0, 0);
        controls(root);
    }
    private void toggle(String title, boolean value, java.util.function.Consumer<Boolean> update) {
        Switch control = new Switch(context);
        control.setText(title);
        control.setTextColor(text(context,INK));
        control.setTextSize(15);
        control.setChecked(value);
        control.setOnCheckedChangeListener((button, checked) -> {
            update.accept(checked);
            preview.invalidate();
        });
        body.addView(control, row(context, MATCH_PARENT, 44));
    }
    private String sizeText(String title) {
        int size = draft.sizes[tab];
        if (tab == COVERAGE) return title + " " + size + " 米";
        if (tab == PLAYER) return title + " " + size + " dp";
        return String.format(Locale.ROOT, "%s %.1f dp", title, size / 10f);
    }
    private void detach(View view) {
        if (view.getParent() instanceof LinearLayout parent) parent.removeView(view);
    }
    private void line(TextView title, int width, SeekBar bar) {
        detach(title);
        detach(bar);
        LinearLayout row = group(context, HORIZONTAL, 0);
        row.addView(title, row(context, width, 44));
        row.addView(bar, fill(context, 44));
        body.addView(row);
    }

    private final class Sample extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        Sample(Context context) {
            super(context);
            setContentDescription("外观预览");
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeJoin(Paint.Join.ROUND);
            brush.setStrokeCap(Paint.Cap.ROUND);
        }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), density = getResources().getDisplayMetrics().density;
            float mid = w * .5f;
            path.rewind();
            path.moveTo(w * .06f, h * .72f);
            path.lineTo(w * .29f, h * .26f);
            path.lineTo(mid, h / 2);
            brush.setColor(draft.coverageColor());
            brush.setStrokeWidth((10 + draft.sizes[COVERAGE] * .25f) * density);
            if (draft.showCoverage) canvas.drawPath(path, brush);
            brush.setColor(draft.colors[TRACK]);
            brush.setStrokeWidth(draft.sizes[TRACK] * .1f * density);
            if (draft.showLine) canvas.drawPath(path, brush);
            path.rewind();
            path.moveTo(mid, h / 2);
            path.lineTo(w * .68f, h * .7f);
            path.lineTo(w * .9f, h * .28f);
            brush.setColor(draft.colors[GUIDE]);
            brush.setStrokeWidth(draft.sizes[GUIDE] * .1f * density);
            canvas.drawPath(path, brush);
            canvas.drawCircle(w * .9f,h * .28f,(4+draft.finishRadius*.3f)*density,brush);
            draft.drawPlayer(canvas, mid, h / 2, density, 72, w * .18f, -h * .23f);
        }
    }
}
