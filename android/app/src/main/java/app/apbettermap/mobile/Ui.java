package app.apbettermap.mobile;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

final class Ui {
    static final int PAPER = 0xfffcfbf5, DARK = 0xff123c39, GREEN = 0xff006857, MINT = 0xffdff4e9;
    static final int INK = 0xff142e2c, CORAL = 0xffa43d30;
    static int dp(Context c, float value) {
        return Math.round(c.getResources().getDisplayMetrics().density * value);
    }
    static boolean pixel(Context context) {
        return PixelSkin.activeFrame(context.getSharedPreferences("atlas",Context.MODE_PRIVATE)) != PixelSkin.DEFAULT;
    }
    static int text(Context context, int color) {
        if (!pixel(context)) return color;
        return switch (color) {
            case DARK, INK, 0xff3d5d55 -> PixelSkin.CREAM;
            case GREEN -> PixelSkin.MOSS;
            case CORAL -> PixelSkin.ROSE;
            default -> color;
        };
    }
    static Drawable bg(Context c, int color, float r) {
        if (pixel(c)) {
            int panel = switch (color) {
                case PAPER -> PixelSkin.INDIGO;
                case MINT, 0xffedf7f0 -> PixelSkin.SLATE;
                case GREEN -> PixelSkin.JADE;
                case CORAL -> PixelSkin.BERRY;
                default -> 0;
            };
            if (panel != 0) return PixelSkin.panel(c,panel);
        }
        return solid(c,color,r);
    }
    static GradientDrawable solid(Context c, int color, float r) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(c, r));
        return shape;
    }
    static void click(View v, Runnable run) {
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(ignored -> run.run());
        v.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x307b958b), null,
                solid(v.getContext(), Color.WHITE, 18)));
    }
    static TextView label(Context c, String text, int sp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(text(c,color));
        if (pixel(c)) v.setTypeface(Typeface.MONOSPACE,bold ? Typeface.BOLD : Typeface.NORMAL);
        else if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setIncludeFontPadding(false);
        return v;
    }
    static Drawable icon(Context c, int res, int color) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        return d;
    }
    static ImageButton button(Context c, int icon, String name, int color, Runnable run) {
        ImageButton b = new ImageButton(c);
        b.setBackground(null);
        b.setImageDrawable(icon(c, icon, color));
        b.setContentDescription(name);
        b.setPadding(0,0,0,0);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        click(b,run);
        return b;
    }
    static TextView action(Context c, int icon, String title, int fg, int bg, Runnable run) {
        TextView view = label(c, title, 16, fg, true);
        view.setGravity(Gravity.CENTER);
        view.setBackground(bg(c,bg,18));
        view.setCompoundDrawablesWithIntrinsicBounds(icon(c,icon,text(c,fg)),null,null,null);
        view.setCompoundDrawablePadding(dp(c,8));
        view.setPadding(dp(c,16),0,dp(c,16),0);
        click(view,run);
        return view;
    }
    static LinearLayout group(Context c, int orientation, int background) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(orientation);
        l.setGravity(Gravity.CENTER_VERTICAL);
        if (background != 0) {
            l.setBackground(bg(c,background,18));
            l.setElevation(dp(c,5));
            l.setClipToOutline(true);
        }
        return l;
    }
    static LinearLayout.LayoutParams row(Context c, int w, int h) {
        return new LinearLayout.LayoutParams(w<0?w:dp(c,w),h<0?h:dp(c,h));
    }
    static LinearLayout.LayoutParams fill(Context c, int height) {
        return new LinearLayout.LayoutParams(0, height<0?height:dp(c,height),1);
    }
    static TextView option(Context c, String text, boolean primary, Runnable run) {
        TextView item = label(c, text, 15, primary ? Color.WHITE : GREEN, true);
        item.setGravity(Gravity.CENTER);
        if (primary) item.setBackground(bg(c, GREEN, 12));
        click(item, run);
        return item;
    }
    static void control(TextView view) {
        Context context = view.getContext();
        view.setTextColor(text(context,view.getCurrentTextColor()));
        int accent = text(context,GREEN);
        if (view instanceof CompoundButton button) {
            button.setButtonTintList(ColorStateList.valueOf(accent));
            if (button instanceof Switch toggle) {
                int[][] states = {{android.R.attr.state_checked},{}};
                toggle.setThumbTintList(new ColorStateList(states,new int[]{accent,pixel(context) ? PixelSkin.CREAM : 0xffeeeeee}));
                toggle.setTrackTintList(new ColorStateList(states,new int[]{accent,pixel(context) ? 0xff7c82a4 : 0xff9aa5a0}));
            }
        }
        if (view instanceof EditText input) {
            input.setHintTextColor(text(context,DARK));
            input.setBackgroundTintList(ColorStateList.valueOf(accent));
        }
    }
    static void controls(View view) {
        if (view instanceof TextView label) control(label);
        if (view instanceof SeekBar bar) {
            // RGB sliders carry their own channel colours.
            CharSequence name = bar.getContentDescription();
            if (name == null || !"RGB".contains(name.toString())) {
                ColorStateList tint = ColorStateList.valueOf(text(view.getContext(),GREEN));
                bar.setProgressTintList(tint);
                bar.setThumbTintList(tint);
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) controls(group.getChildAt(i));
        }
    }
    static AlertDialog.Builder alert(Context context) {
        return new AlertDialog.Builder(context,pixel(context) ? R.style.PixelDialog : 0) {
            @Override public AlertDialog create() {
                AlertDialog dialog = super.create();
                dialog.setOnShowListener(ignored -> {
                    if (pixel(context)) dialog.getWindow().setBackgroundDrawable(PixelSkin.panel(context,PixelSkin.INDIGO));
                    controls(dialog.getWindow().getDecorView());
                });
                return dialog;
            }
        };
    }
    static void showPanel(Dialog dialog, View stage, View content) {
        showPanel(dialog, stage, content, 620);
    }
    static void showPanel(Dialog dialog, View stage, View content, int height) {
        Context context = stage.getContext();
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        controls(content);
        dialog.setContentView(content);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(bg(context, PAPER, 18));
        dialog.show();
        Runnable fit = () -> window.setLayout(Math.min(dp(context, 440), Math.round(
                        (stage.getWidth()-stage.getPaddingLeft()-stage.getPaddingRight())*.94f)),
                Math.min(dp(context,height),Math.round(
                        (stage.getHeight()-stage.getPaddingTop()-stage.getPaddingBottom())*.9f)));
        View.OnLayoutChangeListener resize = (v,l,t,r,b,ol,ot,or,ob) -> fit.run();
        stage.addOnLayoutChangeListener(resize);
        dialog.setOnDismissListener(d -> stage.removeOnLayoutChangeListener(resize));
        fit.run();
    }
    static FrameLayout.LayoutParams place(Context c, int width, int height, int gravity, int x, int y) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(width<0?width:dp(c,width),height<0?height:dp(c,height),gravity);
        p.setMargins(dp(c,x),dp(c,y),dp(c,x),dp(c,y));
        return p;
    }
}
