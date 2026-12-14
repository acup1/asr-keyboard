package io.github.asrkeyboard;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    private Ui() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout row(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static GradientDrawable background(Context context, int color, int radius) {
        return shape(context, context.getColor(color), radius, 0);
    }

    static GradientDrawable shape(Context context, int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        if (stroke != 0) shape.setStroke(dp(context, 1), stroke);
        return shape;
    }

    static RippleDrawable ripple(Context context, int color, int foreground, int radius, int stroke) {
        int highlight = Color.argb(42, Color.red(foreground), Color.green(foreground), Color.blue(foreground));
        return new RippleDrawable(ColorStateList.valueOf(highlight),
                shape(context, color, radius, stroke), shape(context, Color.WHITE, radius, 0));
    }

    static TextView text(Context context, int size, int color) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(context.getColor(color));
        return view;
    }

    static void bold(TextView view) {
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    static Button button(Context context, int label) {
        Button button = new Button(context);
        button.setText(label);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(context, 48));
        button.setMinimumHeight(dp(context, 48));
        button.setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6));
        button.setStateListAnimator(null);
        tint(button, R.color.surface, R.color.ink);
        return button;
    }

    static void tint(Button button, int background, int foreground) {
        Context context = button.getContext();
        int ink = context.getColor(foreground);
        button.setTextColor(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{context.getColor(R.color.muted), ink}));
        button.setBackgroundTintList(null);
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(42, Color.red(ink), Color.green(ink), Color.blue(ink))),
                background(context, background, 14), null));
    }

    static ImageButton icon(Context context, int icon, int label) {
        ImageButton button = new ImageButton(context);
        button.setMinimumHeight(dp(context, 48));
        button.setMinimumWidth(dp(context, 48));
        button.setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10));
        button.setScaleType(ImageButton.ScaleType.CENTER_INSIDE);
        button.setStateListAnimator(null);
        icon(button, icon, label);
        iconStyle(button, context.getColor(R.color.surface), context.getColor(R.color.ink), 14, 0);
        return button;
    }

    static void icon(ImageButton button, int icon, int label) {
        button.setImageResource(icon);
        button.setContentDescription(button.getContext().getString(label));
        button.setTooltipText(button.getContentDescription());
    }

    static void iconStyle(ImageButton button, int color, int ink, int radius, int stroke) {
        button.setImageTintList(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{(ink & 0x00ffffff) | 0x55000000, ink}));
        button.setBackgroundTintList(null);
        button.setBackground(ripple(button.getContext(), color, ink, radius, stroke));
    }
}
