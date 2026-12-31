package com.frostagram.extension;

import java.util.Random;

/**
 * Glowing dust that rises slowly: the movement behind {@link Frost}, in
 * density-independent pixels. Each particle sways, flickers, and returns from the bottom
 * once it left the area. It always rises, whatever the phone says about animations.
 */
final class FrostParticles {

    /** The accent, on its way through {@link Tint}. */
    static final int COLOR = 0xFF00FFFF;
    /** Most particles at once, and one per this many square pixels. */
    static final int MAX = 90;
    static final float AREA = 9000f;
    private static final float MIN_SIZE = 0.3f, MAX_SIZE = 2f;
    /** Upward speed and most sideways speed, per frame at 60 frames a second. */
    private static final float MIN_RISE = 0.05f, MAX_RISE = 0.33f, SWAY = 0.09f;
    private static final float MIN_ALPHA = 0.2f, MAX_ALPHA = 0.8f;
    private static final float MIN_FLICKER = 0.006f, MAX_FLICKER = 0.026f;
    /** How far out of the area a particle goes before it returns. */
    private static final float MARGIN = 10f;
    private static final float FRAME_MS = 1000f / 60f;
    /** Longest step in frames, so that nothing jumps after a pause. */
    private static final float MAX_STEP = 3f;

    private final Random random;
    private final float width, height;

    final int count;
    final float[] x, y, r;
    private final float[] vx, vy, alpha, phase, flicker;

    FrostParticles(float width, float height, Random random) {
        this.width = width;
        this.height = height;
        this.random = random;
        count = Math.round(Math.min(MAX, width * height / AREA));
        x = new float[count];
        y = new float[count];
        r = new float[count];
        vx = new float[count];
        vy = new float[count];
        alpha = new float[count];
        phase = new float[count];
        flicker = new float[count];
        for (int i = 0; i < count; i++) spawn(i, between(0f, height));
    }

    /** The step for the time since the last frame: the same speed at 60 and 120 Hz. */
    static float step(float elapsedMs) {
        return Math.max(0f, Math.min(elapsedMs / FRAME_MS, MAX_STEP));
    }

    void move(float step) {
        for (int i = 0; i < count; i++) {
            x[i] += vx[i] * step;
            y[i] += vy[i] * step;
            phase[i] += flicker[i] * step;
            if (y[i] < -MARGIN || x[i] < -MARGIN || x[i] > width + MARGIN) spawn(i, height + MARGIN);
        }
    }

    /** How strongly a particle shows now, 0 to 1. */
    float alpha(int i) {
        return alpha[i] * (0.55f + 0.45f * (float) Math.sin(phase[i]));
    }

    private void spawn(int i, float atY) {
        x[i] = between(0f, width);
        y[i] = atY;
        r[i] = between(MIN_SIZE, MAX_SIZE);
        vx[i] = between(-SWAY, SWAY);
        vy[i] = -between(MIN_RISE, MAX_RISE);
        alpha[i] = between(MIN_ALPHA, MAX_ALPHA);
        phase[i] = between(0f, (float) (Math.PI * 2));
        flicker[i] = between(MIN_FLICKER, MAX_FLICKER);
    }

    private float between(float from, float to) {
        return from + random.nextFloat() * (to - from);
    }
}
