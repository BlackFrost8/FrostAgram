package com.frostagram.extension;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.StateListAnimator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

import java.util.Random;

/**
 * How a button answers a finger: it gives way while pressed, springs back when let go, and
 * one of FrostAgram's own lets go of a little frost as it is clicked. Instagram's standard
 * button and the icons of its bottom bar give way as well, without the frost.
 *
 * Phones set to show no animations get none of it.
 */
public final class Press {

    private static final int[] PRESSED = {android.R.attr.state_pressed, android.R.attr.state_enabled};
    private static final int[] ELSE = {};
    private static final long DOWN_MS = 90L;
    private static final long UP_MS = 460L;
    private static final TimeInterpolator GIVE = new DecelerateInterpolator(1.6f);
    private static final TimeInterpolator SPRING = Press::spring;

    /** How much narrower a pressed button gets, and the least and most of its size that leaves. */
    private static final float GIVE_DP = 9f;
    private static final float LEAST = 0.88f, MOST = 0.98f;

    private Press() {}

    /** Called by Instagram's standard button as it is pressed and let go. */
    public static void onPressed(View button, boolean pressed) {
        try {
            if (pressed && button.getStateListAnimator() == null) on(button);
        } catch (Throwable ignored) {
            // the button stays still
        }
    }

    /** Have a view give way while it is pressed. */
    static void on(View view) {
        StateListAnimator states = new StateListAnimator();
        states.addState(PRESSED, scale(view, true));
        states.addState(ELSE, scale(view, false));
        view.setStateListAnimator(states);
    }

    /** The icons of the bottom bar, each time it may have new ones. */
    static void onTabs(ViewGroup bar) {
        for (int i = 0; bar != null && i < bar.getChildCount(); i++) {
            View tab = bar.getChildAt(i);
            if (tab.getStateListAnimator() == null) on(tab);
        }
    }

    /** What a click does, along with the frost it lets go. */
    static void onClick(View view, View.OnClickListener action) {
        on(view);
        view.setOnClickListener(clicked -> {
            puff(clicked);
            action.onClick(clicked);
        });
    }

    /** Something that just came onto the page springs to its size. */
    static void pop(View view) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.setAlpha(0f);
        view.setScaleX(LEAST);
        view.setScaleY(LEAST);
        // Apart, since the spring goes past its end and nothing is more than opaque.
        view.animate().alpha(1f).setDuration(2 * DOWN_MS).setInterpolator(GIVE).start();
        scale(view, false).start();
    }

    // --- Movement ---------------------------------------------------------------------------

    /** Goes past its end once, by a tenth, and settles there. */
    static float spring(float time) {
        if (time <= 0f) return 0f;
        if (time >= 1f) return 1f;
        double fade = Math.exp(-8.2 * time);
        return (float) (1.0 - fade * (Math.cos(11.0 * time) + 8.2 / 11.0 * Math.sin(11.0 * time)));
    }

    /** Wide things give way by as many pixels as small ones, not by as large a part of them. */
    static float pressedScale(int width, float density) {
        if (width <= 0) return 1f;
        return Math.max(LEAST, Math.min(MOST, 1f - GIVE_DP * density / width));
    }

    /**
     * To the pressed size or back from wherever the view is by then. (An ObjectAnimator keeps
     * the start of its first run, and a quick tap would jump.)
     */
    private static Animator scale(View view, boolean pressed) {
        final float[] range = {1f, 1f};
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(pressed ? DOWN_MS : UP_MS);
        animator.setInterpolator(pressed ? GIVE : SPRING);
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animation) {
                range[0] = view.getScaleX();
                range[1] = pressed && ValueAnimator.areAnimatorsEnabled()
                        ? pressedScale(view.getWidth(), view.getResources().getDisplayMetrics().density) : 1f;
            }
        });
        animator.addUpdateListener(animation -> {
            // Nothing to do, as when the view is first shown: leave its size to others.
            if (range[0] == range[1]) return;
            float now = range[0] + (range[1] - range[0]) * (float) animation.getAnimatedValue();
            view.setScaleX(now);
            view.setScaleY(now);
        });
        return animator;
    }

    // --- Frost ------------------------------------------------------------------------------

    /** Let some frost rise off a view. It is drawn over the whole window, so nothing cuts it off. */
    static void puff(View view) {
        try {
            View root = view.getRootView();
            if (!ValueAnimator.areAnimatorsEnabled() || !Config.isFrostEnabled() || root == view
                    || view.getWidth() == 0 || !view.isShown()) return;
            int[] at = new int[2], base = new int[2];
            view.getLocationInWindow(at);
            root.getLocationInWindow(base);
            float density = view.getResources().getDisplayMetrics().density;
            Puff puff = new Puff(at[0] - base[0], at[1] - base[1], view.getWidth(), view.getHeight(), density);
            root.getOverlay().add(puff);
            ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(Puff.MS);
            animator.setInterpolator(null);
            animator.addUpdateListener(animation -> puff.show((float) animation.getAnimatedValue()));
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    root.getOverlay().remove(puff);
                }
            });
            animator.start();
        } catch (Throwable ignored) {
            // the click itself is what counts
        }
    }

    /** Glowing dust like that of {@link FrostParticles}, once, from the upper half of a button. */
    private static final class Puff extends Drawable {
        static final long MS = 700L;
        private static final int COUNT = 9;
        private static final float RISE_DP = 34f;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] x = new float[COUNT], y = new float[COUNT], drift = new float[COUNT],
                rise = new float[COUNT], size = new float[COUNT];
        private final int color = Settings.PRIMARY & 0x00FFFFFF;
        private float time;

        Puff(int left, int top, int width, int height, float density) {
            Random random = new Random();
            for (int i = 0; i < COUNT; i++) {
                // Spread evenly, then moved a little, so that they never all start in one place.
                x[i] = left + width * (i + 0.2f + 0.6f * random.nextFloat()) / COUNT;
                y[i] = top + height * (0.1f + 0.4f * random.nextFloat());
                drift[i] = (random.nextFloat() - 0.5f) * 16f * density;
                rise[i] = RISE_DP * density * (0.5f + 0.5f * random.nextFloat());
                size[i] = (0.8f + 1.2f * random.nextFloat()) * density;
            }
            int margin = (int) ((RISE_DP + 8f) * density);
            setBounds(new Rect(left - margin, top - margin, left + width + margin, top + height + margin));
        }

        void show(float next) {
            time = next;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            float way = 1f - (1f - time) * (1f - time);
            // In at once, out slowly.
            float alpha = Math.min(1f, time * 8f) * (1f - time);
            for (int i = 0; i < COUNT; i++) {
                float atX = x[i] + drift[i] * way, atY = y[i] - rise[i] * way;
                paint.setColor(color | (int) (alpha * 56f) << 24);
                canvas.drawCircle(atX, atY, size[i] * 2.4f, paint);
                paint.setColor(color | (int) (alpha * 230f) << 24);
                canvas.drawCircle(atX, atY, size[i], paint);
            }
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
