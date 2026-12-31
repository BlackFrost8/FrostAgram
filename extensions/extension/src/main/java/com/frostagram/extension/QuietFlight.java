package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * A chat that goes quiet leaves the list for the cellar under it: its row gets smaller on the way down and ends in its
 * jar ({@link Jars}), or in the dark of the vault where there are none. One that is back with something new, or was let out by a
 * tap on its jar, comes up from there.
 *
 * The rows that go are caught as they are on the screen, before the list is built without them. When that happens while
 * the page is out of sight, in the chat itself or in the settings, they go once it is back. The room a row leaves is the
 * cellar's: {@link CellarGlide} waits for the row to go, and both are on their way at the same time and for as long. It lies over
 * the page like that, takes no touches and changes nothing about which chats are quiet: without a cellar in sight, or without
 * animations, they are gone at once as before.
 */
final class QuietFlight extends View {

    private static final long TAKES = CellarGlide.TAKES_MS, APART = 90L, FLASH = 700L;
    /** When the light it leaves is gone too. */
    private static final long OVER = TAKES - 150L + FLASH;
    /** For the page to be there after another one, how long to wait for the list, and for a cellar. */
    private static final long SETTLES = 60L, LEAVES = 400L, PATIENCE = 1500L, LOOKS = 150L;
    private static final int MOST = 6;
    private static final float SMALL = 0.14f, LIGHT_DP = 46f;

    /** A row on its way down. */
    private static final class Falling {
        final String chat;
        final Picture row;
        final float x, y, wide, high;
        /** Where the list ended with it. */
        final int end;
        /** Where to, and whether that is a jar. */
        float[] to;
        /** When it starts, or 0 as long as it waits. */
        long start;

        Falling(String chat, Picture row, float x, float y, float wide, float high, int end) {
            this.chat = chat;
            this.row = row;
            this.x = x;
            this.y = y;
            this.wide = wide;
            this.high = high;
            this.end = end;
        }
    }

    /** Those that go, the lowest first. */
    private static final List<Falling> FALLING = new ArrayList<>();
    /** The chat that is back, until its row is there. */
    private static String sBack;
    private static long sBackSince;
    /** How many rows the list had without it. */
    private static int sBackRows;
    /** What the inbox's list was last given, until it is read, and which of its rows is a chat's, by chat id. */
    private static volatile Object sUpdate;
    private static Map<String, Integer> sRows = new HashMap<>();
    private static Method sPosition;
    private static final String LIST = "androidx.recyclerview.widget.RecyclerView";

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Since when the page is free, and since when it has had no cellar. */
    private long ready, waits;
    /** Whether the first of those that wait is out of the list, and only drawn here. */
    private boolean bare;
    /** The row coming up, and the light it leaves. */
    private ValueAnimator rising;
    private float[] from;
    private float leaves = 1f;

    QuietFlight(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(INVISIBLE);
    }

    // --- What happened to the list ------------------------------------------------------------

    /**
     * The inbox's list is about to change, which may be noticed on any thread.
     *
     * @param gone the chats that were in it and rest now, in order
     * @param back one that rested and is in it now, or null
     */
    static void onList(List<String> gone, String back) {
        if (gone.isEmpty() && back == null || !ValueAnimator.areAnimatorsEnabled()) return;
        Runnable change = () -> {
            try {
                if (!gone.isEmpty()) take(gone);
                if (back != null) {
                    drop(back);
                    sBack = back;
                    sBackSince = SystemClock.uptimeMillis();
                    sBackRows = rows(MessagesPage.list());
                }
            } catch (Throwable ignored) {
                // the list changes at once
            }
        };
        // The rows are still there: the page only gets its new list after this.
        if (Looper.myLooper() == Looper.getMainLooper()) change.run();
        else new Handler(Looper.getMainLooper()).postAtFrontOfQueue(change);
    }

    private static void take(List<String> gone) {
        ViewGroup page = MessagesPage.page(), list = MessagesPage.list();
        if (page == null || list == null || MessagesPage.isSearching()) return;
        int end = MessagesPage.listEnd();
        for (int i = gone.size() - 1; i >= 0 && FALLING.size() < MOST; i--) {
            String chat = gone.get(i);
            View row = rowOf(list, chat);
            if (row == null) continue;
            drop(chat);
            // Not the pixels but what is drawn: pictures on the graphics chip can be in it.
            Picture picture = new Picture();
            row.draw(picture.beginRecording(row.getWidth(), row.getHeight()));
            picture.endRecording();
            FALLING.add(new Falling(chat, picture, list.getX() + row.getX() + row.getWidth() / 2f,
                    MessagesPage.topIn(row, page) + row.getHeight() / 2f, row.getWidth(), row.getHeight(), end));
        }
        if (FALLING.isEmpty()) return;
        // Not a frame without them.
        QuietFlight flight = MessagesPage.flight();
        if (flight != null) flight.update();
        MessagesPage.updateSoon();
    }

    /** Whether one is still where it was: the cellar does not move without it. */
    static boolean isWaiting() {
        for (Falling one : FALLING) if (one.start == 0) return true;
        return false;
    }

    private static void drop(String chat) {
        for (Iterator<Falling> all = FALLING.iterator(); all.hasNext(); ) if (all.next().chat.equals(chat)) all.remove();
    }

    /** How many rows there are to see. */
    private static int rows(ViewGroup list) {
        int rows = 0;
        View more = list == null ? null : MessagesPage.moreRow(list);
        for (int i = 0; list != null && i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row != more && row.getVisibility() == VISIBLE && row.getHeight() > 0) rows++;
        }
        return rows;
    }

    /** The row of a chat on the screen, or null. */
    private static View rowOf(ViewGroup list, String chat) {
        Integer at = chatRows().get(chat);
        for (int i = 0; at != null && i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row.getVisibility() == VISIBLE && row.getWidth() > 0 && row.getHeight() > 0 && positionOf(list, row) == at) return row;
        }
        return null;
    }

    /** Which row of its list a view is, or -1. What says so has another name in every version of Instagram, and is found by its kind. */
    private static int positionOf(ViewGroup list, View row) {
        try {
            for (Class<?> type = list.getClass(); sPosition == null && type != null; type = type.getSuperclass()) {
                if (!LIST.equals(type.getName())) continue;
                for (Method method : type.getDeclaredMethods()) {
                    Class<?>[] asks = method.getParameterTypes();
                    if (method.getReturnType() == int.class && asks.length == 1 && asks[0] == View.class && Modifier.isPublic(method.getModifiers())) sPosition = method;
                }
            }
            return sPosition == null ? -1 : (int) sPosition.invoke(list, row);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** The inbox's list is given this. Others may still take rows out or put some in, so it is read when it is needed. */
    static void onUpdate(Object update) {
        sUpdate = update;
    }

    private static Map<String, Integer> chatRows() {
        Object update = sUpdate;
        if (update == null) return sRows;
        sUpdate = null;
        Map<String, Integer> at = new HashMap<>();
        try {
            List<?> rows = (List<?>) Quoicouview.updateList(update).get(update);
            for (int i = 0; i < rows.size(); i++) {
                Object key = QuietChats.threadKey(rows.get(i));
                String chat = key == null ? null : QuietChats.idOf(key);
                if (chat != null && !at.containsKey(chat)) at.put(chat, i);
            }
        } catch (Throwable ignored) {
            // no chat is found on the screen then, and none moves
        }
        return sRows = at;
    }

    /** For {@link DebugBridge}: have the first chat on the screen come up, as if it had something new. */
    static void lift(ViewGroup list) {
        for (String chat : chatRows().keySet()) {
            if (rowOf(list, chat) == null) continue;
            onList(new ArrayList<>(), chat);
            return;
        }
    }

    /** For {@link DebugBridge}: how many chats have a row on the screen. */
    static String state(ViewGroup list) {
        int seen = 0;
        for (String chat : chatRows().keySet()) if (rowOf(list, chat) != null) seen++;
        return "children=" + list.getChildCount() + " chats=" + sRows.size() + " seen=" + seen + " falling=" + FALLING.size() + " cellar=" + CellarScene.isUp();
    }

    // --- On the page ---------------------------------------------------------------------------

    /** The page was put in order: whatever is on its way needs frames now. */
    void update() {
        if (FALLING.isEmpty() || getVisibility() == VISIBLE) return;
        ready = waits = 0;
        setVisibility(VISIBLE);
        invalidate();
    }

    /** There is no cellar to go to. */
    static void forget() {
        FALLING.clear();
        sBack = null;
    }

    /** Before a frame of the page: a chat that is back may have its row by now. It only comes up while somebody looks. */
    void place(ViewGroup list) {
        for (Falling one : FALLING) {
            if (one.start != 0) continue;
            // The list is without it from this frame on, so it has to be here in the same one.
            boolean free = isFree(one);
            if (free != bare) invalidate();
            bare = free;
            break;
        }
        if (sBack == null) return;
        String back = sBack;
        // Until the list on the screen is the new one, another chat is where this one will be.
        boolean there = rows(list) != sBackRows || SystemClock.uptimeMillis() - sBackSince > LEAVES;
        View row = hasWindowFocus() && there ? rowOf(list, back) : null;
        float[] spot = row == null ? null : CellarScene.spot(back, false);
        if (spot == null && SystemClock.uptimeMillis() - sBackSince <= PATIENCE) return;
        sBack = null;
        if (spot != null) rise(back, row, list, spot);
    }

    /** The cellar moves as well: where it is now, or where it was. */
    private float[] near(String chat, float[] last, boolean goes) {
        float[] now = CellarScene.spot(chat, goes);
        return now == null ? last : now;
    }

    /** The row itself comes up, so that it is the real one all the time. */
    private void rise(String chat, View row, ViewGroup list, float[] spot) {
        if (rising != null) rising.cancel();
        from = spot;
        ValueAnimator up = ValueAnimator.ofFloat(1f, 0f);
        rising = up;
        up.setDuration(TAKES);
        up.setInterpolator(null);
        up.addUpdateListener(now -> {
            leaves = 1f - (float) now.getAnimatedValue();
            // The list may have taken the row for something else by now.
            if (row.getParent() != list) up.cancel();
            else put(row, list, 1f - CellarGlide.ease(leaves), from = near(chat, from, false));
            invalidate();
        });
        up.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                reset(row);
                if (rising != up) return;
                rising = null;
                from = null;
                if (FALLING.isEmpty()) setVisibility(INVISIBLE);
            }
        });
        setVisibility(VISIBLE);
        put(row, list, 1f, spot);
        up.start();
    }

    /** A row this far down on its way, from 0 where it belongs to 1 in the cellar. */
    private void put(View row, ViewGroup list, float depth, float[] spot) {
        float x = list.getX() + row.getLeft() + row.getWidth() / 2f, y = MessagesPage.topIn(list, this) + row.getTop() + row.getHeight() / 2f;
        float scale = scale(depth);
        row.setTranslationX((spot[0] - x) * depth);
        row.setTranslationY((spot[1] - y) * fall(depth));
        row.setScaleX(scale);
        row.setScaleY(scale);
        row.setAlpha(seen(depth));
    }

    private static void reset(View row) {
        row.setTranslationX(0f);
        row.setTranslationY(0f);
        row.setScaleX(1f);
        row.setScaleY(1f);
        row.setAlpha(1f);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (rising != null) rising.cancel();
    }

    // --- The way ----------------------------------------------------------------------------------

    /** How far down it is after this time, from 0 to 1. */
    static float depth(long time) {
        return CellarGlide.ease(Math.max(0f, Math.min(1f, time / (float) TAKES)));
    }

    /** The same for its height: it falls, slowly at first. */
    static float fall(float depth) {
        return depth * (0.55f + 0.45f * depth);
    }

    static float scale(float depth) {
        return 1f - (1f - SMALL) * depth;
    }

    /** How much of it is to be seen: nothing once it is there. */
    static float seen(float depth) {
        return Math.max(0f, 1f - Math.max(0f, (depth - 0.86f) / 0.14f));
    }

    /** The light where it gets to. */
    static float flash(long time) {
        float way = (time - TAKES + 150L) / (float) FLASH;
        return way <= 0f || way >= 1f ? 0f : (float) Math.sin(Math.PI * way);
    }

    /** The page is free again: no moment is lost. */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!FALLING.isEmpty()) invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (from != null) flash(canvas, from, (float) Math.sin(Math.PI * Math.min(1f, leaves * 1.6f)));
        if (FALLING.isEmpty()) return;
        long now = getDrawingTime();
        if (!hasWindowFocus() || PageSheet.isOpen()) {
            // They wait until the page is free again. Those on their way are there by then. The page can be seen before that,
            // on the way back to it.
            ready = waits = 0;
            for (Falling one : FALLING) if (one.start == 0 && CellarScene.isUp()) rest(canvas, one);
            postInvalidateDelayed(LOOKS);
            return;
        }
        if (!CellarScene.isUp()) {
            // It may only just be coming.
            if (waits == 0) waits = now;
            if (now - waits < PATIENCE) postInvalidateOnAnimation();
            else post(() -> finish(true));
            return;
        }
        if (ready == 0) ready = now;
        boolean go = now - ready >= SETTLES && CellarScene.isInPlace() && (now - ready >= LEAVES || hasLeft()), busy = false;
        int next = 0;
        for (Falling one : FALLING) {
            if (one.start == 0 && go) one.start = now + APART * next++;
            if (one.start == 0) {
                rest(canvas, one);
                busy = true;
                continue;
            }
            float[] to = near(one.chat, one.to, true);
            // Nowhere yet: it stays.
            if (to == null) to = new float[]{one.x, one.y, 0f};
            one.to = to;
            long time = now - one.start;
            flash(canvas, one.to, flash(time));
            float depth = depth(time);
            if (depth < 1f) paint(canvas, one, depth);
            busy |= time < OVER;
        }
        if (next > 0) CellarScene.go(now);
        if (busy) postInvalidateOnAnimation();
        else post(() -> finish(false));
    }

    /** Whether the list is without those that wait. The cellar has its new size right after that. */
    private boolean hasLeft() {
        int end = MessagesPage.listEnd();
        for (Falling one : FALLING) if (one.start == 0 && end == one.end && !isFree(one)) return false;
        return true;
    }

    /** One that waits, where it was. As long as it is in the list as well, that is enough. */
    private void rest(Canvas canvas, Falling one) {
        if (isFree(one)) paint(canvas, one, 0f);
    }

    /** Another one may have been added since the last frame. */
    private void finish(boolean all) {
        long now = getDrawingTime();
        FALLING.removeIf(one -> all || one.start != 0 && now - one.start >= OVER);
        ready = waits = 0;
        if (!FALLING.isEmpty()) invalidate();
        else if (rising == null) setVisibility(INVISIBLE);
    }

    /** Whether no other row is in its place now, nor its own yet. */
    private boolean isFree(Falling one) {
        ViewGroup list = MessagesPage.list();
        View more = list == null ? null : MessagesPage.moreRow(list);
        for (int i = 0; list != null && i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            float under = one.y - MessagesPage.topIn(row, this);
            if (row != more && row.getVisibility() == VISIBLE && under >= 0f && under < row.getHeight()) return false;
        }
        return true;
    }

    private void paint(Canvas canvas, Falling one, float depth) {
        float scale = scale(depth), shows = seen(depth);
        if (shows <= 0f) return;
        canvas.save();
        canvas.translate(one.x, one.y);
        if (depth > 0f) canvas.translate((one.to[0] - one.x) * depth, (one.to[1] - one.y) * fall(depth));
        canvas.scale(scale, scale);
        canvas.translate(-one.wide / 2f, -one.high / 2f);
        if (shows < 1f) canvas.saveLayerAlpha(0f, 0f, one.wide, one.high, Math.round(255f * shows));
        canvas.drawPicture(one.row);
        if (shows < 1f) canvas.restore();
        canvas.restore();
    }

    private void flash(Canvas canvas, float[] at, float strength) {
        // Without a lantern the vault is dark.
        if (strength <= 0f || at[2] == 0f && !Cellar.isLit()) return;
        boolean jar = at[2] > 0f;
        int light = jar ? CellarArt.FULL : CellarArt.LIGHT;
        // With nothing there to glow it is only a shimmer on the wall.
        float reach = LIGHT_DP * (jar ? 1f : 2.2f) * getResources().getDisplayMetrics().density;
        if (!jar) strength *= 0.34f;
        paint.setShader(new RadialGradient(at[0], at[1], reach, new int[]{CellarArt.color(light, 0.62f), CellarArt.color(light, 0.16f),
                CellarArt.color(light, 0f)}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        paint.setAlpha(Math.round(255f * Math.min(1f, strength)));
        canvas.drawCircle(at[0], at[1], reach, paint);
    }
}
