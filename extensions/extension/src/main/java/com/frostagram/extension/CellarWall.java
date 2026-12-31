package com.frostagram.extension;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The front page of the settings: alcoves in a cellar wall, three to a shelf. Each one is a page,
 * says how it is set, and is lit while something in it is on. All of it is drawn in code, in the
 * stone and wood of {@link CellarArt}.
 */
final class CellarWall {

    private static final int GAP_DP = 7;

    private CellarWall() {}

    /** A row of alcoves on a plank. */
    static void addShelf(Context context, LinearLayout wall, Alcove... alcoves) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.BOTTOM);
        row.setPadding(Settings.dp(context, 10), 0, Settings.dp(context, 10), 0);
        for (Alcove alcove : alcoves) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (row.getChildCount() > 0) lp.leftMargin = Settings.dp(context, GAP_DP);
            row.addView(alcove, lp);
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = Settings.dp(context, 8);
        wall.addView(row, rowLp);
        wall.addView(new Plank(context, wall.getChildCount()), Plank.size(context));
    }

    /** A view that is painted once, into a picture: the frost behind it has every frame drawn again. */
    private static Bitmap picture(View view, float density, java.util.function.Consumer<Canvas> painter) {
        Bitmap picture = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(picture);
        canvas.scale(density, density);
        painter.accept(canvas);
        return picture;
    }

    /** Chance that falls the same way every time, so that a stone stays where it was. */
    private static final class Chance {
        private int seed;

        Chance(int seed) {
            this.seed = seed;
        }

        float next() {
            seed = seed * 1103515245 + 12345 & 0x7fffffff;
            return seed / (float) 0x7fffffff;
        }

        float shake() {
            return (next() - 0.5f) * 1.1f;
        }
    }

    /**
     * An alcove as wide and as high as this: the dark of it, the light around a point in its middle,
     * and uneven stones around it, as bright as they are near the light.
     *
     * @param glow how far down that point is, @param lamp its colour, @param bright 0 for a lamp that is off
     */
    static void vault(Canvas canvas, float width, float bottom, float thick, float glow, float reach, int lamp, float bright, int seed) {
        float middle = width / 2f, high = (middle - thick) * 0.86f;
        Arch arch = new Arch(thick, width - thick, bottom, thick + high, high);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path path = new Path();
        canvas.save();
        arch.trace(path);
        canvas.clipPath(path);
        fill.setShader(new LinearGradient(0f, 0f, 0f, bottom, CellarArt.color(0, 0.5f), CellarArt.color(0, 0.22f), Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, bottom, fill);
        fill.setShader(new RadialGradient(middle, glow, reach, new int[]{CellarArt.color(lamp, 0.27f * bright),
                CellarArt.color(lamp, 0.11f * bright), CellarArt.color(lamp, 0f)}, new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, bottom, fill);
        canvas.restore();

        Chance chance = new Chance(seed);
        float end = arch.length();
        for (float at = 0f; at < end; ) {
            float next = Math.min(at + 9f + chance.next() * 9f, end);
            // No sliver at the foot.
            if (end - next < 5f) next = end;
            float a = at + 0.6f, b = next - 0.6f, span = b - a, near = chance.next() * 0.9f, far = thick - 1f - chance.next() * 1.8f;
            float[] stone = {a, near, a + span * 0.15f, near - 0.2f, a + span * 0.5f + chance.shake(), chance.shake() * 0.4f,
                    a + span * 0.85f, near - 0.2f, b, near, b, far / 2f, b + chance.shake() * 0.4f, far, a + span * 0.85f, far + 0.2f,
                    a + span * 0.5f + chance.shake(), far + 0.5f, a + span * 0.15f, far + 0.2f, a + chance.shake() * 0.4f, far, a, far / 2f};
            for (int i = 0; i < stone.length; i += 2) arch.along(stone, i, stone[i], stone[i + 1]);
            float[] ends = new float[4];
            arch.along(ends, 0, (a + b) / 2f, 0f);
            arch.along(ends, 2, (a + b) / 2f, thick);
            float light = (float) Math.exp(-Math.hypot(ends[0] - middle, ends[1] - glow) / (reach * 0.8f)) * (0.1f + 1.2f * bright);
            float own = 0.6f + chance.next() * 0.55f;
            fill.setShader(new LinearGradient(ends[0], ends[1], ends[2], ends[3],
                    CellarArt.color(CellarArt.lit(CellarArt.STONE, light, lamp), own * (0.12f + 0.38f * light)),
                    CellarArt.color(CellarArt.STONE, own * 0.07f), Shader.TileMode.CLAMP));
            Arch.blob(path, stone);
            canvas.drawPath(path, fill);
            at = next;
        }
    }

    // --- An alcove -----------------------------------------------------------------------

    static final class Alcove extends LinearLayout {

        private static final int TALL_DP = 128, ICON_DP = 30, ICON_TOP_DP = 30;
        private static final float STONE = 8f, REACH = 62f;

        private final Paint copy = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final float density;
        private final boolean lit;
        private final int seed;
        private Bitmap picture;

        /** @param icon the middle of the name of one of Instagram's own */
        Alcove(Context context, String icon, String name, String state, boolean lit, Runnable open) {
            super(context);
            this.lit = lit;
            seed = name.hashCode() & 0xFFFF;
            density = getResources().getDisplayMetrics().density;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            setMinimumHeight(Settings.dp(context, TALL_DP));
            int side = Settings.dp(context, STONE + 2f);
            setPadding(side, Settings.dp(context, ICON_TOP_DP), side, Settings.dp(context, 8));
            setWillNotDraw(false);

            ImageView glyph = new ImageView(context);
            Drawable drawing = Settings.igIcon(context, lit ? Settings.LAMP : Settings.UNLIT,
                    "instagram_" + icon + "_pano_outline_24", "instagram_" + icon + "_outline_24");
            glyph.setImageDrawable(drawing);
            addView(glyph, new LayoutParams(Settings.dp(context, ICON_DP), Settings.dp(context, ICON_DP)));

            TextView label = line(context, name, 19f, Settings.ON_SURFACE);
            label.setTypeface(Settings.typeface(context, Settings.BOLD));
            LayoutParams labelLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.topMargin = Settings.dp(context, 10);
            addView(label, labelLp);
            TextView how = line(context, state, 15f, Settings.ON_SURFACE_VARIANT);
            how.setTypeface(Settings.typeface(context, Settings.REGULAR));
            LayoutParams howLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            howLp.topMargin = -Settings.dp(context, 4);
            addView(how, howLp);

            setContentDescription(name + ", " + state);
            setFocusable(true);
            Press.onClick(this, v -> open.run());
        }

        private static TextView line(Context context, String text, float size, int color) {
            TextView view = new TextView(context);
            view.setText(text);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
            view.setTextColor(color);
            view.setSingleLine(true);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            return view;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            picture = null;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (picture == null) picture = CellarWall.picture(this, density, this::paint);
            canvas.drawBitmap(picture, 0f, 0f, copy);
        }

        private void paint(Canvas canvas) {
            CellarWall.vault(canvas, getWidth() / density, getHeight() / density, STONE, ICON_TOP_DP + ICON_DP / 2f, REACH,
                    Settings.LAMP & 0xFFFFFF, lit ? 1f : 0.16f, seed);
        }
    }

    // --- Wood ------------------------------------------------------------------------------

    /** A shelf with some ice under it. */
    static final class Plank extends View {

        private static final float THICK = 5f;
        private static final int TALL_DP = 15;

        private final Paint copy = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final int seed;
        private Bitmap picture;

        Plank(Context context, int seed) {
            super(context);
            this.seed = seed * 97 + 5;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        static LinearLayout.LayoutParams size(Context context) {
            return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, TALL_DP));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            picture = null;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (picture == null) picture = CellarWall.picture(this, getResources().getDisplayMetrics().density, this::paint);
            canvas.drawBitmap(picture, 0f, 0f, copy);
        }

        private void paint(Canvas canvas) {
            float width = getWidth() / getResources().getDisplayMetrics().density;
            Chance chance = new Chance(seed);
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            Path path = new Path();
            int steps = 14;
            for (int i = 0; i <= 2 * steps + 1; i++) {
                boolean over = i <= steps;
                float x = 1f + (width - 2f) * (over ? i : 2 * steps + 1 - i) / steps;
                float y = over ? 0.5f + chance.next() * 0.5f : THICK + chance.shake() * 0.5f;
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            path.close();
            fill.setShader(new LinearGradient(0f, 0.5f, 0f, THICK, new int[]{CellarArt.color(CellarArt.lit(CellarArt.WOOD, 0.5f), 0.4f),
                    CellarArt.color(CellarArt.WOOD, 0.18f), CellarArt.color(CellarArt.WOOD, 0.07f)}, new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawPath(path, fill);
            fill.setShader(null);
            fill.setColor(CellarArt.color(CellarArt.ICICLE, 0.24f));
            for (float x = 6f; x < width - 6f; x += 4f + chance.next() * 13f) {
                float wide = 0.8f + chance.next(), tall = 2f + chance.next() * chance.next() * 8f, from = THICK - 0.4f;
                path.rewind();
                path.moveTo(x - wide, from);
                path.quadTo(x - wide * 0.25f, from + tall * 0.4f, x, from + tall);
                path.quadTo(x + wide * 0.25f, from + tall * 0.4f, x + wide, from);
                path.close();
                canvas.drawPath(path, fill);
            }
        }
    }
}
