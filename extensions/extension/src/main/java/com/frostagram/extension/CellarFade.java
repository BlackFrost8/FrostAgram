package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Takes the cellar ({@link CellarScene}) from one shape to the next. When there is another chat or story, it has less
 * room, and is another drawing from one frame to the next. For a moment this draws both of them instead, each stretched to
 * a frame that goes from the old place to the new one, while the old one fades into the new one.
 *
 * It is as big as the page, since the old one may be larger than the new one, and takes no touches.
 */
final class CellarFade extends View {

    private static final long CHANGES_MS = 640L, LEAVES_MS = 260L;
    /** Up to here another change is taken on along the way. After that hardly anything is left of what was before. */
    private static final float ALONG = 0.7f;

    private final CellarScene scene;
    private final Paint adds = new Paint();
    /** Where what was before started from, where both are now, and where they go. */
    private final RectF from = new RectF(), now = new RectF(), to = new RectF();
    private CellarArt before;
    private float beforeWide, beforeHigh, beforeAlpha;
    /** When it started, or 0 as long as the new one has no size yet. */
    private long start;
    /** It only goes, and nothing comes instead. */
    private boolean leaves;
    /** The cellar changed once more on the way. */
    private boolean turned;

    CellarFade(Context context, CellarScene scene) {
        super(context);
        this.scene = scene;
        adds.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(INVISIBLE);
    }

    static FrameLayout.LayoutParams placement() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** Whether this draws the cellar for now. */
    boolean isDrawing() {
        return before != null && !leaves;
    }

    /** The scene is about to look different, or to go. This is how it is until then. */
    void begin(CellarArt art, boolean goes) {
        if (art == null || getWidth() == 0 || !isShownOnPage() || scene.getAlpha() == 0f || !ValueAnimator.areAnimatorsEnabled()) {
            if (goes) stop();
            return;
        }
        float alpha = scene.getAlpha();
        if (isDrawing() && !goes) {
            if (start == 0) return;
            if (progress() < ALONG) {
                turned = true;
                return;
            }
        }
        if (isDrawing() && start != 0) from.set(now);
        else scene.place(from, this);
        before = art;
        beforeWide = scene.getWidth();
        beforeHigh = scene.getHeight();
        beforeAlpha = alpha;
        leaves = goes;
        turned = false;
        start = goes ? SystemClock.uptimeMillis() : 0;
        setVisibility(VISIBLE);
        invalidate();
        scene.invalidate();
    }

    void stop() {
        if (before == null) return;
        before = null;
        setVisibility(INVISIBLE);
        scene.invalidate();
    }

    private boolean isShownOnPage() {
        return getParent() instanceof View && ((View) getParent()).isShown();
    }

    private float progress() {
        return start == 0 ? 0f : Math.min(1f, (SystemClock.uptimeMillis() - start) / (float) (leaves ? LEAVES_MS : CHANGES_MS));
    }

    /** Starts and ends gently. */
    static float ease(float at) {
        return at * at * (3f - 2f * at);
    }

    /** Where something has to have started to be here this far on its way there. */
    static float origin(float here, float there, float way) {
        return way >= 1f ? there : (here - there * way) / (1f - way);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (before == null) return;
        float time = CellarScene.time(getDrawingTime());
        if (leaves) {
            float left = 1f - ease(progress());
            if (left > 0f) {
                now.set(from);
                paint(canvas, before, beforeWide, beforeHigh, beforeAlpha * left, null, time);
                postInvalidateOnAnimation();
            } else {
                post(this::stop);
            }
            return;
        }
        // The new one is drawn as soon as the page has given it its place.
        CellarArt after = scene.isSettled() ? scene.art() : null;
        if (after != null && start == 0) start = SystemClock.uptimeMillis();
        float way = ease(progress());
        if (after != null) {
            scene.place(to, this);
            if (turned) {
                from.set(origin(now.left, to.left, way), origin(now.top, to.top, way), origin(now.right, to.right, way), origin(now.bottom, to.bottom, way));
                turned = false;
            }
            now.set(from.left + (to.left - from.left) * way, from.top + (to.top - from.top) * way,
                    from.right + (to.right - from.right) * way, from.bottom + (to.bottom - from.bottom) * way);
        } else if (start == 0) {
            now.set(from);
        }
        if (way >= 1f) {
            // This frame is the scene's already.
            paint(canvas, after, scene.getWidth(), scene.getHeight(), scene.getAlpha(), null, time);
            post(this::stop);
            return;
        }
        // So much of the one and the rest of the other: added up in a layer of their own, what both have in common stays as it is.
        canvas.saveLayer(now, null);
        paint(canvas, before, beforeWide, beforeHigh, beforeAlpha * (1f - way), null, time);
        if (after != null && way > 0f) paint(canvas, after, scene.getWidth(), scene.getHeight(), scene.getAlpha() * way, adds, time);
        canvas.restore();
        postInvalidateOnAnimation();
    }

    private void paint(Canvas canvas, CellarArt art, float wide, float high, float alpha, Paint how, float time) {
        Paint paint = how == null ? new Paint() : how;
        paint.setAlpha(Math.round(255f * Math.max(0f, Math.min(1f, alpha))));
        canvas.saveLayer(now, paint);
        canvas.clipRect(now);
        canvas.translate(now.left, now.top);
        canvas.scale(now.width() / wide, now.height() / high);
        if (art.sways()) PhoneMotion.keep(this);
        art.draw(canvas, time);
        canvas.restore();
    }
}
