package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;

import java.util.List;

/** The page on which the cellar learns to move with the phone, and how strongly ({@link PhoneMotion}). The cellar on it shows it. */
final class MotionSettings {

    private static final int HEIGHT_DP = 336;

    private MotionSettings() {}

    static void open(Settings.Pages pages) {
        pages.open("Movement", 1, () -> Settings.openMessages(pages, -1), MotionSettings::build);
    }

    private static void build(Context context, LinearLayout column) {
        Preview preview = new Preview(context);
        column.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, HEIGHT_DP)));

        LinearLayout group = Settings.addGroup(context, column), strength = new LinearLayout(context);
        Settings.addSwitch(context, group, "Move with your phone", ValueAnimator.areAnimatorsEnabled() ? null : "Needs animations, which are off in Android",
                "Move with your phone", PhoneMotion.isEnabled(), on -> {
                    PhoneMotion.enable(on);
                    preview.redraw();
                    allow(strength, on);
                });
        Settings.sealGroup(context, group);

        strength.setOrientation(LinearLayout.VERTICAL);
        column.addView(strength);
        SeekBar bar = ThemeSettings.bar(context, strength, "Strength", PhoneMotion.STRENGTHS);
        ((ThemeSettings.Track) bar.getProgressDrawable()).show(new int[]{Settings.OUTLINE_VARIANT, Settings.OUTLINE_VARIANT});
        ((ThemeSettings.Knob) bar.getThumb()).show(Settings.PRIMARY);
        bar.setProgress(PhoneMotion.strength());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean held;

            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                PhoneMotion.setStrength(progress, !held);
                if (!held) PhoneMotion.nudge();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                held = true;
            }

            /** Shows how strong that is, also with the phone on a table. */
            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                held = false;
                PhoneMotion.setStrength(bar.getProgress(), true);
                PhoneMotion.nudge();
            }
        });
        allow(strength, PhoneMotion.isEnabled());
    }

    private static void allow(LinearLayout strength, boolean on) {
        Settings.setAvailable(strength, on);
        // It is no row that could be tapped.
        strength.setClickable(false);
    }

    /** The user's cellar, or as long as no jar is in that, FrostAgram's own. */
    private static final class Preview extends View {
        private static final int JARS = 9;
        private static final long FRAME_MS = 50L;

        private CellarArt art;

        Preview(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void redraw() {
            art = null;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            art = null;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int wide = Math.min(getWidth(), Settings.dp(getContext(), CellarScene.vaultWidth(HEIGHT_DP)));
            if (art == null) {
                boolean jars = false;
                for (Thing one : Cellar.things()) jars |= !one.isBarrel();
                List<Item> order = jars ? Cellar.order() : Cellar.automatic();
                if (jars) Stickers.load(getContext(), this::redraw);
                art = new CellarArt(wide, getHeight(), getResources().getDisplayMetrics().density, JARS, order, null, true, Cellar.isLit(), PhoneMotion.sway());
            }
            if (art.sways()) PhoneMotion.keep(this);
            canvas.translate((getWidth() - wide) / 2f, 0f);
            boolean moves = ValueAnimator.areAnimatorsEnabled();
            art.draw(canvas, moves ? CellarScene.time(SystemClock.uptimeMillis()) : 0f);
            if (!moves) return;
            if (art.sways() && !PhoneMotion.isCalm()) postInvalidateOnAnimation();
            else postInvalidateDelayed(FRAME_MS);
        }
    }
}
