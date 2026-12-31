package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;

/**
 * What the Messages page shows where the quiet chats would be: a cold cellar ({@link CellarArt})
 * with a jar for each of them, as long as there is room on its shelves. It fills what the chats
 * left free: a whole room of it on an empty page, a small vault under a few chats. No
 * names, no faces and no words: those are what the user put away. A tap opens the day
 * ({@link TodaySheet}), where the quiet can be ended.
 *
 * Without Cold Cellar, or with the scene turned off, only the user's stickers are there ({@link Stickers}).
 */
final class CellarScene extends View {

    private static final int NARROW_DP = 264, WIDEST_DP = 384, LOWEST_DP = 144, HIGHEST_DP = 540, STEP_DP = 12;
    /** From this height on it gets wider. Lower ones stay clear of the buttons in the corner. */
    private static final int WIDER_FROM_DP = 380;
    /** More jars than ever fit. */
    private static final int MANY = 99;
    private static final long FRAME_MS = 50L;

    private static WeakReference<CellarScene> sScene = new WeakReference<>(null);
    private static int sFrames;

    private int jars;
    private boolean built = true;
    private CellarArt art;
    private CellarFade fade;
    private boolean shown;
    /** The page went off screen, and it stopped. */
    private boolean away;
    private boolean tap;
    private float downX, downY;

    CellarScene(Context context) {
        super(context);
        sScene = new WeakReference<>(this);
        setOnClickListener(v -> {
            if (getParent() instanceof ViewGroup && !PageSheet.isOpen()) {
                Press.puff(this);
                new TodaySheet(context).open((ViewGroup) getParent(), 0.5f);
            }
        });
        setAlpha(0f);
        setVisibility(INVISIBLE);
    }

    /** In the middle of the page. */
    FrameLayout.LayoutParams placement() {
        Context context = getContext();
        return new FrameLayout.LayoutParams(Settings.dp(context, NARROW_DP), Settings.dp(context, LOWEST_DP),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    }

    /** Every layout pass comes by here, so only what changed is drawn or said again. */
    void update(int resting, boolean cellar) {
        String says = describe(cellar, resting, QuietChats.isEveryone() ? TodaySheet.focusText(getContext()) : null);
        if (!says.contentEquals(getContentDescription() == null ? "" : getContentDescription())) setContentDescription(says);
        int next = Math.min(resting, MANY);
        if (next == jars && cellar == built) return;
        changes(false);
        jars = next;
        built = cellar;
        art = null;
        invalidate();
    }

    /** What draws it while it changes. */
    void fadeWith(CellarFade fade) {
        this.fade = fade;
    }

    /** It is about to look different, or to go. */
    private void changes(boolean goes) {
        if (fade != null && shown) fade.begin(art, goes);
    }

    /** The stickers changed, or their pictures are there now. */
    static void redraw() {
        CellarScene scene = sScene.get();
        if (scene == null) return;
        scene.changes(false);
        scene.art = null;
        scene.invalidate();
    }

    /** How wide and how high it is on the page, in dp, or null when there is none. */
    static int[] lastSize() {
        CellarScene scene = sScene.get();
        if (scene == null || !scene.shown || scene.getHeight() == 0) return null;
        float density = scene.getResources().getDisplayMetrics().density;
        return new int[]{Math.round(scene.getWidth() / density), Math.round(scene.getHeight() / density)};
    }

    /** What a screen reader says for the drawing, which has no words of its own. */
    static String describe(boolean cellar, int resting, String focus) {
        return (resting == 0 ? cellar ? "Cellar. " : "Stickers. " : resting == 1 ? "1 quiet chat. " : resting + " quiet chats. ") + (focus == null ? "" : focus + ". ") + "Open your day";
    }

    /**
     * Show it in the middle of the room between these two, as tall as that allows, or not at
     * all.
     *
     * @param calm whether the page rests, so that it can take its time to go
     */
    void showBetween(boolean show, int top, int bottom, boolean calm) {
        if (away && MessagesPage.isOnScreen(this)) {
            away = false;
            invalidate();
        }
        int room = bottom - top;
        show = show && getHeight() > 0;
        if (show) {
            int height = vaultHeight(Math.round(room / getResources().getDisplayMetrics().density));
            show = height > 0;
            int px = Settings.dp(getContext(), height);
            int wide = Math.min(Settings.dp(getContext(), vaultWidth(height)), ((View) getParent()).getWidth());
            ViewGroup.LayoutParams lp = getLayoutParams();
            if (show && (lp.height != px || lp.width != wide)) {
                if (isSettled()) changes(false);
                lp.height = px;
                lp.width = wide;
                setLayoutParams(lp);
            }
            // Where it will be once laid out at that height.
            if (show) setTranslationY(top + (room - px) / 2);
        }
        if (show == shown) {
            if (!show && !calm && fade != null) fade.stop();
            return;
        }
        if (!show) {
            if (calm) changes(true);
            else if (fade != null) fade.stop();
        }
        shown = show;
        animate().cancel();
        if (show) {
            setVisibility(VISIBLE);
            animate().alpha(1f).setDuration(420L).start();
            invalidate();
        } else {
            setAlpha(0f);
            setVisibility(INVISIBLE);
        }
    }

    /** How tall the vault is with this much room for it, all in dp: 0 when it does not fit. */
    static int vaultHeight(int room) {
        // Some air above and below, and in steps, so that a list settling in does not have it
        // laid out again and again.
        int height = (room - 24) / STEP_DP * STEP_DP;
        return height < LOWEST_DP ? 0 : Math.min(height, HIGHEST_DP);
    }

    /** How wide it is at that height, on a page that has room for it. */
    static int vaultWidth(int height) {
        return Math.min(WIDEST_DP, NARROW_DP + Math.max(0, height - WIDER_FROM_DP) * 6 / 5);
    }

    /** How many jars stand on each shelf with room for so many: they fill up evenly, from the top. */
    static int[] shelves(int resting, int... room) {
        int[] jars = new int[room.length];
        for (int left = resting; left > 0; left--) {
            int next = -1;
            for (int i = 0; i < room.length; i++) {
                if (jars[i] < room[i] && (next < 0 || jars[i] * room[next] < jars[next] * room[i])) next = i;
            }
            if (next < 0) break;
            jars[next]++;
        }
        return jars;
    }

    // --- Touches ------------------------------------------------------------------------

    /** Without the cellar only the stickers can be tapped, not what is empty around them. */
    private boolean isOn(MotionEvent event) {
        float density = getResources().getDisplayMetrics().density;
        return built || art != null && !art.under(event.getX() / density, event.getY() / density, 0f, one -> true).isEmpty();
    }

    /** The list under the drawing gets them too, so that it can still be pulled down here. */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            tap = true;
            downX = event.getRawX();
            downY = event.getRawY();
        } else if (action != MotionEvent.ACTION_UP) {
            int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            if (action != MotionEvent.ACTION_MOVE
                    || Math.hypot(event.getRawX() - downX, event.getRawY() - downY) > slop) tap = false;
        }
        boolean tapped = action == MotionEvent.ACTION_UP && tap
                && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout() && isOn(event);
        View under = MessagesPage.listPart();
        if (under != null) {
            MotionEvent passed = MotionEvent.obtain(event);
            // A tap is ours alone.
            if (tapped) passed.setAction(MotionEvent.ACTION_CANCEL);
            passed.offsetLocation(getX() - under.getX(), getY() - under.getY());
            under.dispatchTouchEvent(passed);
            passed.recycle();
        }
        if (tapped) performClick();
        return true;
    }

    // --- Drawing ------------------------------------------------------------------------

    /** The frost drew a frame: every third one moves the cellar along, so that it needs none of its own. */
    static void onFrostFrame() {
        CellarScene scene = sScene.get();
        if (scene != null && scene.built && ++sFrames % 3 == 0 && MessagesPage.isOnScreen(scene) && ValueAnimator.areAnimatorsEnabled()) scene.invalidate();
    }

    /** There are no more of those: from the next time it is drawn on it keeps its own time. */
    static void onFrostRest() {
        CellarScene scene = sScene.get();
        if (scene != null) scene.invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        art = null;
    }

    /** Whether it has the size it was last given. */
    boolean isSettled() {
        return getWidth() == getLayoutParams().width && getHeight() == getLayoutParams().height;
    }

    /** Where it is in another view of the page. */
    void place(RectF where, View other) {
        float left = getX() - other.getX(), top = getY() - other.getY();
        where.set(left, top, left + getWidth(), top + getHeight());
    }

    CellarArt art() {
        if (art == null && getWidth() > 0 && getHeight() > 0) {
            Stickers.load(getContext(), CellarScene::redraw);
            art = new CellarArt(getWidth(), getHeight(), getResources().getDisplayMetrics().density, jars, Cellar.order(), null, built, Cellar.isLit(),
                    PhoneMotion.sway());
        }
        return art;
    }

    static float time(long at) {
        return (at % 3_600_000L) / 1000f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (fade != null && fade.isDrawing()) return;
        CellarArt art = art();
        if (art == null) return;
        // Stickers alone stand still.
        boolean moves = built && ValueAnimator.areAnimatorsEnabled();
        // Instagram keeps the page next to the screen while another one is there, and Android has it drawn all the same.
        away = moves && !MessagesPage.isOnScreen(this);
        if (moves && !away && art.sways()) PhoneMotion.keep(this);
        art.draw(canvas, moves ? time(getDrawingTime()) : 0f);
        if (away) return;
        // While it swings it takes every frame there is.
        if (moves && art.sways() && !PhoneMotion.isCalm()) {
            postInvalidateOnAnimation();
            return;
        }
        // Without the frost it keeps its own time.
        if (moves && !Frost.isMoving()) postInvalidateDelayed(FRAME_MS);
    }
}
