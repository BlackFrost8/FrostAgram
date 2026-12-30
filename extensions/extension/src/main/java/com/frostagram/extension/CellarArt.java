package com.frostagram.extension;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The cellar of {@link CellarScene}: a stone vault with glass jars on its shelves, a barrel and a
 * lantern. With more room it gets a second shelf, a second barrel and a floor of flagstones that
 * comes towards the viewer. Everything is see-through and most of it only shows by the light it
 * catches, so the frost behind it stays in sight. What stands still is painted once, into a picture; a frame
 * only adds the lights, the lantern and the mist. All measures are in dp.
 */
final class CellarArt {

    /** How many jars fit on one shelf in a small vault, on each of two, and on the ground. */
    private static final int ONE_SHELF = 6, TWO_SHELVES = 7, GROUND = 4;

    /** Pale stone, wood and glass; the accent is left to the light. */
    static final int ICE = 0xA8CED6;
    private static final int FROSTED = 0xD7F0F5, GLASS = 0xC8EBF0, LIGHT = Settings.PRIMARY & 0xFFFFFF;
    private static final float WALL = 15f, TOP = 14f;

    /** Width, height and shape of what goes on a shelf: 0 a jar, 1 a round one with a cloth, 2 a bottle. */
    private static final float[][] KINDS = {{13f, 19f, 0}, {15f, 14f, 1}, {10.5f, 25f, 2}, {14f, 21f, 0}, {17f, 16f, 1},
            {9.5f, 22f, 2}, {13f, 17f, 0}, {15.5f, 20f, 1}, {11f, 27f, 2}, {14f, 15f, 0}};

    private final float width, height, density;
    private final float middle, left, right, bottom, archWidth, lanternY;
    private final Arch arch;
    /** How much bigger than a small one it is, up to 1, how big the things in it are, and how far the light gets. */
    private final float grown, size, reach;
    private final Bitmap still, lantern;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            picture = new Paint(Paint.FILTER_BITMAP_FLAG), glow = new Paint(), mist = new Paint();
    private final Path path = new Path();
    private final RectF box = new RectF();
    /** Middle, light height, width and pace of each jar. */
    private final float[][] jars;
    private int seed = 11;

    CellarArt(int widthPx, int heightPx, float density, int resting) {
        this.density = density;
        width = widthPx / density;
        height = heightPx / density;
        middle = width / 2f;
        grown = Math.max(0f, Math.min(1f, (height - 240f) / 260f));
        bottom = height - 12f - Math.max(0f, height - 240f) * 0.46f;
        left = 12f + 14f * grown + WALL;
        right = width - left;
        archWidth = middle - left;
        float archHeight = Math.min((bottom - TOP) * 0.54f - WALL, archWidth * 1.02f);
        arch = new Arch(left, right, bottom, TOP + WALL + archHeight, archHeight);
        float inside = bottom - TOP - WALL;
        float[] shelves = inside < 280f ? new float[]{0.63f} : new float[]{0.47f, 0.735f};
        for (int i = 0; i < shelves.length; i++) shelves[i] = TOP + WALL + inside * shelves[i];
        boolean two = shelves.length == 2;
        lanternY = TOP + WALL + inside * 0.23f;
        reach = 70f * Math.max(1f, inside / 230f);
        // A low vault has smaller things in it.
        size = Math.min(two ? 1.55f : 1.3f, (bottom - shelves[shelves.length - 1] - 6f) / 42f);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        int perShelf = two ? TWO_SHELVES : ONE_SHELF;
        int[] rows = two ? CellarScene.shelves(resting, perShelf, perShelf, GROUND) : CellarScene.shelves(resting, perShelf, GROUND);
        int all = 0;
        for (int row : rows) all += row;
        jars = new float[all][];

        still = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(still);
        canvas.scale(density, density);
        wall(canvas);
        ring(canvas, 0f, WALL - 2f, 1f);
        ring(canvas, WALL - 1.4f, 8f, 0.24f);
        for (float shelf : shelves) shelf(canvas, shelf);
        float barrel = left + 8f + 16f * size, ground = barrel + 17f * size + 10f;
        if (two) {
            barrel(canvas, barrel + 32f * size, size * 0.8f);
            ground += 32f * size - 2f;
        }
        barrel(canvas, barrel, size);
        int stand = 0;
        for (int i = 0; i < shelves.length; i++) {
            row(canvas, rows[i], stand, i * perShelf, left + 10f, right - 10f, shelves[i] + 0.2f);
            stand += rows[i];
        }
        row(canvas, rows[shelves.length], stand, two ? 16 : ONE_SHELF, ground, right - 8f, bottom + 1f);
        snow(canvas, left + 2f, 30f, 5f);
        snow(canvas, right - 1f, 40f, 7f);
        snow(canvas, middle + 8f, 26f, 2.6f);
        if (grown > 0f) floor(canvas);
        // Nothing ends all at once: it gets lost towards the ground.
        shade(new LinearGradient(0f, 0f, 0f, height, new int[]{0xFF000000, 0xFF000000, color(0, 0.72f + 0.2f * grown), color(0, 0.12f * (1f - grown))},
                new float[]{0f, 0.55f, Math.max(0.56f, (bottom - 6f) / height), 1f}, Shader.TileMode.CLAMP));
        fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        canvas.drawRect(0f, 0f, width, height, fill);
        fill.setXfermode(null);
        lantern = lantern();
        fill.setShader(null);

        picture.setAlpha(220);
        glow.setShader(new RadialGradient(0f, 0f, 1f, new int[]{color(LIGHT, 1f), color(LIGHT, 0.38f), color(LIGHT, 0.1f), color(LIGHT, 0f)},
                new float[]{0f, 0.3f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        mist.setShader(new RadialGradient(0f, 0f, 1f, color(ICE, 0.1f), color(ICE, 0f), Shader.TileMode.CLAMP));
    }

    // --- A frame -----------------------------------------------------------------------

    /** Paint it as it looks this many seconds in. */
    void draw(Canvas canvas, float now) {
        canvas.drawBitmap(still, 0f, 0f, picture);
        canvas.save();
        canvas.scale(density, density);
        for (int i = 0; i < jars.length; i++) {
            float[] jar = jars[i];
            float beat = 0.5f + 0.5f * (float) Math.sin(now * (0.55f + i * 37 % 11 * 0.045f) + i * 2.4f);
            glow(canvas, jar[0], jar[1], jar[2] * 0.85f, 0.12f + 0.3f * beat);
            fill.setColor(color(0xD2FFFF, 0.2f + 0.55f * beat));
            canvas.drawCircle(jar[0], jar[1], 0.8f * size, fill);
        }
        float hook = TOP + WALL - 1f;
        canvas.save();
        canvas.rotate((float) Math.sin(now * 0.7f) * 2f, middle, hook);
        glow(canvas, middle, lanternY, 46f * size, 0.34f + 0.05f * (float) Math.sin(now * 1.3f));
        canvas.scale(1f / density, 1f / density);
        canvas.drawBitmap(lantern, middle * density - lantern.getWidth() / 2f, hook * density, picture);
        canvas.restore();
        for (int i = 0; i < 3; i++) {
            canvas.save();
            canvas.translate(middle + (i - 1) * width * 0.24f + (float) Math.sin(now * 0.13f + i * 2) * 14f, bottom - 1f + i % 2 * 2f);
            canvas.scale(width * 0.28f, 9f + 7f * grown);
            canvas.drawRect(-1f, -1f, 1f, 1f, mist);
            canvas.restore();
        }
        canvas.restore();
    }

    private void glow(Canvas canvas, float x, float y, float radius, float alpha) {
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(radius, radius);
        glow.setAlpha(Math.round(alpha * 255f));
        canvas.drawRect(-1f, -1f, 1f, 1f, glow);
        canvas.restore();
    }

    // --- Stone -------------------------------------------------------------------------

    /** The bricks at the back, which only show around the lantern. */
    private void wall(Canvas canvas) {
        canvas.save();
        arch.trace(path);
        canvas.clipPath(path);
        shade(new RadialGradient(middle, lanternY, reach * 2.1f, new int[]{color(LIGHT, 0.13f), color(LIGHT, 0.05f), color(LIGHT, 0f)},
                new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, height, fill);
        fill.setShader(null);
        for (float y = TOP + WALL - 4f; y < bottom; ) {
            float h = 9f + random() * 4f;
            for (float x = left - random() * 16f; x < right; ) {
                float w = 13f + random() * 15f, lit = light(x + w / 2f, y + h / 2f);
                float alpha = (0.012f + 0.085f * lit) * (0.5f + random());
                Arch.blob(path, new float[]{x + 1f, y + 1.4f, x + w / 2f, y + 0.7f + random(), x + w - 1f, y + 1.2f, x + w - 0.6f, y + h / 2f,
                        x + w - 1.2f, y + h - 1f, x + w / 2f, y + h - 0.7f - random(), x + 1.2f, y + h - 1.2f, x + 0.6f, y + h / 2f});
                fill.setColor(color(lit(lit * 0.7f), alpha));
                canvas.drawPath(path, fill);
                x += w;
            }
            y += h;
        }
        canvas.restore();
    }

    /** Flagstones from the foot of the vault towards the viewer, the lantern's light on the first of them. */
    private void floor(Canvas canvas) {
        float far = bottom - 46f, wide = width * 0.62f, y = bottom + 3f;
        for (float deep = 7f; y < height; deep *= 1.42f) {
            float next = Math.min(height, y + deep), at = (y - far) / (bottom - far), near = (next - far) / (bottom - far);
            float gap = 0.5f + 0.05f * deep, middleY = (y + next) / 2f;
            for (float from = -wide - random() * 20f; from < wide; ) {
                float to = from + 26f + random() * 22f, a = middle + from * at, b = middle + to * at, c = middle + to * near, d = middle + from * near;
                float side = (a + b) / 2f - middle, lit = (float) Math.exp(-Math.hypot(side * 0.9f, (y - bottom) * 1.25f + 30f) / (reach * 0.95f));
                float edge = Math.max(0f, 1f - (float) Math.pow(Math.abs(side) / (width * 0.56f), 3));
                float alpha = (0.03f + 0.26f * lit) * (0.6f + random() * 0.7f) * edge;
                Arch.blob(path, new float[]{a + 0.9f * at, y + gap, (a + b) / 2f, y + gap - 0.3f + random() * 0.6f, b - 0.9f * at, y + gap,
                        (b + c) / 2f - 0.9f * at, middleY, c - 0.9f * near, next - gap, (c + d) / 2f, next - gap + 0.3f - random() * 0.8f,
                        d + 0.9f * near, next - gap, (a + d) / 2f + 0.9f * at, middleY});
                vertical(y, next, color(lit(lit * 0.8f), alpha), color(ICE, alpha * 0.55f));
                canvas.drawPath(path, fill);
                from = to;
            }
            y = next;
        }
        fill.setShader(null);
    }

    /** Uneven stones side by side along the arch, lit from inside it. */
    private void ring(Canvas canvas, float from, float thick, float strength) {
        float end = arch.length() + 4f;
        for (float at = -4f; at < end; ) {
            float next = Math.min(at + 11f + random() * 13f, end), a = at + 0.7f, b = next - 0.7f, span = b - a;
            float in0 = from + random() * 1.4f, in1 = from + random() * 1.4f;
            float out0 = from + thick - random() * 2.4f, out1 = from + thick - random() * 2.4f;
            float[] stone = {a + shake() * 0.4f, in0, a + span * 0.12f, in0 - 0.3f, a + span * 0.5f + shake(), from + shake() * 0.5f,
                    a + span * 0.88f, in1 - 0.3f, b + shake() * 0.4f, in1, b, (in1 + out1) / 2f, b + shake() * 0.5f, out1,
                    a + span * 0.85f, out1 + 0.2f, a + span * 0.5f + shake(), from + thick + shake() * 0.6f - 1f,
                    a + span * 0.15f, out0 + 0.2f, a + shake() * 0.5f, out0, a, (in0 + out0) / 2f};
            for (int i = 0; i < stone.length; i += 2) arch.along(stone, i, stone[i], stone[i + 1]);
            Arch.blob(path, stone);
            float[] ends = new float[4];
            arch.along(ends, 0, (a + b) / 2f, from);
            arch.along(ends, 2, (a + b) / 2f, from + thick);
            float lit = light(ends[0], ends[1]), own = strength * (0.75f + random() * 0.5f);
            shade(new LinearGradient(ends[0], ends[1], ends[2], ends[3],
                    new int[]{color(lit(lit), own * (0.1f + 0.62f * lit)), color(ICE, own * (0.075f + 0.28f * lit)), color(ICE, own * (0.028f + 0.07f * lit))},
                    new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawPath(path, fill);
            at = next;
        }
        fill.setShader(null);
    }

    // --- Wood, ice and snow --------------------------------------------------------------

    private void shelf(Canvas canvas, float shelf) {
        float under = shelf + 4f;
        for (int side = -1; side <= 1; side += 2) {
            float x = middle - side * (archWidth - 16f);
            path.rewind();
            path.moveTo(x - 1.2f * side, under);
            path.lineTo(x - 1.2f * side, under + 11f);
            path.quadTo(x + side, under + 4f, x + 9f * side, under);
            path.close();
            fill.setColor(color(ICE, 0.13f));
            canvas.drawPath(path, fill);
        }
        path.rewind();
        float from = left + 1f, span = right - left - 2f;
        for (int i = 0; i <= 19; i++) {
            float x = from + span * (i < 10 ? i : 19 - i) / 9f, y = i < 10 ? shelf + (random() - 0.5f) * 0.5f : shelf + 4.2f + (random() - 0.5f) * 0.9f;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();
        shade(new LinearGradient(0f, shelf, 0f, shelf + 4.2f, new int[]{color(lit(0.6f), 0.46f), color(ICE, 0.2f), color(ICE, 0.09f)},
                new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fill);
        line.setStrokeWidth(0.4f);
        line.setColor(color(0x001418, 0.35f));
        for (int i = 0; i < 4; i++) {
            float x = from + random() * span * 0.6f, y = shelf + 4.2f * (0.3f + 0.18f * i);
            path.rewind();
            path.moveTo(x, y);
            path.quadTo(x + 20f, y + 0.5f, x + 30f + random() * 50f, y);
            canvas.drawPath(path, line);
        }
        for (float x = left + 6f; x < right - 6f; x += 4f + random() * 11f) {
            float w = 0.9f + random() * 1.1f, t = 3f + random() * random() * 11f;
            path.rewind();
            path.moveTo(x - w, under);
            path.quadTo(x - w * 0.25f, under + t * 0.4f, x, under + t);
            path.quadTo(x + w * 0.25f, under + t * 0.4f, x + w, under);
            path.close();
            vertical(under, under + t, color(ICE, 0.36f), color(FROSTED, 0.12f));
            canvas.drawPath(path, fill);
        }
        fill.setShader(null);
    }

    private void barrel(Canvas canvas, float x, float size) {
        float w = 17f * size, h = 36f * size, y = bottom + 1f;
        canvas.save();
        path.rewind();
        path.moveTo(x - w * 0.8f, y);
        path.quadTo(x - w * 1.22f, y - h / 2f, x - w * 0.8f, y - h);
        path.quadTo(x, y - h - 3.4f, x + w * 0.8f, y - h);
        path.quadTo(x + w * 1.22f, y - h / 2f, x + w * 0.8f, y);
        path.quadTo(x, y + 3f, x - w * 0.8f, y);
        path.close();
        shade(new LinearGradient(x - w, 0f, x + w, 0f, new int[]{color(ICE, 0.07f), color(ICE, 0.17f), color(lit(0.6f), 0.3f), color(ICE, 0.12f)},
                new float[]{0f, 0.62f, 0.86f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fill);
        fill.setShader(null);
        canvas.clipPath(path);
        line.setStrokeWidth(0.6f);
        line.setColor(color(0x000E12, 0.4f));
        for (int i = -2; i <= 2; i++) {
            float at = i / 2.7f;
            path.rewind();
            path.moveTo(x + at * w * 0.8f, y - h - 3f);
            path.quadTo(x + at * w * 1.25f, y - h / 2f, x + at * w * 0.8f, y + 3f);
            canvas.drawPath(path, line);
        }
        line.setStrokeWidth(2f * size);
        line.setColor(color(0xBEE1E8, 0.2f));
        for (float at : new float[]{0.17f, 0.36f, 0.66f, 0.85f}) {
            float hoop = y - h * (1f - at);
            path.rewind();
            path.moveTo(x - w * 1.1f, hoop);
            path.quadTo(x, hoop + 3f, x + w * 1.1f, hoop);
            canvas.drawPath(path, line);
        }
        canvas.restore();
        fill.setColor(color(lit(0.7f), 0.2f));
        box.set(x - w * 0.78f, y - h - 2.3f, x + w * 0.78f, y - h + 1.9f);
        canvas.drawOval(box, fill);
    }

    private void snow(Canvas canvas, float x, float w, float h) {
        float ground = bottom + 2f, more = Math.max(1f, size);
        w *= more;
        h *= more;
        path.rewind();
        path.moveTo(x - w / 2f, ground + 0.4f);
        path.cubicTo(x - w / 4f, ground - 0.4f, x - w / 6f, ground - h, x, ground - h);
        path.cubicTo(x + w / 5f, ground - h, x + w / 4f, ground - 0.6f, x + w / 2f, ground + 0.4f);
        path.close();
        vertical(ground - h, ground + 0.4f, color(FROSTED, 0.26f), color(FROSTED, 0.05f));
        canvas.drawPath(path, fill);
        fill.setShader(null);
    }

    // --- Glass -------------------------------------------------------------------------

    /** So many jars next to each other, the shapes from this one on. */
    private void row(Canvas canvas, int count, int first, int shape, float from, float to, float y) {
        float slot = (to - from) / Math.max(1, count);
        for (int i = 0; i < count; i++) {
            float[] kind = KINDS[(shape + i) % KINDS.length];
            float x = from + slot * (i + 0.5f) + shake() * 2.5f, w = kind[0] * size, h = kind[1] * size;
            jar(canvas, x, y, w, h, (int) kind[2], 0.3f + random() * 0.35f);
            jars[first + i] = new float[]{x, y - h * 0.34f, w};
        }
    }

    private void jar(Canvas canvas, float x, float y, float w, float h, int kind, float full) {
        float half = w / 2f, neck = half * (kind == 2 ? 0.42f : kind == 1 ? 0.66f : 0.74f);
        glass(x, y, half, neck, h, kind);
        shade(new LinearGradient(x - half, 0f, x + half, 0f,
                new int[]{color(GLASS, 0.34f), color(ICE, 0.1f), color(ICE, 0.045f), color(ICE, 0.11f), color(GLASS, 0.3f)},
                new float[]{0f, 0.16f, 0.5f, 0.84f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fill);
        canvas.save();
        canvas.clipPath(path);
        shade(new LinearGradient(0f, y - h * full, 0f, y, new int[]{color(LIGHT, 0.2f), color(LIGHT, 0.09f), color(LIGHT, 0.17f)},
                new float[]{0f, 0.06f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(x - w, y - h * full, x + w, y, fill);
        fill.setShader(null);
        canvas.restore();

        path.rewind();
        path.moveTo(x - half * 0.56f, y - h * (kind == 2 ? 0.5f : 0.68f));
        path.quadTo(x - half * 0.78f, y - h * 0.42f, x - half * 0.6f, y - h * 0.16f);
        line.setStrokeWidth(0.9f);
        line.setColor(color(0xE1FAFC, 0.34f));
        canvas.drawPath(path, line);

        float rim = y - h;
        if (kind == 1) {
            // A cloth tied over it.
            path.rewind();
            path.moveTo(x - neck - 2.2f, rim + 2.4f);
            path.quadTo(x - neck - 0.6f, rim - 0.4f, x - neck + 0.4f, rim - 1.6f);
            path.quadTo(x, rim - 3.6f, x + neck - 0.4f, rim - 1.6f);
            path.quadTo(x + neck + 0.6f, rim - 0.4f, x + neck + 2.2f, rim + 2.4f);
            path.quadTo(x + neck * 0.5f, rim + 1.2f, x, rim + 2.1f);
            path.quadTo(x - neck * 0.5f, rim + 1.2f, x - neck - 2.2f, rim + 2.4f);
            fill.setColor(color(0xC4DEE4, 0.3f));
            canvas.drawPath(path, fill);
        } else {
            float lid = neck * (kind == 2 ? 0.9f : 1.08f);
            box.set(x - lid, rim - (kind == 2 ? 3f : 2.2f), x + lid, rim + 0.6f);
            fill.setColor(color(0xBAD4DA, 0.32f));
            canvas.drawRoundRect(box, 0.9f, 0.9f, fill);
        }
    }

    private void glass(float x, float y, float half, float neck, float h, int kind) {
        path.rewind();
        if (kind == 2) {
            float shoulder = y - h * 0.56f;
            path.moveTo(x - half + 1f, y);
            path.quadTo(x - half, y, x - half, y - 1.4f);
            path.lineTo(x - half, shoulder);
            path.cubicTo(x - half, shoulder - 3.4f, x - neck, shoulder - 3f, x - neck, shoulder - 6f);
            path.lineTo(x - neck, y - h);
            path.lineTo(x + neck, y - h);
            path.lineTo(x + neck, shoulder - 6f);
            path.cubicTo(x + neck, shoulder - 3f, x + half, shoulder - 3.4f, x + half, shoulder);
            path.lineTo(x + half, y - 1.4f);
            path.quadTo(x + half, y, x + half - 1f, y);
        } else {
            float belly = half * (kind == 1 ? 1.08f : 1f);
            path.moveTo(x - half * 0.86f, y);
            path.cubicTo(x - belly * 1.04f, y - 1f, x - belly, y - h * 0.3f, x - belly, y - h * 0.5f);
            path.cubicTo(x - belly, y - h * 0.8f, x - neck, y - h * 0.82f, x - neck, y - h * 0.93f);
            path.lineTo(x - neck, y - h);
            path.lineTo(x + neck, y - h);
            path.lineTo(x + neck, y - h * 0.93f);
            path.cubicTo(x + neck, y - h * 0.82f, x + belly, y - h * 0.8f, x + belly, y - h * 0.5f);
            path.cubicTo(x + belly, y - h * 0.3f, x + belly * 1.04f, y - 1f, x + half * 0.86f, y);
        }
        path.close();
    }

    /** The lantern with its rope, in a picture of its own that starts at the hook. */
    private Bitmap lantern() {
        float hook = TOP + WALL - 1f, w = 16f * size, y = lanternY - hook, x = w / 2f, s = size;
        Bitmap bitmap = Bitmap.createBitmap(Math.round(w * density), Math.round((y + 10f * s) * density), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(density, density);
        line.setColor(color(ICE, 0.4f));
        line.setStrokeWidth(0.7f);
        canvas.drawLine(x, 0f, x, y - 11.9f * s, line);
        canvas.translate(x, y);
        canvas.scale(s, s);
        new Lantern.Art().paint(canvas, 1f);
        return bitmap;
    }

    /** Fill with this next. The colour used last would thin it out as well: its alpha counts for all. */
    private void shade(Shader shader) {
        fill.setColor(0xFF000000);
        fill.setShader(shader);
    }

    // --- Light and chance ----------------------------------------------------------------

    private void vertical(float from, float to, int first, int last) {
        shade(new LinearGradient(0f, from, 0f, to, first, last, Shader.TileMode.CLAMP));
    }

    /** How much of the lantern's light gets here, up to 1. */
    private float light(float x, float y) {
        return (float) Math.exp(-Math.hypot(x - middle, (y - lanternY) * 0.9f) / reach);
    }

    /** The colour of stone in that much light. */
    static int lit(float light) {
        float part = Math.min(1f, light * 1.1f) * 0.75f;
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int ice = ICE >> shift & 255, cyan = LIGHT >> shift & 255;
            out |= Math.round(ice + (cyan - ice) * part) << shift;
        }
        return out;
    }

    static int color(int rgb, float alpha) {
        return Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f) << 24 | rgb;
    }

    private float shake() {
        return (random() - 0.5f) * 1.6f;
    }

    /** Chance that falls the same way every time, so that the cellar looks the same on every visit. */
    private float random() {
        seed = seed * 1103515245 + 12345 & 0x7fffffff;
        return seed / (float) 0x7fffffff;
    }
}
