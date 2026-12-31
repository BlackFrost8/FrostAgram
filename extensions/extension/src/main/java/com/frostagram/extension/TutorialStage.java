package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The picture over the words of the {@link Tutorial}. From the second page on it is a cellar, always FrostAgram's own
 * arrangement: its lantern burns once Cold Cellar is on, a chat comes down into one of its jars and out again, and it
 * takes on the colour that is picked.
 */
final class TutorialStage extends View {

    static final int COLD = 1, QUIET = 2;
    /** Room for the chat over the cellar. */
    private static final int STRIP_DP = 60, LOWEST_DP = 144, HIGHEST_DP = 540;
    private static final long FRAME_MS = 50L, CHANGES_MS = 420L, COLORS_MS = 280L;
    /** How much there is to see of a cellar without a light. */
    private static final float DARK = 0.5f;

    // What becomes of the chat, in milliseconds: it is there, goes down, rests, has a message, comes up, is there, leaves.
    static final long WAITS = 500, THERE = 450, DOWN = 1300, TAKES = 900, MESSAGE = 4300, UP = 4900, LEAVES = 7600, ROUND = 8100;

    private final Paint adds = new Paint(), paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path round = new Path();
    /** The light around the jar and what is behind the face, in the colour of now. */
    private Shader light, skin;
    /** The jar the chat rests in, and where it stands, in dp of the cellar. */
    private List<Item> order;
    private int chosen;
    private float jarX, jarY;
    /** The cellar without its light, with nobody in a jar, and with the chat in its own. Made when they are needed. */
    private CellarArt dark, less, all;
    /** What it was in the colour before. */
    private CellarArt before;
    private long recolored;

    private float at;
    private int page;
    private long opened, last;
    private float lit, wantsLit, jar;

    TutorialStage(Context context) {
        super(context);
        adds.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Heading for that page. */
    void open(int next) {
        if (next == QUIET || page == 0 && next == COLD) opened = SystemClock.uptimeMillis();
        // It shows that it moves, also with the phone on a table.
        if (page == 0 && next == COLD) PhoneMotion.nudge();
        page = next;
        invalidate();
    }

    /** That far between the pages. */
    void turnTo(float now) {
        at = now;
        invalidate();
    }

    void setLit(boolean on) {
        wantsLit = on ? 1f : 0f;
        if (at == 0f) lit = wantsLit;
        invalidate();
    }

    void recolor() {
        before = jar > 0.5f ? all : less;
        recolored = SystemClock.uptimeMillis();
        dark = less = all = null;
        light = skin = null;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        order = null;
        dark = less = all = before = null;
    }

    // --- When what happens ------------------------------------------------------------------

    /** 0 before a moment, 1 this long after it, and gently in between. */
    static float eased(long time, long from, long takes) {
        float way = Math.max(0f, Math.min(1f, (time - from) / (float) takes));
        return CellarGlide.ease(way);
    }

    /** How far down the chat is, from 0 over the cellar to 1 in the jar. */
    static float depth(long time) {
        return eased(time, DOWN, TAKES) - eased(time, UP, TAKES);
    }

    /** Whether it is in the jar. */
    static boolean isIn(long time) {
        return time >= DOWN + TAKES * 3 / 4 && time < UP + TAKES / 8;
    }

    /** How much of the chat is to be seen: nothing of it while it is in the jar. */
    static float seen(long time) {
        float in = Math.max(0f, (depth(time) - 0.72f) / 0.28f);
        return eased(time, 0, THERE) * (1f - eased(time, LEAVES, ROUND - LEAVES)) * (1f - in);
    }

    /** The light around the jar: once as the chat gets there, and twice for a message. */
    static float flash(long time) {
        return bump(time, DOWN + TAKES - 150, 700) + bump(time, MESSAGE, 260) + bump(time, MESSAGE + 280, 420);
    }

    private static float bump(long time, long from, long takes) {
        float way = (time - from) / (float) takes;
        return way <= 0f || way >= 1f ? 0f : (float) Math.sin(Math.PI * way);
    }

    // --- A frame ----------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float passed = last == 0 || now - last > 200 ? 16f : now - last;
        last = now;
        float shows = Math.max(0f, Math.min(1f, at));
        if (shows == 0f) return;

        float density = getResources().getDisplayMetrics().density;
        int room = Math.round(getHeight() / density) - STRIP_DP, high = Math.min(HIGHEST_DP, room);
        if (high < LOWEST_DP) return;
        int height = Settings.dp(getContext(), high), width = Math.min(getWidth(), Settings.dp(getContext(), Math.round(CellarArt.WIDE)));
        if (order == null) arrange(width, height, density);

        boolean moves = ValueAnimator.areAnimatorsEnabled();
        // Without animations the chat is over the cellar and stays there.
        long time = page != QUIET ? -1 : moves ? now - opened - WAITS : DOWN;
        if (time >= 0 && moves) time %= ROUND;
        float step = moves ? passed / CHANGES_MS : 1f;
        lit = towards(lit, wantsLit, step);
        jar = towards(jar, page == QUIET && isIn(time) ? 1f : 0f, step);

        // Only the page about Cold Cellar is dark without it.
        float dim = (1f - lit) * Math.max(0f, 1f - Math.abs(at - COLD));
        if (at < COLD) dim = 1f - lit;
        float old = before == null ? 0f : 1f - Math.min(1f, (now - recolored) / (float) COLORS_MS);
        if (old == 0f) before = null;

        int left = (getWidth() - width) / 2, top = getHeight() - height;
        float seconds = moves ? CellarScene.time(now) : 0f;
        canvas.save();
        canvas.translate(left, top);
        canvas.saveLayerAlpha(0f, 0f, width, height, Math.round(255f * shows * (1f - (1f - DARK) * dim)));
        if (old > 0f) paint(canvas, before, old, width, height, seconds);
        if (dim > 0f) paint(canvas, dark == null ? dark = make(width, height, density, false, false) : dark, dim * (1f - old), width, height, seconds);
        float light = (1f - dim) * (1f - old);
        if (light * (1f - jar) > 0f) paint(canvas, less == null ? less = make(width, height, density, true, false) : less, light * (1f - jar), width, height, seconds);
        if (light * jar > 0f) paint(canvas, all == null ? all = make(width, height, density, true, true) : all, light * jar, width, height, seconds);
        canvas.restore();
        canvas.restore();

        float quiet = Math.max(0f, 1f - Math.abs(at - QUIET));
        if (quiet > 0f && time >= 0) {
            canvas.save();
            canvas.scale(density, density);
            chat(canvas, time, quiet, getWidth() / density / 2f, STRIP_DP / 2f, left / density + jarX, top / density + jarY);
            canvas.restore();
        }

        if (!moves) return;
        CellarArt shown = jar > 0.5f ? all : less;
        boolean sways = shown != null && shown.sways() || dark != null && dark.sways();
        if (sways) PhoneMotion.keep(this);
        boolean busy = page == QUIET || at != page || lit != wantsLit || jar % 1f != 0f || before != null || sways && !PhoneMotion.isCalm();
        if (busy) postInvalidateOnAnimation();
        else postInvalidateDelayed(FRAME_MS);
    }

    private static float towards(float from, float to, float step) {
        return from < to ? Math.min(to, from + step) : Math.max(to, from - step);
    }

    /** One of the cellars that are added up to what is seen, by its share. */
    private void paint(Canvas canvas, CellarArt art, float share, int width, int height, float seconds) {
        if (share <= 0f) return;
        if (share >= 1f) {
            art.draw(canvas, seconds, width, height);
            return;
        }
        adds.setAlpha(Math.round(255f * share));
        canvas.saveLayer(0f, 0f, width, height, adds);
        art.draw(canvas, seconds, width, height);
        canvas.restore();
    }

    private CellarArt make(int width, int height, float density, boolean lit, boolean full) {
        CellarArt art = new CellarArt(density, height / density, order, null, true, lit, PhoneMotion.sway());
        art.lightUp(full ? Collections.singleton(chosen) : Collections.emptySet());
        return art;
    }

    /** The jars as things of their own, so that they stay the same ones, and the one for the chat: that closest to the middle. */
    private void arrange(int width, int height, float density) {
        CellarArt drawn = new CellarArt(density, height / density, Cellar.automatic(), null, true, true);
        order = new ArrayList<>(drawn.things());
        RectF room = new RectF();
        drawn.room(new RectF(0f, 0f, width, height), room);
        float closest = Float.MAX_VALUE;
        for (int jar : drawn.jars()) {
            float[] at = drawn.jar(jar);
            float x = room.left + room.width() * at[0], y = room.top + room.height() * at[1], far = (float) Math.hypot(x - width / 2f, y - height * 0.6f);
            if (far >= closest) continue;
            closest = far;
            chosen = jar;
            jarX = x / density;
            jarY = y / density;
        }
    }

    // --- The chat ----------------------------------------------------------------------------------

    /** Somebody, a name and a message, without any words. It gets smaller on the way into the jar. */
    private void chat(Canvas canvas, long time, float shows, float fromX, float fromY, float toX, float toY) {
        float flash = flash(time) * shows;
        if (flash > 0f) {
            canvas.save();
            canvas.translate(toX, toY);
            canvas.scale(46f, 46f);
            if (light == null) light = new RadialGradient(0f, 0f, 1f, new int[]{CellarArt.color(CellarArt.LIGHT, 0.62f),
                    CellarArt.color(CellarArt.LIGHT, 0.16f), CellarArt.color(CellarArt.LIGHT, 0f)}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
            paint.setColor(0xFF000000);
            paint.setShader(light);
            paint.setAlpha(Math.round(255f * Math.min(1f, flash)));
            canvas.drawCircle(0f, 0f, 1f, paint);
            canvas.restore();
        }
        float seen = seen(time) * shows;
        if (seen <= 0f) return;
        float depth = depth(time), scale = 1f - 0.86f * depth;
        boolean fresh = time >= UP;
        canvas.save();
        // Down in an arc: first to the side, then into it.
        canvas.translate(fromX + (toX - fromX) * depth, fromY + (toY - fromY) * depth * (0.55f + 0.45f * depth));
        canvas.scale(scale, scale);

        if (skin == null) skin = new LinearGradient(0f, -22f, 0f, 22f, Tint.of(0xFF5F7B84), Tint.of(0xFF22343A), Shader.TileMode.CLAMP);
        paint.setColor(0xFF000000);
        paint.setShader(skin);
        paint.setAlpha(Math.round(255f * seen));
        canvas.save();
        canvas.translate(-98f, 0f);
        round.rewind();
        round.addCircle(0f, 0f, 22f, Path.Direction.CW);
        canvas.clipPath(round);
        canvas.drawCircle(0f, 0f, 22f, paint);
        paint.setShader(null);
        paint.setColor(faint(Settings.ON_SURFACE, 0.8f * seen));
        canvas.drawCircle(0f, -5f, 7.4f, paint);
        canvas.drawOval(-13f, 5f, 13f, 31f, paint);
        canvas.restore();

        bar(canvas, -62f, -9f, 84f, 9f, Settings.ON_SURFACE, 0.9f * seen);
        bar(canvas, -62f, 9f, fresh ? 146f : 118f, 8f, fresh ? Settings.ON_SURFACE : Settings.ON_SURFACE_VARIANT, (fresh ? 0.75f : 0.4f) * seen);
        if (fresh) {
            paint.setColor(faint(Settings.PRIMARY, seen));
            canvas.drawCircle(114f, 0f, 4.6f, paint);
        }
        canvas.restore();
    }

    private static int faint(int color, float alpha) {
        return Math.round(255f * Math.min(1f, alpha)) << 24 | color & 0xFFFFFF;
    }

    private void bar(Canvas canvas, float x, float y, float wide, float high, int color, float alpha) {
        paint.setColor(faint(color, alpha));
        canvas.drawRoundRect(x, y - high / 2f, x + wide, y + high / 2f, high / 2f, high / 2f, paint);
    }
}
