package com.frostagram.extension;

/**
 * How the lantern and what is in the jars move with the phone ({@link PhoneMotion}). Each of them is something that
 * swings: gravity and the way the phone is moved or turned pull it to where it would hang, and it goes past that a few times
 * before it stays there. Angles are in degrees, and to the right of straight down.
 */
final class Sway {

    /** Jars next to each other are not in step. */
    static final int KINDS = 3;
    private static final float GRAVITY = 9.81f;
    /** How long it takes, in seconds, until a pull counts as the way the phone is held and no longer as a push. */
    private static final float SETTLES = 0.35f;
    /** Held farther from upright than this, things hang less and less that way: somebody on their side holds it so all the time. */
    private static final float LEANS = 50f, LIES = 80f;
    /** What it adds that the phone turns, for each radian a second: like a page, and like a wheel. */
    private static final float LIKE_PAGE = 7f, LIKE_WHEEL = 5f;
    /** Liquid is lighter on its feet than a lantern, and gets less of a push for that. */
    private static final float LIQUID = 0.6f;
    /** They come close to this and no farther. */
    private static final float LANTERN_MOST = 42f, LIQUID_MOST = 40f;
    private static final float STEP = 1f / 120f, LONGEST = 0.1f;
    /** What cannot be told from rest, and what cannot be told from the last frame. */
    private static final float NEAR = 0.5f, SLOW = 2.5f, SAME = 0.1f;

    /** How strongly a push counts: 1 is as it would be. */
    float strength = 1f;

    private final Swing lantern = new Swing(0.62f, 0.07f);
    private final Swing[] liquids = {new Swing(1.55f, 0.12f), new Swing(1.8f, 0.13f), new Swing(1.4f, 0.11f)};
    private final Swing[] waves = {new Swing(2.5f, 0.1f), new Swing(2.9f, 0.11f), new Swing(2.3f, 0.09f)};
    private boolean known;
    private float heldX, heldY = GRAVITY, heldZ, pushX, pushY, turnX, turnY, turnZ;
    private long last;
    private float drawnLantern, drawnLiquid, drawnWave;

    /** Something that is pulled to a place and swings around it. */
    static final class Swing {
        private final float pace, loss;
        float at, speed;

        /** @param often how many times a second it swings, @param loss how much of that it loses, 1 for all at once */
        Swing(float often, float loss) {
            pace = 2f * (float) Math.PI * often;
            this.loss = loss;
        }

        void step(float to, float time) {
            speed += (pace * pace * (to - at) - 2f * loss * pace * speed) * time;
            at += speed * time;
        }

        boolean rests(float to, float part) {
            return Math.abs(to - at) < NEAR * part && Math.abs(speed) < SLOW * part;
        }
    }

    // --- What the phone feels -------------------------------------------------------------------------

    /** What pulls at it, as an accelerometer has it: held upright, all of it is y. */
    void felt(float x, float y, float z, float seconds) {
        if (!known) {
            heldX = x;
            heldY = y;
            heldZ = z;
            known = true;
        }
        float part = 1f - (float) Math.exp(-Math.max(0f, seconds) / SETTLES);
        heldX += (x - heldX) * part;
        heldY += (y - heldY) * part;
        heldZ += (z - heldZ) * part;
        pushX = x - heldX;
        pushY = y - heldY;
    }

    /** How fast it turns around each of its sides, in radians a second. */
    void turned(float x, float y, float z) {
        turnX = x;
        turnY = y;
        turnZ = z;
    }

    /** Nobody listens to the phone any more. */
    void still() {
        pushX = pushY = turnX = turnY = turnZ = 0f;
        last = 0;
    }

    /** A push by hand, to see how strong it is. */
    void nudge() {
        lantern.speed += 60f * strength;
        for (Swing one : liquids) one.speed += 160f * strength;
        for (Swing one : waves) one.speed += 6f * strength;
    }

    // --- What that does -------------------------------------------------------------------------------

    /** Where things hang while it is held like this. */
    private float lean() {
        float tilt = (float) Math.toDegrees(Math.atan2(-heldX, Math.hypot(heldY, heldZ)));
        float lies = Math.max(0f, Math.min(1f, (Math.abs(tilt) - LEANS) / (LIES - LEANS)));
        return tilt * (1f - lies * lies * (3f - 2f * lies)) * Math.min(1f, strength);
    }

    private float push() {
        return strength * ((float) Math.toDegrees(Math.atan2(-pushX, GRAVITY)) + LIKE_PAGE * turnY - LIKE_WHEEL * turnZ);
    }

    private float bounce() {
        return strength * (pushY / GRAVITY * 1.4f + turnX * 0.25f);
    }

    /** Let everything move on to this time, in milliseconds. */
    void go(long now) {
        float time = last == 0 ? 0f : Math.min(LONGEST, (now - last) / 1000f);
        last = now;
        if (time <= 0f) return;
        int steps = (int) Math.ceil(time / STEP);
        float lean = lean(), push = push(), bounce = bounce();
        for (int i = 0; i < steps; i++) {
            lantern.step(lean + push, time / steps);
            for (Swing one : liquids) one.step(lean + push * LIQUID, time / steps);
            for (Swing one : waves) one.step(bounce, time / steps);
        }
    }

    /** Whether nothing moves that could be seen. */
    boolean isCalm() {
        float lean = lean();
        boolean calm = lantern.rests(lean, 1f);
        for (Swing one : liquids) calm &= one.rests(lean, 1f);
        for (Swing one : waves) calm &= one.rests(0f, 0.05f);
        return calm;
    }

    /** This is how it was drawn last. */
    void drawn() {
        drawnLantern = lantern.at;
        drawnLiquid = liquids[0].at;
        drawnWave = waves[0].at;
    }

    boolean hasMoved() {
        return Math.abs(lantern.at - drawnLantern) > SAME || Math.abs(liquids[0].at - drawnLiquid) > SAME || Math.abs(waves[0].at - drawnWave) > SAME / 5f;
    }

    /** How far to the right the lantern hangs. */
    float lantern() {
        return most(lantern.at, LANTERN_MOST);
    }

    /** How much higher what is in a jar stands on its right side. */
    float liquid(int kind) {
        return most(liquids[kind % KINDS].at, LIQUID_MOST);
    }

    /** How much its surface is bent, from -1 to 1. */
    float wave(int kind) {
        return most(waves[kind % KINDS].at, 1f);
    }

    /** As it is while it is little, and never more than that. */
    static float most(float value, float limit) {
        return limit * (float) Math.tanh(value / limit);
    }
}
