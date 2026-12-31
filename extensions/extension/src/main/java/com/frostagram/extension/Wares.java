package com.frostagram.extension;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Draws a jar, a bottle or a barrel ({@link Thing}) around the middle of where it is, in the colours of
 * {@link CellarArt}. A barrel with something in it is open, and comes in two parts with that between them.
 */
final class Wares {

    /** All of it, or what of a barrel is behind the things in it and what is in front of them. */
    static final int WHOLE = 0, BACK = 1, FRONT = 2;
    /** How wide a barrel's mouth is next to the barrel, and how high next to how high that is. */
    static final float MOUTH = 0.8f, OPEN = 0.1f;
    /** A jar's glow is this far under its middle, for its height. */
    static final float GLOW = 0.16f;
    /** How much of what is behind glass gets lost in it. */
    private static final float DIM = 0.45f;
    private static final float FAR = 1000f;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path(), clip = new Path();
    private final RectF box = new RectF();
    /** Whether there is a lantern to light them. */
    boolean lit = true;
    /** Whether jars are left empty, for {@link Liquid}. */
    boolean dry;

    Wares() {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    /** @param lamp the side its light comes from: 1 for the right, -1 for the left */
    void draw(Canvas canvas, Thing one, float w, float h, int part, int lamp) {
        if (one.isBarrel()) {
            if (part == BACK) mouth(canvas, w, h);
            else barrel(canvas, w, h, part == FRONT, lamp);
            return;
        }
        // Lids and edges only get thicker on one that is bigger than any on the shelves used to be.
        float much = one.size > 27f ? one.size / 27f : one.size < 14f ? one.size / 14f : 1f;
        canvas.save();
        canvas.scale(much, much);
        jar(canvas, w / much, h / much, one.kind, one.full);
        canvas.restore();
    }

    /** What is behind it cannot be seen through a barrel, and less well through glass: take that out. */
    void cut(Canvas canvas, Thing one, float w, float h, int part, boolean keep) {
        if (part == FRONT) return;
        fill.setShader(null);
        fill.setColor(one.isBarrel() ? 0xFF000000 : Math.round(DIM * 255f) << 24);
        fill.setXfermode(keep ? null : new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        if (one.isBarrel()) {
            body(w, h, false);
            canvas.drawPath(path, fill);
            if (part == BACK) canvas.drawOval(rim(w, h), fill);
        } else {
            glass(w / 2f, neck(w / 2f, one.kind), h, one.kind);
            canvas.drawPath(path, fill);
        }
        fill.setXfermode(null);
    }

    /** All of a jar's glass in black: where there can be something in it. */
    void glass(Canvas canvas, Thing one, float w, float h) {
        fill.setShader(null);
        fill.setColor(0xFF000000);
        glass(w / 2f, neck(w / 2f, one.kind), h, one.kind);
        canvas.drawPath(path, fill);
    }

    // --- Barrels -----------------------------------------------------------------------------------

    /** Its mouth, around the middle of its upper end. */
    private RectF rim(float w, float h) {
        box.set(-w / 2f * MOUTH, -h / 2f - h * OPEN, w / 2f * MOUTH, -h / 2f + h * OPEN);
        return box;
    }

    /** Where something in it can be seen: over the front of its rim. */
    Path above(float w, float h) {
        clip.rewind();
        clip.moveTo(-FAR, -FAR);
        clip.lineTo(FAR, -FAR);
        clip.lineTo(FAR, -h / 2f);
        clip.lineTo(w / 2f * MOUTH, -h / 2f);
        clip.arcTo(rim(w, h), 0f, 180f);
        clip.lineTo(-FAR, -h / 2f);
        clip.close();
        return clip;
    }

    /**
     * What was just painted in it, on a layer of its own, gets lost in the dark further down, and does not go through its sides.
     *
     * @param only whether it only gets less there, and not dark
     */
    void sink(Canvas canvas, float w, float h, boolean only) {
        float top = -h / 2f, side = w / 2f * MOUTH, deep = h * 0.16f;
        fill.setColor(0xFF000000);
        fill.setShader(new LinearGradient(0f, top - deep, 0f, top + h * OPEN, 0, 0xA0000000, Shader.TileMode.CLAMP));
        fill.setXfermode(new PorterDuffXfermode(only ? PorterDuff.Mode.DST_OUT : PorterDuff.Mode.SRC_ATOP));
        canvas.drawRect(-FAR, top - deep, FAR, top + h * OPEN, fill);
        fill.setShader(new LinearGradient(0f, top - deep * 0.5f, 0f, top, 0, 0xFF000000, Shader.TileMode.CLAMP));
        fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        canvas.drawRect(-FAR, top - deep * 0.5f, -side, top + 1f, fill);
        canvas.drawRect(side, top - deep * 0.5f, FAR, top + 1f, fill);
        fill.setXfermode(null);
        fill.setShader(null);
    }

    /** Its outline: with a lid that bulges a little, or up to the front of its open rim. */
    private void body(float w, float h, boolean open) {
        float half = w / 2f, y = h / 2f;
        path.rewind();
        path.moveTo(-half * 0.8f, y);
        path.quadTo(-half * 1.22f, 0f, -half * 0.8f, -y);
        if (open) path.arcTo(rim(w, h), 180f, -180f);
        else path.quadTo(0f, -y - 3.4f, half * 0.8f, -y);
        path.quadTo(half * 1.22f, 0f, half * 0.8f, y);
        path.quadTo(0f, y + 3f, -half * 0.8f, y);
        path.close();
    }

    private void barrel(Canvas canvas, float w, float h, boolean open, int lamp) {
        float half = w / 2f, y = h / 2f, size = h / 36f;
        int wood = CellarArt.WOOD;
        canvas.save();
        body(w, h, open);
        shade(new LinearGradient(-half * lamp, 0f, half * lamp, 0f, new int[]{CellarArt.color(wood, 0.07f), CellarArt.color(wood, 0.17f),
                CellarArt.color(lamplit(wood, 0.6f), lit ? 0.3f : 0.17f), CellarArt.color(wood, 0.12f)}, new float[]{0f, 0.62f, 0.86f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fill);
        fill.setShader(null);
        canvas.clipPath(path);
        line.setStrokeWidth(0.6f);
        line.setColor(CellarArt.color(CellarArt.STAVE, 0.4f));
        for (int i = -2; i <= 2; i++) {
            float at = i / 2.7f;
            path.rewind();
            path.moveTo(at * half * 0.8f, -y - 3f);
            path.quadTo(at * half * 1.25f, 0f, at * half * 0.8f, y + 3f);
            canvas.drawPath(path, line);
        }
        line.setStrokeWidth(2f * size);
        line.setColor(CellarArt.color(CellarArt.HOOP, 0.2f));
        for (float at : new float[]{0.17f, 0.36f, 0.66f, 0.85f}) {
            float hoop = y - h * (1f - at);
            path.rewind();
            path.moveTo(-half * 1.1f, hoop);
            path.quadTo(0f, hoop + (open ? 5.5f * size : 3f), half * 1.1f, hoop);
            canvas.drawPath(path, line);
        }
        canvas.restore();
        if (open) {
            line.setStrokeWidth(1.1f * size);
            line.setColor(CellarArt.color(lamplit(wood, 0.35f), 0.34f));
            canvas.drawArc(rim(w, h), 0f, 180f, false, line);
        } else {
            fill.setColor(CellarArt.color(lamplit(wood, 0.7f), lit ? 0.2f : 0.12f));
            box.set(-half * 0.78f, -y - 2.3f, half * 0.78f, -y + 1.9f);
            canvas.drawOval(box, fill);
        }
    }

    /** The dark inside of an open one, with the far side of its rim. */
    private void mouth(Canvas canvas, float w, float h) {
        RectF rim = rim(w, h);
        fill.setColor(CellarArt.color(0, 0.8f));
        canvas.drawOval(rim, fill);
        shade(new LinearGradient(0f, rim.top, 0f, rim.bottom, CellarArt.color(lamplit(CellarArt.WOOD, 0.5f), 0.2f),
                CellarArt.color(CellarArt.WOOD, 0.02f), Shader.TileMode.CLAMP));
        canvas.drawOval(rim, fill);
        fill.setShader(null);
        line.setStrokeWidth(0.9f * h / 36f);
        line.setColor(CellarArt.color(lamplit(CellarArt.WOOD, 0.35f), 0.24f));
        canvas.drawArc(rim, 180f, 180f, false, line);
    }

    private int lamplit(int color, float light) {
        return lit ? CellarArt.lit(color, light) : color;
    }

    // --- Glass --------------------------------------------------------------------------------------

    private static float neck(float half, int kind) {
        return half * (kind == Thing.BOTTLE ? 0.42f : kind == Thing.ROUND ? 0.66f : 0.74f);
    }

    private void jar(Canvas canvas, float w, float h, int kind, float full) {
        float half = w / 2f, neck = neck(half, kind), y = h / 2f;
        int glass = CellarArt.GLASS, glassy = CellarArt.GLASSY;
        glass(half, neck, h, kind);
        shade(new LinearGradient(-half, 0f, half, 0f, new int[]{CellarArt.color(glass, 0.34f), CellarArt.color(glassy, 0.1f),
                CellarArt.color(glassy, 0.045f), CellarArt.color(glassy, 0.11f), CellarArt.color(glass, 0.3f)},
                new float[]{0f, 0.16f, 0.5f, 0.84f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fill);
        fill.setShader(null);
        if (!dry) fill(canvas, w, h, full);

        path.rewind();
        path.moveTo(-half * 0.56f, y - h * (kind == Thing.BOTTLE ? 0.5f : 0.68f));
        path.quadTo(-half * 0.78f, y - h * 0.42f, -half * 0.6f, y - h * 0.16f);
        line.setStrokeWidth(0.9f);
        line.setColor(CellarArt.color(CellarArt.SHINE, 0.34f));
        canvas.drawPath(path, line);

        float rim = -y;
        if (kind == Thing.ROUND) {
            // A cloth tied over it.
            path.rewind();
            path.moveTo(-neck - 2.2f, rim + 2.4f);
            path.quadTo(-neck - 0.6f, rim - 0.4f, -neck + 0.4f, rim - 1.6f);
            path.quadTo(0f, rim - 3.6f, neck - 0.4f, rim - 1.6f);
            path.quadTo(neck + 0.6f, rim - 0.4f, neck + 2.2f, rim + 2.4f);
            path.quadTo(neck * 0.5f, rim + 1.2f, 0f, rim + 2.1f);
            path.quadTo(-neck * 0.5f, rim + 1.2f, -neck - 2.2f, rim + 2.4f);
            fill.setColor(CellarArt.color(CellarArt.LID, 0.31f));
            canvas.drawPath(path, fill);
        } else {
            float lid = neck * (kind == Thing.BOTTLE ? 0.9f : 1.08f);
            box.set(-lid, rim - (kind == Thing.BOTTLE ? 3f : 2.2f), lid, rim + 0.6f);
            fill.setColor(CellarArt.color(CellarArt.LID, 0.32f));
            canvas.drawRoundRect(box, 0.9f, 0.9f, fill);
        }
    }

    /** Up to there, inside the glass that was just painted. */
    private void fill(Canvas canvas, float w, float h, float full) {
        float y = h / 2f;
        int filling = CellarArt.FULL;
        canvas.save();
        canvas.clipPath(path);
        shade(new LinearGradient(0f, y - h * full, 0f, y, new int[]{CellarArt.color(filling, 0.2f), CellarArt.color(filling, 0.09f), CellarArt.color(filling, 0.17f)},
                new float[]{0f, 0.06f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(-w, y - h * full, w, y, fill);
        fill.setShader(null);
        canvas.restore();
    }

    private void glass(float half, float neck, float h, int kind) {
        float y = h / 2f;
        path.rewind();
        if (kind == Thing.BOTTLE) {
            float shoulder = y - h * 0.56f;
            path.moveTo(-half + 1f, y);
            path.quadTo(-half, y, -half, y - 1.4f);
            path.lineTo(-half, shoulder);
            path.cubicTo(-half, shoulder - 3.4f, -neck, shoulder - 3f, -neck, shoulder - 6f);
            path.lineTo(-neck, y - h);
            path.lineTo(neck, y - h);
            path.lineTo(neck, shoulder - 6f);
            path.cubicTo(neck, shoulder - 3f, half, shoulder - 3.4f, half, shoulder);
            path.lineTo(half, y - 1.4f);
            path.quadTo(half, y, half - 1f, y);
        } else {
            float belly = half * (kind == Thing.ROUND ? 1.08f : 1f);
            path.moveTo(-half * 0.86f, y);
            path.cubicTo(-belly * 1.04f, y - 1f, -belly, y - h * 0.3f, -belly, y - h * 0.5f);
            path.cubicTo(-belly, y - h * 0.8f, -neck, y - h * 0.82f, -neck, y - h * 0.93f);
            path.lineTo(-neck, y - h);
            path.lineTo(neck, y - h);
            path.lineTo(neck, y - h * 0.93f);
            path.cubicTo(neck, y - h * 0.82f, belly, y - h * 0.8f, belly, y - h * 0.5f);
            path.cubicTo(belly, y - h * 0.3f, belly * 1.04f, y - 1f, half * 0.86f, y);
        }
        path.close();
    }

    /** Fill with this next. The colour used last would thin it out as well: its alpha counts for all. */
    private void shade(Shader shader) {
        fill.setColor(0xFF000000);
        fill.setShader(shader);
    }
}
