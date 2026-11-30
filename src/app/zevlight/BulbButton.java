package app.zevlight;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * The big torch button: a bulb that glows when the torch is on, with a ring that
 * follows your voice while listening. Drawn in code; TalkBack reads it as an on/off toggle.
 */
final class BulbButton extends View {
    // Bulb outline in a 108-unit box (the same shape as the launcher icon), centred on (54, 55).
    private static final float CX = 54, CY = 55, BOX = 64;

    private final Path glass = new Path(), base = new Path(), glassPx = new Path(), basePx = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final RectF bounds = new RectF();
    private final int maxPx;
    private boolean on, listening;
    private float glow, level; // 0..1
    private ValueAnimator anim;

    BulbButton(Context ctx) {
        super(ctx);
        maxPx = Ui.dp(ctx, 240);
        glass.moveTo(46, 61.1f);
        glass.arcTo(new RectF(36, 27, 72, 63), 116.4f, 307.2f, false); // circle centre (54,45) r 18
        glass.lineTo(61, 65);
        glass.lineTo(47, 65);
        glass.close();
        base.addRoundRect(new RectF(42, 68, 66, 74), 3, 3, Path.Direction.CW);
        base.addRoundRect(new RectF(45, 77.5f, 63, 83.5f), 3, 3, Path.Direction.CW);
        setClickable(true);
        setFocusable(true);
        setContentDescription("Torch");
        if (Build.VERSION.SDK_INT >= 30) setStateDescription("Off");
    }

    void setOn(boolean value) {
        if (on == value) return;
        on = value;
        if (Build.VERSION.SDK_INT >= 30) setStateDescription(on ? "On" : "Off"); // TalkBack hears taps too
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(glow, on ? 1f : 0f);
        anim.setDuration(220);
        anim.addUpdateListener(a -> { glow = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    void setListening(boolean value) {
        listening = value;
        if (!value) level = 0;
        invalidate();
    }

    /** Voice loudness from SpeechRecognizer.onRmsChanged (roughly -2 to 10 dB). */
    void setLevel(float rmsDb) {
        float next = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
        level = level * 0.6f + next * 0.4f; // smooth the jitter
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        int size = Math.min(width, maxPx);
        setMeasuredDimension(width, size);
    }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        float size = Math.min(getWidth(), getHeight());
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float scale = (isPressed() ? 0.96f : 1f) * size / BOX * 0.72f; // bulb about 0.64 x size tall

        // Warm glow behind the bulb.
        if (glow > 0.01f) {
            int a = Math.round(0x99 * glow);
            paint.setShader(new RadialGradient(cx, cy, size / 2f, Color.argb(a, 0xFF, 0xB8, 0x00), Color.argb(0, 0xFF, 0xB8, 0x00), Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, size / 2f, paint);
            paint.setShader(null);
        }

        // Listening ring that follows your voice.
        if (listening) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 3));
            paint.setColor(Color.argb(Math.round(70 + 150 * level), 0xFF, 0xD6, 0x0A));
            c.drawCircle(cx, cy, size * (0.40f + 0.05f * level), paint);
            paint.setStyle(Paint.Style.FILL);
        }

        matrix.setTranslate(-CX, -CY);
        matrix.postScale(scale, scale);
        matrix.postTranslate(cx, cy);
        glass.transform(matrix, glassPx);
        base.transform(matrix, basePx);

        // Glass: dark grey when off, warm yellow when on (blended while switching).
        glassPx.computeBounds(bounds, true);
        int top = blend(0xFF2C2C2E, 0xFFFFE680, glow), bottom = blend(0xFF2C2C2E, 0xFFFFB000, glow);
        paint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom, top, bottom, Shader.TileMode.CLAMP));
        c.drawPath(glassPx, paint);
        paint.setShader(null);
        if (glow < 0.99f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 1.5f));
            paint.setColor(Color.argb(Math.round(255 * (1 - glow)), 0x63, 0x63, 0x66));
            c.drawPath(glassPx, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        paint.setColor(blend(0xFF636366, 0xFFFFFFFF, glow));
        c.drawPath(basePx, paint);
    }

    private static int blend(int from, int to, float t) {
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * t);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * t);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
        return Color.rgb(r, g, b);
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate(); // pressed look
    }

    @SuppressWarnings("deprecation") // setChecked(boolean) is the only form before Android 16
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.ToggleButton");
        info.setCheckable(true);
        if (Build.VERSION.SDK_INT >= 36) {
            info.setChecked(on ? AccessibilityNodeInfo.CHECKED_STATE_TRUE : AccessibilityNodeInfo.CHECKED_STATE_FALSE);
        } else {
            info.setChecked(on);
        }
    }
}
