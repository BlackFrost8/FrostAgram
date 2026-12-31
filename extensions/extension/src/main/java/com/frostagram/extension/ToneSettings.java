package com.frostagram.extension;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * The pages behind Advanced on the Theme page: every element that can have a colour of its own
 * ({@link Tone}), and for each of them the same picker as the theme has.
 */
final class ToneSettings {

    /** How far down the list was, for the way back to it. */
    private static int sAt;

    private ToneSettings() {}

    static void open(Settings.Pages pages, int direction) {
        pages.open("Advanced", direction, () -> ThemeSettings.open(pages, -1), (context, column) -> build(context, column, pages));
        int at = direction < 0 ? sAt : 0;
        if (at > 0) pages.scroll.post(() -> pages.scroll.scrollTo(0, at));
    }

    private static void build(Context context, LinearLayout column, Settings.Pages pages) {
        for (Tone.Place place : Tone.Place.values()) {
            LinearLayout group = Settings.addSection(context, column, place.label);
            for (Tone tone : Tone.values()) {
                if (tone.place != place) continue;
                LinearLayout row = Settings.makeRow(context, group, tone.label, null);
                ThemeSettings.Spot spot = new ThemeSettings.Spot(context, Tint.color(tone));
                // With a ring around it, like the colour that is picked.
                if (Tint.own(tone) != 0) spot.follow(spot.color);
                spot.onlyShows();
                row.addView(spot, new LinearLayout.LayoutParams(Settings.dp(context, 48), Settings.dp(context, 44)));
                row.setOnClickListener(v -> pick(pages, tone));
            }
            Settings.sealGroup(context, group);
            // The last one there, and nothing rises.
            if (place == Tone.Place.BEHIND && !Config.isFrostEnabled()) Settings.greyOut(group.getChildAt(group.getChildCount() - 1));
        }
        if (!Tint.hasOwn()) return;
        Button reset = Settings.plainButton(context, "Reset all", Settings.ON_SURFACE_VARIANT, 18f);
        reset.setOnClickListener(v -> Settings.showConfirm(context, "Reset all colors?", "Everything goes back to the theme.",
                "Reset", Settings.PRIMARY, Settings.ON_PRIMARY, () -> {
                    Tint.reset();
                    pages.recolor.run();
                    open(pages, 1);
                }));
        column.addView(reset, middle(context));
    }

    private static LinearLayout.LayoutParams middle(Context context) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Settings.dp(context, 14);
        return lp;
    }

    private static void pick(Settings.Pages pages, Tone tone) {
        sAt = pages.scroll.getScrollY();
        pages.open(tone.label, 1, () -> open(pages, -1), (context, column) -> {
            pages.part();
            Sample sample = new Sample(context, tone);
            column.addView(sample, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, sample.isCellar ? Sample.VAULT_DP : 104)));
            Button back = Settings.plainButton(context, tone.follows ? "Same as the theme" : "Same as Instagram",
                    Settings.ON_SURFACE_VARIANT, 18f);
            ThemeSettings picker = new ThemeSettings(context, column, new Own(tone, sample, back), pages.recolor, 0);
            back.setOnClickListener(v -> {
                Tint.show(tone, 0);
                Tint.save();
                picker.follow(true);
                pages.recolor.run();
            });
            column.addView(back, middle(context));
        });
    }

    /** The colour of one element, for the picker. */
    private static final class Own implements ThemeSettings.Subject {
        private final Tone tone;
        private final Sample sample;
        private final Button back;

        Own(Tone tone, Sample sample, Button back) {
            this.tone = tone;
            this.sample = sample;
            this.back = back;
        }

        @Override public int color() { return Tint.color(tone); }
        @Override public int fit(int color) { return tone.fit(color); }
        @Override public double least() { return tone.range.least; }
        @Override public double most() { return tone.range.most; }
        @Override public void show(int color, boolean all) { Tint.show(tone, tone.fit(color)); }
        @Override public boolean hasGreys() { return true; }

        @Override
        public void repaint() {
            sample.repaint();
            Settings.setAvailable(back, Tint.own(tone) != 0);
        }
    }

    /** What the element looks like: a small cellar, a word, a line, or only the colour. */
    private static final class Sample extends View {
        static final int VAULT_DP = 216;
        private static final int JARS = 6;
        private static final String WORD = "Frost";

        final boolean isCellar;
        private final Tone tone;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private CellarArt art;

        Sample(Context context, Tone tone) {
            super(context);
            this.tone = tone;
            // Without a sticker there is nothing to see in that one.
            isCellar = tone.place == Tone.Place.CELLAR && (tone != Tone.STICKERS || Stickers.any());
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void repaint() {
            art = null;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density;
            if (isCellar) {
                int wide = Settings.dp(getContext(), CellarScene.vaultWidth(VAULT_DP));
                if (art == null) {
                    if (tone == Tone.STICKERS) Stickers.load(getContext(), this::repaint);
                    art = new CellarArt(wide, getHeight(), density, JARS,
                            tone == Tone.STICKERS ? Cellar.order() : Cellar.automatic(), null,
                            tone != Tone.STICKERS || Config.isCellarShown(), tone != Tone.STICKERS || Cellar.isLit());
                }
                canvas.translate((getWidth() - wide) / 2f, 0f);
                art.draw(canvas, 1f);
                return;
            }
            int color = Tint.color(tone);
            canvas.scale(density, density);
            canvas.translate(getWidth() / density / 2f, getHeight() / density / 2f);
            paint.setShader(null);
            switch (tone) {
                case BUTTON: case BADGE: case SHEET: case FIELD: case TAB: case PANEL: case BUBBLES:
                    paint.setColor(color);
                    canvas.drawRoundRect(-62f, -25f, 62f, 25f, 12f, 12f, paint);
                    word(canvas, 0xFFF8F9F9);
                    return;
                case LINK: case TEXT: case SECOND: case RED: case TITLE: case WORDS: case SMALL:
                    word(canvas, color);
                    return;
                case LINE: case TRAY: case RULE:
                    paint.setColor(color);
                    canvas.drawRect(-110f, -0.75f, 110f, 0.75f, paint);
                    return;
                default:
                    paint.setColor(0xFF000000);
                    paint.setShader(new RadialGradient(0f, 0f, 50f, new int[]{color & 0xFFFFFF | 0x66000000, color & 0xFFFFFF},
                            new float[]{0.3f, 1f}, Shader.TileMode.CLAMP));
                    canvas.drawCircle(0f, 0f, 50f, paint);
                    paint.setShader(null);
                    paint.setColor(color);
                    canvas.drawCircle(0f, 0f, 24f, paint);
                    if (Shade.luminance(color) >= 0.03) return;
                    // Or it could not be told from the page.
                    paint.setColor(Settings.OUTLINE_VARIANT);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1f);
                    canvas.drawCircle(0f, 0f, 24f, paint);
                    paint.setStyle(Paint.Style.FILL);
            }
        }

        private void word(Canvas canvas, int color) {
            paint.setColor(color);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(24f);
            paint.setTypeface(Settings.typeface(getContext(), Settings.MEDIUM));
            canvas.drawText(WORD, 0f, 8f, paint);
        }
    }
}
