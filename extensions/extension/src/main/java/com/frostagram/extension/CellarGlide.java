package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Moves the cellar ({@link CellarScene}) to where it belongs when another chat or story leaves it less room, or more. It is
 * the same drawing at any size, so this draws it at every one in between, a little further in each frame. When it has to go
 * somewhere else on the way there it turns towards that from where it is, as fast as it is by then.
 *
 * When a chat goes into the cellar ({@link QuietFlight}) it waits for that, and both move as one. Only what is in the cellar
 * can fade, as a new sticker does, and only in its place.
 *
 * It is as big as the page, since the cellar may be larger on the way than in the end, and takes no touches.
 */
final class CellarGlide extends View {

    /** As long as a chat takes to go down or to come up. */
    static final long TAKES_MS = 780L;
    /** How long it takes at least once it has to go somewhere else, and for something in it to be another. */
    private static final long LEAST_MS = 450L, TURNS_MS = 420L, LOOKS_MS = 150L;
    /** Up to here another change of what is in it is taken on along the way. */
    private static final float ALONG = 0.7f;

    private final CellarScene scene;
    private final Paint adds = new Paint();
    private final RectF frame = new RectF();
    /** Its upper end and its height: where they started from and how fast they were, where they are now, and where they go. */
    private final float[] from = new float[2], pace = new float[2], now = new float[2], to = new float[2];
    private boolean moves;
    /** When it started, or 0 as long as it waits, for how long, and the last frame. */
    private long start, takes, last;
    /** What it looked like, and since when it is another, or 0 until that is seen. */
    private CellarArt before;
    private long turned;

    CellarGlide(Context context, CellarScene scene) {
        super(context);
        this.scene = scene;
        adds.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(INVISIBLE);
    }

    static FrameLayout.LayoutParams placement() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** Whether this draws the cellar for now: as long as it is there, or there would be two of it. */
    boolean isDrawing() {
        return getVisibility() == VISIBLE;
    }

    /** Whether somebody could see it move. */
    boolean canMove() {
        return getWidth() > 0 && scene.getAlpha() > 0f && getParent() instanceof View && ((View) getParent()).isShown() && ValueAnimator.areAnimatorsEnabled();
    }

    /** It is here, unless it is on its way already, and belongs there now. */
    void head(float top, float high, float nextTop, float nextHigh) {
        if (!moves) {
            moves = true;
            start = 0;
            takes = TAKES_MS;
            from[0] = now[0] = top;
            from[1] = now[1] = high;
            pace[0] = pace[1] = 0f;
        } else if (start != 0) {
            float at = part();
            long rest = Math.max(LEAST_MS, start + takes - last);
            for (int i = 0; i < 2; i++) {
                pace[i] = pace(from[i], to[i], pace[i], at) * rest / takes;
                from[i] = now[i];
            }
            start = last;
            takes = rest;
        }
        to[0] = nextTop;
        to[1] = nextHigh;
        show();
    }

    /** Something in it is about to be another. This is how it looks until then. */
    void turn(CellarArt was) {
        if (was == null || !canMove() || before != null && (turned == 0 || last - turned < ALONG * TURNS_MS)) return;
        if (!moves) {
            to[0] = now[0] = scene.getTranslationY();
            to[1] = now[1] = scene.getLayoutParams().height;
        }
        before = was;
        turned = 0;
        show();
    }

    private void show() {
        setVisibility(VISIBLE);
        invalidate();
        scene.invalidate();
    }

    /** It is where it belongs, at once. */
    void stop() {
        if (!isDrawing()) return;
        moves = false;
        before = null;
        setVisibility(INVISIBLE);
        scene.invalidate();
    }

    /** From here on the scene draws it, unless it has to move again. */
    private void rest() {
        if (before == null && !(moves && (start == 0 || part() < 1f))) stop();
    }

    /** A chat goes now, and this with it. */
    void go(long at) {
        if (!moves || start != 0) return;
        start = last = at;
        invalidate();
    }

    /** Where it is for now, on the page. */
    RectF frame() {
        frame.set(scene.getX(), now[0], scene.getX() + scene.getWidth(), now[0] + now[1]);
        return frame;
    }

    /** How much of its time was over in the last frame, from 0 to 1. */
    private float part() {
        return start == 0 ? 0f : Math.max(0f, Math.min(1f, (last - start) / (float) takes));
    }

    // --- The way --------------------------------------------------------------------------------

    /** Starts and ends gently. */
    static float ease(float at) {
        return at * at * (3f - 2f * at);
    }

    /**
     * Where something is on its way after this part of its time, from 0 to 1. It always ends gently.
     *
     * @param pace how fast it was at the start: how far it would have come in all of its time like that
     */
    static float glide(float from, float to, float pace, float at) {
        return from + (to - from) * ease(at) + pace * at * (1f - at) * (1f - at);
    }

    /** How fast it is by then. */
    static float pace(float from, float to, float pace, float at) {
        return (to - from) * 6f * at * (1f - at) + pace * (1f - at) * (1f - 3f * at);
    }

    // --- A frame --------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        CellarArt art = isDrawing() ? scene.art() : null;
        if (art == null) return;
        // By the time of the frame: whatever else moves in it goes by that as well.
        last = getDrawingTime();
        boolean waits = moves && start == 0 && QuietFlight.isWaiting();
        if (moves && start == 0 && !waits) start = last;
        float at = part();
        for (int i = 0; moves && i < 2; i++) now[i] = glide(from[i], to[i], pace[i], at);

        if (before != null && turned == 0) turned = last;
        float share = before == null ? 1f : ease(Math.min(1f, (last - turned) / (float) TURNS_MS)), alpha = scene.getAlpha();
        if (share < 1f) {
            // So much of the one and the rest of the other: added up in a layer of their own, what both have in common stays as it is.
            canvas.saveLayer(frame(), null);
            paint(canvas, before, alpha * (1f - share), null);
            paint(canvas, art, alpha * share, adds);
            canvas.restore();
        } else {
            before = null;
            paint(canvas, art, alpha, null);
        }
        // Until the scene is there as well.
        if (before == null && (!moves || at >= 1f) && scene.isSettled()) post(this::rest);
        // While something is in front of the page a chat can take its time.
        else if (waits && !hasWindowFocus()) postInvalidateDelayed(LOOKS_MS);
        else postInvalidateOnAnimation();
    }

    private void paint(Canvas canvas, CellarArt art, float alpha, Paint how) {
        if (alpha <= 0f) return;
        if (art.sways()) PhoneMotion.keep(this);
        RectF frame = frame();
        int saved = canvas.save();
        if (how != null) {
            how.setAlpha(Math.round(255f * alpha));
            canvas.saveLayer(frame, how);
        } else if (alpha < 1f) {
            canvas.saveLayerAlpha(frame, Math.round(255f * alpha));
        }
        canvas.translate(frame.left, frame.top);
        art.draw(canvas, CellarScene.time(last), frame.width(), frame.height());
        canvas.restoreToCount(saved);
    }
}
