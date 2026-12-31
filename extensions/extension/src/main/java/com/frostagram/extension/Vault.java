package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * The cellar on a page of the settings, as it is on the Messages page but smaller. What is in it can be
 * chosen, moved, resized and turned there, and stays behind whatever it is behind the whole time.
 */
final class Vault extends View {

    /** How high it is without one there to go by, and from where on that has both shelves. In dp. */
    private static final int HEIGHT_DP = 480, TALL_DP = 400, FINGER_DP = 22;

    private final Predicate<Item> which;
    private final boolean loose, moves;
    private final float part;
    private final Runnable onChange;
    private final int wide, high;
    private final Paint marks = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int slop;
    private CellarArt art;
    private Item chosen;
    /** The one that is being changed, which is drawn anew each time. */
    private Item held;

    private boolean moving, touched, again, pinching, rested;
    private List<Item> under = Collections.emptyList();
    private float downX, downY, offX, offY, span, angle, sizeBefore, turnBefore;

    /**
     * @param which what can be chosen in it
     * @param loose whether each jar and barrel is one by itself, also if it was FrostAgram that put them up
     * @param moves whether the chosen one can be moved
     * @param part how big it is, next to the one on the Messages page
     * @param onChange another one is chosen, or something about it is different now
     */
    Vault(Context context, Predicate<Item> which, boolean loose, boolean moves, float part, Runnable onChange) {
        super(context);
        this.which = which;
        this.loose = loose;
        this.moves = moves;
        this.part = part;
        this.onChange = onChange;
        int[] real = CellarScene.lastSize();
        high = real != null && real[1] >= TALL_DP ? real[1] : HEIGHT_DP;
        wide = real != null && real[1] >= TALL_DP ? real[0] : CellarScene.vaultWidth(HEIGHT_DP);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        marks.setStyle(Paint.Style.STROKE);
        marks.setStrokeCap(Paint.Cap.ROUND);
        marks.setStrokeWidth(1.2f);
        marks.setColor(Settings.PRIMARY & 0xFFFFFF | 0xB0000000);
        setClickable(true);
        setFocusable(true);
        describe();
    }

    Item chosen() {
        return chosen;
    }

    void choose(Item one) {
        chosen = one;
        describe();
        invalidate();
        onChange.run();
    }

    /** Something in it was changed: keep that, and show it. */
    void keep() {
        if (loose) {
            CellarArt now = art();
            if (now != null) for (Thing one : new ArrayList<>(Cellar.things())) now.settle(one);
            Cellar.changed();
        } else {
            Cellar.save();
        }
        redraw();
        onChange.run();
    }

    void redraw() {
        art = null;
        describe();
        invalidate();
    }

    /** What it is called on the pages. */
    static String nameOf(Item one) {
        return one instanceof Thing ? Thing.name(((Thing) one).kind) : "Sticker " + (Stickers.all().indexOf(one) + 1);
    }

    private void describe() {
        int all = Stickers.all().size();
        setContentDescription(chosen == null ? (isBuilt() ? "Cellar, " : "Messages, ") + all + (all == 1 ? " sticker" : " stickers")
                : nameOf(chosen) + (chosen instanceof Sticker ? " of " + all : ""));
    }

    /** Whether there is a cellar, or only stickers, as on the Messages page. */
    private boolean isBuilt() {
        return loose || Config.isCellarShown();
    }

    /** From now on it is drawn by itself. */
    void hold() {
        if (chosen == null || held == chosen) return;
        held = chosen;
        art = null;
        invalidate();
    }

    void drop() {
        if (held == null) return;
        held = null;
        keep();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        // Moved until the page was left.
        drop();
        if (loose) Cellar.forget();
    }

    /** For a screen reader or keys: the next one. */
    @Override
    public boolean performClick() {
        super.performClick();
        List<Item> all = Cellar.order();
        all.removeIf(one -> !which.test(one) || !isBuilt() && one instanceof Thing);
        if (!all.isEmpty()) choose(all.get((all.indexOf(chosen) + 1) % all.size()));
        return true;
    }

    // --- Touches ----------------------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (art() == null) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) drop();
            return true;
        }
        float scale = scale(), x = (event.getX() - left()) / scale, y = event.getY() / scale;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                moving = pinching = false;
                under = art.under(x, y, FINGER_DP, which);
                touched = !under.isEmpty();
                again = under.contains(chosen);
                if (!moves || !touched) return true;
                getParent().requestDisallowInterceptTouchEvent(true);
                if (!again) choose(under.get(0));
                grab(x, y);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (!moves || chosen == null || event.getPointerCount() != 2) return true;
                getParent().requestDisallowInterceptTouchEvent(true);
                pinching = moving = touched = true;
                pinch(event);
                hold();
                return true;
            case MotionEvent.ACTION_MOVE:
                boolean far = Math.hypot(event.getX() - downX, event.getY() - downY) > slop;
                if (!moves) {
                    moving |= far;
                    return true;
                }
                if (!touched || chosen == null) return true;
                if (pinching) {
                    if (event.getPointerCount() < 2) return true;
                    if (rested) pinch(event);
                    chosen.resize(sizeBefore * span(event) / span);
                    chosen.turnTo(turnBefore + angle(event) - angle);
                } else {
                    if (!moving && !far) return true;
                    if (!moving) hold();
                    moving = true;
                    if (art() != null && art.move(chosen, x + offX, y + offY)) {
                        // It went into a barrel or out of one, and may be of another size there.
                        art = null;
                        grab(x, y);
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                // Two others may be left of three: they go on from how it is now.
                rested = event.getPointerCount() > 2;
                if (!pinching || event.getPointerCount() != 2) return true;
                pinching = false;
                // The finger that stays goes on moving it.
                int stays = 1 - event.getActionIndex();
                grab((event.getX(stays) - left()) / scale, event.getY(stays) / scale);
                return true;
            case MotionEvent.ACTION_UP:
                if (!moving) tapped();
                drop();
                return true;
            default:
                drop();
                return true;
        }
    }

    /** A second tap on the same place gets to what is behind it, and one beside everything to nothing. */
    private void tapped() {
        if (!touched) {
            if (chosen != null) choose(null);
        } else if (again && under.size() > 1) {
            choose(under.get((under.indexOf(chosen) + 1) % under.size()));
        } else if (!moves && !again) {
            choose(under.get(0));
        }
    }

    /** From here on these two fingers resize and turn it. */
    private void pinch(MotionEvent event) {
        rested = false;
        span = Math.max(slop, span(event));
        angle = angle(event);
        sizeBefore = chosen.size;
        turnBefore = chosen.turn;
    }

    private void grab(float x, float y) {
        float[] spot = art() == null ? null : art.pose(chosen);
        offX = spot == null ? 0f : spot[0] - x;
        offY = spot == null ? 0f : spot[1] - y;
    }

    private static float span(MotionEvent event) {
        return (float) Math.hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0));
    }

    private static float angle(MotionEvent event) {
        return (float) Math.toDegrees(Math.atan2(event.getY(1) - event.getY(0), event.getX(1) - event.getX(0)));
    }

    // --- Drawing -------------------------------------------------------------------------------

    /** Pixels for each of the cellar's own dp. */
    private float scale() {
        return getHeight() / (float) high;
    }

    private float left() {
        return (getWidth() - wide * scale()) / 2f;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        float scale = Math.min(getResources().getDisplayMetrics().density * part, width / (float) wide);
        setMeasuredDimension(width, Math.round(high * scale));
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        art = null;
    }

    /** The cellar as it is now, or null before the page is laid out. */
    CellarArt art() {
        if (art != null || getWidth() == 0 || getHeight() == 0) return art;
        art = paint();
        if (loose && !Cellar.isLoose()) {
            Cellar.loosen(art.things());
            if (chosen != null) chosen = Cellar.same(chosen);
            art = paint();
        }
        return art;
    }

    private CellarArt paint() {
        float scale = scale();
        return new CellarArt(Math.round(wide * scale), getHeight(), scale, QuietChats.awayCount(), Cellar.order(), held, isBuilt(), Cellar.isLit());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (art == null) {
            Stickers.load(getContext(), this::redraw);
            if (art() == null) return;
            // What can be done with the chosen one depends on what is around it.
            if (held == null) post(onChange);
        }
        boolean alive = ValueAnimator.areAnimatorsEnabled();
        float scale = scale();
        canvas.save();
        canvas.translate(left(), 0f);
        art.draw(canvas, alive ? (getDrawingTime() % 3_600_000L) / 1000f : 0f);
        canvas.scale(scale, scale);
        float[] spot = chosen == null ? null : art.pose(chosen);
        if (spot != null) {
            float halfWide = spot[2] / 2f + 4f, halfHigh = spot[3] / 2f + 4f, corner = Math.min(9f, Math.min(halfWide, halfHigh) / 2f);
            canvas.translate(spot[0], spot[1]);
            canvas.rotate(spot[4]);
            StickerCrop.corners(canvas, -halfWide, -halfHigh, halfWide, halfHigh, corner, corner, marks);
        }
        canvas.restore();
        if (alive) postInvalidateDelayed(50L);
    }
}
