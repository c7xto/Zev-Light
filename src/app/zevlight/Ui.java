package app.zevlight;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers for the dark, large-text screen (built in code, no layout files). Same style as Maths Alarm. */
final class Ui {
    private Ui() {}

    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface HEAVY = Typeface.create("sans-serif", Typeface.BOLD);

    static int dp(Context ctx, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    static int color(Context ctx, int res) {
        return ctx.getColor(res);
    }

    static TextView text(Context ctx, float sp, int colorRes) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color(ctx, colorRes));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static GradientDrawable rounded(int fill, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(radiusPx);
        d.setColor(fill);
        return d;
    }

    /** Rounded background (fill may be transparent) that lightens while pressed. */
    static RippleDrawable pressable(int fill, float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(fill, radiusPx), rounded(0xFFFFFFFF, radiusPx));
    }

    /** A large pill button filled yellow (the main action: Listen). */
    static Button pill(Context ctx) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setTypeface(MEDIUM);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        b.setMinHeight(dp(ctx, 56));
        b.setMinimumHeight(dp(ctx, 56));
        b.setPadding(dp(ctx, 20), dp(ctx, 10), dp(ctx, 20), dp(ctx, 10));
        return b;
    }

    /** Yellow fill with black text, or {@code plainBg} with yellow text. */
    static void stylePill(Context ctx, Button b, boolean filled, int plainBg) {
        b.setTextColor(color(ctx, filled ? R.color.on_yellow : R.color.yellow));
        b.setBackground(pressable(color(ctx, filled ? R.color.yellow : plainBg), dp(ctx, 999)));
    }

    /** A full-width text row inside a card, in yellow, like a list action. */
    static Button rowButton(Context ctx, String label) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTextColor(color(ctx, R.color.yellow));
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        b.setMinHeight(dp(ctx, 52));
        b.setMinimumHeight(dp(ctx, 52));
        b.setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, rounded(0xFFFFFFFF, dp(ctx, 12))));
        return b;
    }

    /** A grouped, rounded dark-grey card. */
    static LinearLayout card(Context ctx) {
        LinearLayout l = column(ctx);
        l.setBackground(rounded(color(ctx, R.color.card), dp(ctx, 12)));
        l.setClipToOutline(true);
        return l;
    }

    /** Hairline between rows, inset from the start like a grouped list. */
    static void separator(Context ctx, LinearLayout parent, int insetDp) {
        View v = new View(ctx);
        v.setBackgroundColor(color(ctx, R.color.separator));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                Math.max(1, dp(ctx, 0.5f)));
        p.setMarginStart(dp(ctx, insetDp));
        parent.addView(v, p);
    }

    /** Small grey title above a card. */
    static TextView sectionHeader(Context ctx, String label) {
        TextView t = text(ctx, 15, R.color.muted);
        t.setTypeface(MEDIUM);
        t.setText(label);
        heading(t);
        t.setPaddingRelative(dp(ctx, 16), 0, dp(ctx, 16), 0);
        return t;
    }

    /** Marks a title for TalkBack's heading navigation (Android 9+; older versions skip it). */
    static void heading(View v) {
        if (Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true);
    }

    /** A labelled text field row inside a card: grey label above, white text below. */
    static EditText field(Context ctx, LinearLayout card, String label, String hint) {
        TextView l = text(ctx, 13, R.color.muted);
        l.setText(label);
        l.setPaddingRelative(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), 0);
        card.addView(l);
        EditText e = new EditText(ctx);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        e.setTextColor(color(ctx, R.color.text));
        e.setHintTextColor(color(ctx, R.color.muted));
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setMaxLines(4);
        e.setBackground(null);
        e.setMinHeight(dp(ctx, 48));
        e.setPaddingRelative(dp(ctx, 16), dp(ctx, 4), dp(ctx, 16), dp(ctx, 12));
        e.setId(View.generateViewId());
        l.setLabelFor(e.getId()); // TalkBack reads the label with the field
        card.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    static LinearLayout column(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** A column that never grows wider than {@code maxDp} (tablets, landscape), centred by its parent. */
    static LinearLayout cappedColumn(Context ctx, int maxDp) {
        final int max = dp(ctx, maxDp);
        LinearLayout l = new LinearLayout(ctx) {
            @Override
            protected void onMeasure(int w, int h) {
                if (MeasureSpec.getMode(w) != MeasureSpec.UNSPECIFIED && MeasureSpec.getSize(w) > max) {
                    w = MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY);
                }
                super.onMeasure(w, h);
            }
        };
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static FrameLayout.LayoutParams centredTop() {
        return new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL);
    }

    static LinearLayout.LayoutParams matchWidth(Context ctx, int topMarginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(ctx, topMarginDp);
        return p;
    }

    /**
     * Android 15+ always draws apps edge to edge; do the same from Android 11 and pad the
     * content so nothing sits under the status bar, navigation bar, camera cut-out or keyboard.
     */
    @SuppressWarnings("deprecation") // still needed on Android 11-14; ignored from 15 on
    static void edgeToEdge(Activity a, View root) {
        if (Build.VERSION.SDK_INT < 30) return;
        a.getWindow().setDecorFitsSystemWindows(false);
        final int l = root.getPaddingLeft(), t = root.getPaddingTop(), r = root.getPaddingRight(), b = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(l + i.left, t + i.top, r + i.right, b + i.bottom);
            return insets;
        });
    }
}
