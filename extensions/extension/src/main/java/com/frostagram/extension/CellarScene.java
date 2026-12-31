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
import java.util.HashSet;
import java.util.List;

/**
 * What the Messages page shows where the quiet chats would be: a cold cellar ({@link CellarArt})
 * with jars for them. It fills what the chats left free: a whole room of it on an empty page, a
 * smaller one under a few chats. {@link CellarGlide} takes it from one to the other. No
 * names, no faces and no words: those are what the user put away. A tap on a jar has the
 * chat in it come out ({@link Jars}). Anywhere else it opens the day ({@link TodaySheet}), where
 * the quiet can be ended.
 *
 * Without Cold Cellar, or with the scene turned off, only the user's stickers are there ({@link Stickers}).
 */
final class CellarScene extends View {

    private static final int LOWEST_DP = 144, HIGHEST_DP = 540, STEP_DP = 12;
    private static final long FRAME_MS = 50L, COMES_MS = 420L, LEAVES_MS = 260L;

    private static WeakReference<CellarScene> sScene = new WeakReference<>(null);
    private static int sFrames;
    /** How far over its lower end a chat still goes. */
    private static final int EDGE_DP = 24;

    private boolean built = true;
    private CellarArt art;
    private CellarGlide glide;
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
        return new FrameLayout.LayoutParams(Settings.dp(context, Math.round(CellarArt.WIDE)), Settings.dp(context, LOWEST_DP),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    }

    /** Every layout pass comes by here, so only what changed is drawn or said again. */
    void update(int resting, boolean cellar) {
        String says = describe(cellar, resting, QuietChats.isEveryone() ? TodaySheet.focusText(getContext()) : null);
        if (!says.contentEquals(getContentDescription() == null ? "" : getContentDescription())) setContentDescription(says);
        if (cellar == built) return;
        turns();
        built = cellar;
        art = null;
        invalidate();
    }

    /** Somebody else is quiet now, or for longer. */
    void fill() {
        if (!built || art == null) return;
        List<Integer> there = art.jars();
        Jars.fill(there);
        art.lightUp(Jars.taken(there));
        invalidate();
    }

    /** What draws it while it moves. */
    void glideWith(CellarGlide glide) {
        this.glide = glide;
    }

    /** Something in it is about to be another. */
    private void turns() {
        if (glide != null && shown) glide.turn(art);
    }

    /** The stickers changed, or their pictures are there now. */
    static void redraw() {
        CellarScene scene = sScene.get();
        if (scene == null) return;
        scene.turns();
        scene.art = null;
        scene.invalidate();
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
            int height = vaultHeight(Math.round(room / getResources().getDisplayMetrics().density)), px = Settings.dp(getContext(), height);
            show = height > 0;
            if (show) place(top + (room - px) / 2, px);
        }
        if (show == shown) {
            if (!show && !calm) vanish();
            return;
        }
        shown = show;
        animate().cancel();
        if (show) {
            setVisibility(VISIBLE);
            animate().alpha(1f).setDuration(COMES_MS).start();
            invalidate();
        } else if (calm && ValueAnimator.areAnimatorsEnabled()) {
            animate().alpha(0f).setDuration(LEAVES_MS).withEndAction(this::vanish).start();
        } else {
            vanish();
        }
    }

    /** It belongs there now. Whoever sees it sees it go there. */
    private void place(int top, int high) {
        ViewGroup.LayoutParams lp = getLayoutParams();
        boolean other = lp.height != high;
        if (!other && getTranslationY() == top) return;
        if (glide != null && glide.canMove()) glide.head(getTranslationY(), lp.height, top, high);
        else if (glide != null) glide.stop();
        if (other) {
            lp.height = high;
            setLayoutParams(lp);
        }
        setTranslationY(top);
    }

    private void vanish() {
        if (getVisibility() == INVISIBLE) return;
        animate().cancel();
        setAlpha(0f);
        setVisibility(INVISIBLE);
        if (glide != null) glide.stop();
    }

    /** How tall the vault is with this much room for it, all in dp: 0 when it does not fit. */
    static int vaultHeight(int room) {
        // Some air above and below, and in steps, so that a list settling in does not have it
        // laid out again and again.
        int height = (room - 24) / STEP_DP * STEP_DP;
        return height < LOWEST_DP ? 0 : Math.min(height, HIGHEST_DP);
    }

    // --- Touches ------------------------------------------------------------------------

    /** Without the cellar only the stickers can be tapped, not what is empty around them. */
    private boolean isOn(MotionEvent event) {
        if (built || art == null) return built;
        float[] at = art.at(frame(), getX() + event.getX(), getY() + event.getY());
        return !art.under(at[0], at[1], 0f, one -> true).isEmpty();
    }

    /** The list under the drawing gets them too, so that it can still be pulled down here. */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        // On its way out it is nobody's.
        if (!shown && action == MotionEvent.ACTION_DOWN) return false;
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
        if (tapped && !open(event.getX(), event.getY())) performClick();
        return true;
    }

    /** Have the chat in the jar at this point come out, or go back into it. False if there is none. */
    private boolean open(float x, float y) {
        CellarArt art = built && !PageSheet.isOpen() ? art() : null;
        if (art == null) return false;
        // One of them may be a day old by now.
        fill();
        int jar = art.jarAt(frame(), getX() + x, getY() + y);
        String chat = jar == 0 ? null : Jars.in(jar);
        return chat != null && QuietChats.tap(chat);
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

    /** Whether it has the size it was last given. */
    boolean isSettled() {
        return getWidth() == getLayoutParams().width && getHeight() == getLayoutParams().height;
    }

    /** Where it is on the page for now. */
    private RectF frame() {
        return glide != null && glide.isDrawing() ? glide.frame() : new RectF(getX(), getY(), getX() + getWidth(), getY() + getHeight());
    }

    /** Whether the page has given it its place. */
    static boolean isInPlace() {
        CellarScene scene = sScene.get();
        return scene != null && scene.isSettled();
    }

    /** A chat goes into it now: what it still has to change, it does along with that. */
    static void go(long at) {
        CellarScene scene = sScene.get();
        if (scene != null && scene.glide != null) scene.glide.go(at);
    }

    /** Whether there is a cellar on the page. */
    static boolean isUp() {
        CellarScene scene = sScene.get();
        return scene != null && scene.shown && scene.built && scene.isAttachedToWindow();
    }

    /**
     * Where the jar of a chat is on the page for now, or the middle of the vault when it has none. The third is 1 for a
     * jar. Null as long as there is no cellar.
     *
     * @param goes whether it is on its way there: it gets a jar then if it has none
     */
    static float[] spot(String chat, boolean goes) {
        CellarScene scene = sScene.get();
        CellarArt art = isUp() ? scene.art() : null;
        if (art == null) return null;
        RectF frame = scene.frame(), room = new RectF();
        art.room(frame, room);
        int had = Jars.of(chat), jar = goes ? Jars.enter(chat, art.jars()) : had;
        if (jar != had) scene.fill();
        float[] at = art.jar(jar);
        // The lowest ones are out of sight in a low cellar.
        float x = room.left + room.width() * (at == null ? 0.5f : at[0]), y = room.top + room.height() * (at == null ? 0.8f : at[1]);
        return new float[]{x, Math.min(y, frame.bottom - Settings.dp(scene.getContext(), EDGE_DP)), at == null ? 0f : 1f};
    }

    /** For {@link DebugBridge}, which can take that light away: each jar's number and place on the screen, and whether somebody is in it. No names. */
    static String jars(boolean glow) {
        CellarScene scene = sScene.get();
        CellarArt art = isUp() ? scene.art() : null;
        if (art == null) return "none";
        art.lightUp(glow ? Jars.taken(art.jars()) : new HashSet<>());
        StringBuilder out = new StringBuilder();
        int[] at = new int[2];
        scene.getLocationOnScreen(at);
        RectF room = new RectF();
        art.room(new RectF(0f, 0f, scene.getWidth(), scene.getHeight()), room);
        List<Integer> there = art.jars();
        for (int jar : there) {
            float[] spot = art.jar(jar);
            out.append(jar).append(':').append(Math.round(at[0] + room.left + room.width() * spot[0])).append(',')
                    .append(Math.round(at[1] + room.top + room.height() * spot[1])).append(Jars.taken(there).contains(jar) ? " full; " : " empty; ");
        }
        return out.toString();
    }

    CellarArt art() {
        if (art == null) {
            Stickers.load(getContext(), CellarScene::redraw);
            art = new CellarArt(getResources().getDisplayMetrics().density, CellarArt.HIGH, Cellar.order(), null, built, Cellar.isLit(), PhoneMotion.sway());
            fill();
        }
        return art;
    }

    static float time(long at) {
        return (at % 3_600_000L) / 1000f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (glide != null && glide.isDrawing()) return;
        CellarArt art = art();
        if (art == null) return;
        // Stickers alone stand still.
        boolean moves = built && ValueAnimator.areAnimatorsEnabled();
        // Instagram keeps the page next to the screen while another one is there, and Android has it drawn all the same.
        away = moves && !MessagesPage.isOnScreen(this);
        if (moves && !away && art.sways()) PhoneMotion.keep(this);
        art.draw(canvas, moves ? time(getDrawingTime()) : 0f, getWidth(), getHeight());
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
