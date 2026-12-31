package app.apbettermap.mobile;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;
import static android.widget.LinearLayout.*;
import static app.apbettermap.mobile.Ui.*;

/** A second-level draft. The main filter panel owns persistence and cancellation. */
final class TypePanel extends BaseAdapter {
    private final MapActivity activity;
    private final LayerTypes types;
    private final List<String> shown = new ArrayList<>();
    private final Set<String> selected;
    private final TextView count;
    private final ListView items;

    TypePanel(MapActivity activity, LayerTypes types, Set<String> current) {
        this.activity = activity;
        this.types = types;
        selected = new HashSet<>(current == null ? types.counts.keySet() : current);
        count = label(activity, "", 16, DARK, false);
        items = new ListView(activity);
    }

    void show(View stage, String key, Consumer<Set<String>> accept) {
        Dialog dialog = new Dialog(activity);
        LinearLayout panel = group(activity, VERTICAL, PAPER);
        int pad = dp(activity, 12);
        panel.setPadding(pad, 0, pad, pad);
        LinearLayout header = group(activity, HORIZONTAL, 0);
        header.addView(label(activity, key, 18, INK, true), fill(activity, 50));
        header.addView(count, row(activity, WRAP_CONTENT, WRAP_CONTENT));
        panel.addView(header);
        if (types.counts.size() > 8) {
            EditText query = new EditText(activity);
            query.setSingleLine(true);
            query.setTextSize(16);
            query.setTextColor(text(activity,INK));
            query.setHintTextColor(text(activity,DARK));
            query.setHint("搜索名称");
            query.setContentDescription("筛选名称");
            query.setPadding(pad, 0, pad, 0);
            query.setBackground(bg(activity, MINT, 12));
            query.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
                @Override public void afterTextChanged(Editable s) { filter(s.toString().trim()); }
            });
            panel.addView(query, row(activity, MATCH_PARENT, 44));
        }
        items.setDivider(null);
        items.setPadding(0, 0, pad, 0);
        items.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        items.setAdapter(this);
        items.setOnItemClickListener((parent, view, position, id) -> {
            String name = shown.get(position);
            if (!selected.add(name)) selected.remove(name);
            refresh();
        });
        panel.addView(items, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        TextView empty = label(activity, "没有匹配的名称", 16, DARK, false);
        panel.addView(empty, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        items.setEmptyView(empty);
        LinearLayout actions = group(activity, HORIZONTAL, 0);
        actions.addView(option(activity, "全选", false, () -> {
            selected.addAll(shown);
            refresh();
        }), fill(activity, 48));
        actions.addView(option(activity, "全不选", false, () -> {
            selected.removeAll(shown);
            refresh();
        }), fill(activity, 48));
        actions.addView(option(activity, "取消", false, dialog::dismiss), fill(activity, 48));
        actions.addView(option(activity, "确定", true, () -> {
            accept.accept(selected);
            dialog.dismiss();
        }), fill(activity, 48));
        panel.addView(actions);
        filter("");
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        showPanel(dialog, stage, panel);
    }

    private void filter(String search) {
        shown.clear();
        for (String name : types.counts.keySet()) if (name.contains(search)) shown.add(name);
        refresh();
        items.setSelection(0);
    }
    private void refresh() {
        count.setText(activity.getString(R.string.layer_count, selected.size(), types.counts.size()));
        notifyDataSetChanged();
    }
    @Override public int getCount() { return shown.size(); }
    @Override public String getItem(int position) { return shown.get(position); }
    @Override public long getItemId(int position) { return position; }
    @Override public View getView(int position, View recycled, ViewGroup parent) {
        LinearLayout row = (LinearLayout) recycled;
        if (row == null) {
            row = group(activity, HORIZONTAL, 0);
            row.setMinimumHeight(dp(activity, 50));
            row.addView(LayerPanel.iconView(activity), row(activity, 32, 32));
            CheckBox box = new CheckBox(activity);
            box.setFocusable(false);
            box.setClickable(false);
            box.setTextColor(text(activity,INK));
            box.setTextSize(15);
            control(box);
            row.addView(box, fill(activity, WRAP_CONTENT));
            TextView amount = label(activity, "", 15, DARK, false);
            amount.setPadding(dp(activity, 4), 0, dp(activity, 8), 0);
            row.addView(amount, row(activity, WRAP_CONTENT, WRAP_CONTENT));
        }
        String name = getItem(position);
        Bitmap icon = types.icons.get(name);
        ((ImageView)row.getChildAt(0)).setImageBitmap(icon);
        CheckBox box = (CheckBox)row.getChildAt(1);
        box.setText(name);
        box.setChecked(selected.contains(name));
        ((TextView)row.getChildAt(2)).setText(String.valueOf(types.counts.get(name)));
        return row;
    }
}
