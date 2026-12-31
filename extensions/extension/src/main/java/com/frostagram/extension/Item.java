package com.frostagram.extension;

/**
 * Something in the cellar that can be picked up: a {@link Sticker}, or a {@link Thing} such as a jar.
 * Where it is does not depend on how big the cellar is, which is up to {@link CellarArt}.
 */
abstract class Item {

    /** The two shelves of a tall cellar and its ground, from its top at 0 to that at 1; and the one of a low cellar. */
    static final float UPPER = 0.47f, LOWER = 0.735f, ONLY = 0.63f;
    /** How far out they can be moved: a little beyond the vault, and in front of it. */
    static final float WIDEST = 1.15f, NEAREST = 1.3f;
    /** The same in a barrel: to both sides of its mouth, and from right under its rim to its bottom. */
    static final float SIDE = 0.8f, SHALLOW = 0.06f, DEEP = 0.95f;
    /** In front of everything there is. */
    static final int FRONT = 1 << 20;

    /**
     * Its middle from the vault's at 0 to a side of it at 1 or -1, and its foot from the vault's top at 0 to the
     * ground at 1. In a barrel: from the middle of that to a side of its mouth, and from its rim to its bottom.
     */
    float x, y;
    /** How high it is, next to things such as a jar at 21. */
    float size;
    /** How high it was before it had to fit into a barrel, or 0. */
    float before;
    float turn;
    boolean mirrored;
    /** The number of the barrel it is in, or 0. */
    int in;
    /** Its place among all of them, from the back to the front ({@link Cellar#order}). */
    int layer = FRONT;

    abstract float lowest();

    abstract float highest();

    void moveTo(float x, float y) {
        this.x = limit(x, -WIDEST, WIDEST);
        this.y = limit(y, 0.05f, NEAREST);
        // It stands on whatever is right under it.
        for (float ground : new float[]{UPPER, LOWER, 1f}) if (Math.abs(this.y - ground) < 0.018f) this.y = ground;
    }

    /** The same in the barrel it is in. */
    void moveIn(float x, float y) {
        this.x = limit(x, -SIDE, SIDE);
        this.y = limit(y, SHALLOW, DEEP);
    }

    void resize(float size) {
        this.size = limit(size, lowest(), highest());
        before = 0f;
    }

    void turnTo(float turn) {
        turn = ((turn + 180f) % 360f + 360f) % 360f - 180f;
        // Nearly upright is upright.
        this.turn = Math.abs(turn) < 2.5f ? 0f : turn;
    }

    /** Where its foot is in this vault. A low one has one shelf, with what was on both. */
    float level(boolean tall) {
        if (tall) return y;
        if (y <= UPPER) return y / UPPER * ONLY;
        if (y <= LOWER) return ONLY;
        // It has no floor to stand on in front of it either.
        return Math.min(1f, ONLY + (y - LOWER) / (1f - LOWER) * (1f - ONLY));
    }

    static float limit(float value, float least, float most) {
        return value >= least ? Math.min(value, most) : least;
    }
}
