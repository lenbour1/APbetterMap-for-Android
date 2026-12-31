package app.apbettermap.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;
import static app.apbettermap.mobile.Ui.*;

/** Shared draft editor for the map and floating window. */
@android.annotation.SuppressLint("ViewConstructor") // Created in code with the live map and its host's close action.
final class SkinPanel extends LinearLayout {
    static final int HEIGHT = 358;
    private final Switch enabled;
    private final TextView leaf, twig;
    private final LayoutParams previewSize;
    private int selected;

    SkinPanel(Context context, MapCanvas map, Runnable close) {
        super(context);
        SharedPreferences prefs = Atlas.get(context).prefs;
        selected = PixelSkin.selected(prefs);
        setOrientation(VERTICAL);
        int gap = dp(context, 12);
        setPadding(gap, 0, gap, gap);
        LinearLayout title = group(context, HORIZONTAL, 0);
        title.addView(label(context, "UI 设置", 19, INK, true), fill(context, 52));
        title.addView(option(context, "恢复默认", false, this::reset), row(context, 88, 48));
        addView(title);
        ScrollView scroll = new ScrollView(context);
        LinearLayout body = group(context, VERTICAL, 0);
        scroll.addView(body);
        LayoutParams space = new LayoutParams(MATCH_PARENT, 0, 1);
        space.bottomMargin = dp(context, 8);
        addView(scroll, space);
        enabled = new Switch(context);
        enabled.setText("像素探险");
        enabled.setTextSize(17);
        enabled.setTextColor(text(context,INK));
        control(enabled);
        enabled.setChecked(PixelSkin.activeFrame(prefs) != PixelSkin.DEFAULT);
        body.addView(enabled, row(context, MATCH_PARENT, 48));
        LinearLayout choices = group(context, HORIZONTAL, 0);
        body.addView(choices, row(context, MATCH_PARENT, WRAP_CONTENT));
        previewSize = row(context, MATCH_PARENT, 128);
        previewSize.bottomMargin = dp(context, 5);
        leaf = choice(choices, map, "密叶 Leaf", PixelSkin.LEAF);
        twig = choice(choices, map, "细枝 TwigLeaf", PixelSkin.TWIG_LEAF);
        enabled.setOnCheckedChangeListener((button, checked) -> refresh());
        refresh();
        LinearLayout actions = group(context, HORIZONTAL, 0);
        actions.addView(option(context, "取消", false, close), fill(context, 48));
        actions.addView(option(context, "应用", true, () -> {
            prefs.edit().putBoolean(PixelSkin.ENABLED, enabled.isChecked())
                    .putInt(PixelSkin.FRAME, selected).apply();
            close.run();
        }), fill(context, 48));
        addView(actions);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int available = MeasureSpec.getSize(heightSpec) - dp(getContext(), 226);
        previewSize.height = Math.max(dp(getContext(), 68), Math.min(dp(getContext(), 128), available));
        super.onMeasure(widthSpec, heightSpec);
    }

    private TextView choice(LinearLayout choices, MapCanvas map, String name, int theme) {
        Context context = getContext();
        LinearLayout item = group(context, VERTICAL, 0);
        int gap = dp(context, 4);
        item.setPadding(gap, gap, gap, gap);
        choices.addView(item, fill(context, WRAP_CONTENT));
        MinimapFrame preview = new MinimapFrame(context);
        preview.setContentDescription(null);
        item.setContentDescription(name);
        preview.setHandlesVisible(false);
        preview.setTheme(theme);
        ImageView terrain = new ImageView(context);
        terrain.setBackgroundColor(DARK);
        terrain.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (map.data != null) terrain.setImageBitmap(map.data.preview);
        preview.addView(terrain);
        item.addView(preview, previewSize);
        TextView caption = label(context, name, 15, DARK, true);
        caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        caption.setGravity(Gravity.CENTER);
        item.addView(caption, row(context, MATCH_PARENT, 44));
        click(item, () -> {
            selected = theme;
            enabled.setChecked(true);
            refresh();
        });
        return caption;
    }

    private void reset() {
        selected = PixelSkin.LEAF;
        enabled.setChecked(false);
        refresh();
    }

    private void refresh() {
        highlight(leaf, enabled.isChecked() && selected == PixelSkin.LEAF);
        highlight(twig, enabled.isChecked() && selected == PixelSkin.TWIG_LEAF);
    }

    private void highlight(TextView caption, boolean active) {
        ((LinearLayout) caption.getParent()).setSelected(active);
        caption.setSelected(active);
        caption.setTextColor(active ? Color.WHITE : text(getContext(),DARK));
        caption.setBackground(bg(getContext(), active ? GREEN : MINT, 8));
    }
}
