package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.CompoundButton;

/** A switch like a lamp on a beam: slid to the end, it lights up. */
final class CellarSwitch extends CompoundButton {
    /** Half the beam, the lamp and how far its light goes, in dp. */
    private static final float REACH = 13f, LAMP = 8f, GLOW = 18f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint();
    private int darkBeam, on;
    private float position;
    private float press;
    private ValueAnimator movement;
    private ValueAnimator pressure;

    CellarSwitch(Context context) {
        super(context);
        setButtonDrawable(null);
        setBackground(null);
        setPadding(0, 0, 0, 0);
        setClickable(true);
        setFocusable(true);
        repaint();
    }

    /** Take on the theme's colour. */
    void repaint() {
        darkBeam = Tint.of(0xFF2C3D42);
        on = Tint.of(Tone.SWITCH, Shade.CYAN);
        glow.setShader(new RadialGradient(0f, 0f, GLOW, new int[]{accent(255f), accent(82f), accent(0f)},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(dp(64), widthSpec), resolveSize(dp(48), heightSpec));
    }

    @Override
    public void setChecked(boolean checked) {
        super.setChecked(checked);
        float target = isChecked() ? 1f : 0f;
        if (movement != null) movement.cancel();
        if (!isLaidOut() || !isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
            position = target;
            invalidate();
            return;
        }
        movement = animateValue(position, target, value -> position = value);
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        if (pressure != null) pressure.cancel();
        float target = pressed && isEnabled() ? 1f : 0f;
        if (!isLaidOut() || !ValueAnimator.areAnimatorsEnabled()) {
            press = target;
            invalidate();
        } else {
            pressure = animateValue(press, target, value -> press = value);
        }
    }

    private interface Frame { void apply(float value); }

    private ValueAnimator animateValue(float from, float to, Frame frame) {
        ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        animator.setDuration(200L);
        animator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        animator.addUpdateListener(value -> {
            frame.apply((float) value.getAnimatedValue());
            invalidate();
        });
        animator.start();
        return animator;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        canvas.save();
        canvas.scale(density, density);
        canvas.translate(getWidth() / density / 2f, getHeight() / density / 2f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(3f);
        paint.setColor(blend(darkBeam, blend(Settings.SURFACE, on, 0.5f), position));
        canvas.drawLine(-REACH, 0f, REACH, 0f, paint);

        float offset = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 1f - position : position;
        canvas.translate((offset * 2f - 1f) * REACH, 0f);
        glow.setAlpha(Math.round(115f * position));
        canvas.drawCircle(0f, 0f, GLOW, glow);
        paint.setStyle(Paint.Style.FILL);
        if (press > 0f || isFocused()) {
            paint.setColor(accent(31f * Math.max(press, isFocused() ? 1f : 0f)));
            canvas.drawCircle(0f, 0f, GLOW, paint);
        }
        paint.setColor(blend(Settings.UNLIT, on, position));
        canvas.drawCircle(0f, 0f, LAMP + 1.5f * press, paint);
        canvas.restore();
    }

    /** The accent at the given alpha (0 to 255). */
    private int accent(float alpha) {
        return (int) alpha << 24 | on & 0xFFFFFF;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.Switch";
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setCheckable(true);
        info.setChecked(isChecked());
    }

    @Override
    public void jumpDrawablesToCurrentState() {
        super.jumpDrawablesToCurrentState();
        if (movement != null) movement.cancel();
        if (pressure != null) pressure.cancel();
        position = isChecked() ? 1f : 0f;
        press = isPressed() ? 1f : 0f;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (movement != null) movement.cancel();
        if (pressure != null) pressure.cancel();
        super.onDetachedFromWindow();
    }

    private int dp(int value) { return Settings.dp(getContext(), value); }

    private static int blend(int from, int to, float amount) {
        return Color.rgb(
                (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * amount),
                (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * amount),
                (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * amount));
    }
}
