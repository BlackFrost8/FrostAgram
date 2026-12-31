package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** The lantern over the settings. It burns while Cold Cellar is on. */
final class Lantern extends View {

    private static final float MIDDLE_DP = 76f, GLOW_DP = 76f, SIZE = 2.5f;
    /** Room for all of its light. */
    static final int HEIGHT_DP = 152;
    private static final long FRAME_MS = 50L;

    private final Paint glow = new Paint(), rope = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Art art;
    private ValueAnimator change;
    private float light;

    Lantern(Context context, boolean lit) {
        super(context);
        light = lit ? 1f : 0f;
        rope.setStyle(Paint.Style.STROKE);
        rope.setStrokeWidth(0.9f);
        repaint();
    }

    /** Take on the theme's colour. */
    void repaint() {
        art = new Art();
        int cyan = CellarArt.LIGHT;
        glow.setShader(new RadialGradient(0f, 0f, GLOW_DP, new int[]{CellarArt.color(cyan, 1f), CellarArt.color(cyan, 0.38f),
                CellarArt.color(cyan, 0.1f), CellarArt.color(cyan, 0f)}, new float[]{0f, 0.3f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        // It comes out of the dark.
        rope.setShader(new LinearGradient(0f, 0f, 0f, MIDDLE_DP / 2f, CellarArt.color(CellarArt.IRON, 0f),
                CellarArt.color(CellarArt.IRON, 0.42f), Shader.TileMode.CLAMP));
        invalidate();
    }

    void setLit(boolean lit) {
        if (change != null) change.cancel();
        change = ValueAnimator.ofFloat(light, lit ? 1f : 0f);
        change.setDuration(320L);
        change.setInterpolator(new DecelerateInterpolator());
        change.addUpdateListener(animator -> {
            light = (float) animator.getAnimatedValue();
            invalidate();
        });
        change.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        boolean moves = ValueAnimator.areAnimatorsEnabled();
        float now = moves ? SystemClock.uptimeMillis() % 3_600_000L / 1000f : 0f;
        float density = getResources().getDisplayMetrics().density;
        canvas.save();
        canvas.scale(density, density);
        canvas.translate(getWidth() / density / 2f, 0f);
        canvas.rotate((float) Math.sin(now * 0.7f) * 1.6f);
        canvas.drawLine(0f, 0f, 0f, MIDDLE_DP - 11.9f * SIZE, rope);
        canvas.translate(0f, MIDDLE_DP);
        glow.setAlpha(Math.round(255f * light * (0.34f + 0.04f * (float) Math.sin(now * 1.3f))));
        canvas.drawCircle(0f, 0f, GLOW_DP, glow);
        canvas.scale(SIZE, SIZE);
        art.paint(canvas, light);
        canvas.restore();
        if (moves) postInvalidateDelayed(FRAME_MS);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (change != null) change.cancel();
        super.onDetachedFromWindow();
    }

    /** The lantern itself, 12 wide and 18 high around its middle. The one in {@link CellarArt} is the same. */
    static final class Art {
        private final int glassy = Tint.of(0xC8EBF0), burning = Tint.of(Tone.LANTERN, 0xCDFFFF);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
                pane = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path roof = new Path(), glass = new Path(), flame = new Path();
        private final RectF foot = new RectF(-5.2f, 5.8f, 5.2f, 7.7f);

        Art() {
            int lamp = CellarArt.LIGHT;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(0.5f);
            line.setColor(CellarArt.color(CellarArt.IRON, 0.4f));
            roof.moveTo(-6f, -5.4f);
            roof.quadTo(-2.6f, -6.6f, -1.8f, -9f);
            roof.lineTo(1.8f, -9f);
            roof.quadTo(2.6f, -6.6f, 6f, -5.4f);
            roof.close();
            glass.moveTo(-4.4f, -5.2f);
            glass.quadTo(-5.8f, 1f, -4.2f, 6f);
            glass.lineTo(4.2f, 6f);
            glass.quadTo(5.8f, 1f, 4.4f, -5.2f);
            glass.close();
            trace(flame);
            pane.setShader(new LinearGradient(-5f, 0f, 5f, 0f, new int[]{CellarArt.color(glassy, 0.4f), CellarArt.color(lamp, 0.16f),
                    CellarArt.color(lamp, 0.16f), CellarArt.color(glassy, 0.4f)}, new float[]{0f, 0.25f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        }

        void paint(Canvas canvas, float light) {
            canvas.drawCircle(0f, -10.2f, 1.7f, line);
            fill.setColor(CellarArt.color(CellarArt.IRON, 0.5f));
            canvas.drawPath(roof, fill);
            canvas.drawRoundRect(foot, 0.8f, 0.8f, fill);
            pane.setAlpha(Math.round(255f * (0.45f + 0.55f * light)));
            canvas.drawPath(glass, pane);
            fill.setColor(CellarArt.color(burning, 0.95f * light));
            canvas.drawPath(flame, fill);
        }

        /** A flame, 7.4 high around its middle. */
        private static void trace(Path flame) {
            flame.moveTo(0f, -3.4f);
            flame.cubicTo(2.6f, 0.4f, 1.9f, 4f, 0f, 4f);
            flame.cubicTo(-1.9f, 4f, -2.6f, 0.4f, 0f, -3.4f);
        }
    }

    /** Its flame alone in the theme's colour, next to the word Theme. */
    static final class Flame extends Drawable {
        private static final int WIDTH_DP = 9, HEIGHT_DP = 16;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int width, height;

        Flame(Context context) {
            width = Settings.dp(context, WIDTH_DP);
            height = Settings.dp(context, HEIGHT_DP);
            paint.setColor(Settings.PRIMARY);
            Art.trace(path);
        }

        @Override
        public void draw(Canvas canvas) {
            float scale = getBounds().height() / 7.4f;
            canvas.save();
            canvas.translate(getBounds().exactCenterX(), getBounds().top + 3.4f * scale);
            canvas.scale(scale, scale);
            canvas.drawPath(path, paint);
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return width; }
        @Override public int getIntrinsicHeight() { return height; }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
