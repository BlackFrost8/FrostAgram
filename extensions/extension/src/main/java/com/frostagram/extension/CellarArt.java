package com.frostagram.extension;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * The cellar of {@link CellarScene}: a stone vault with glass jars on two shelves, two barrels, a lantern, and a floor
 * of flagstones that comes towards the viewer. There is only this one drawing of it. With less room all of it is smaller, and
 * less of its floor is in sight ({@link #scale}), so that it can go from one size to any other without a change in it. Everything is see-through and most of it only shows by the light it
 * catches, so the frost behind it stays in sight. What stands in it is painted from the back to the front
 * ({@link Cellar#order}), jars and barrels by {@link Wares}. What stands still is painted once, into a picture; a frame
 * only adds the lights, the lantern and the mist. Without the cellar only the stickers are left, where they would be
 * in it. All measures are in dp of the drawing.
 */
final class CellarArt {

    private static final float WALL = 15f, TOP = 14f;
    /** How wide and how high the drawing is, and where the ground is in it. */
    static final float WIDE = 384f, HIGH = 516f;
    private static final float GROUND = 377f;
    /** How much of the room that is gone the vault itself gives up. The rest is the floor's. */
    private static final float GIVES = 0.54f;
    /** Over how much of a frame it gets lost towards the lower end, at least. */
    private static final float LOST = 28f;

    /** How many jars stand on each shelf and on the ground, and the number of the first one. */
    private static final int ON_SHELF = 7, ON_GROUND = 4, FIRST = 3;
    /** How far the light of a jar gets that has a chat in it, for how wide it is, and how little of it there is. */
    private static final float TAKEN_REACH = 1.9f, TAKEN_GLOW = 0.04f;
    /** How long it takes for that to come or go, in seconds. */
    private static final float LIGHTS_UP = 0.6f;
    /** How far from its middle a jar can be tapped, at least. */
    private static final float FINGER = 14f;

    /** Pale stone, wood, ice and glass; the accent is left to the light. */
    static int STONE, WOOD, ICICLE, IRON, LIGHT;
    private static ColorMatrixColorFilter RIM;
    /** What stickers are painted with: their darkest tone, one below the middle, and the lightest. */
    private static final int[] INKS = new int[3];
    private static final float MIDDLE_INK = 0.45f;
    /** Their pictures in those, and how much of the width of each its lower part takes. */
    private static final Map<Bitmap, Bitmap> PAINTED = new WeakHashMap<>();
    /** Where the edge of a sticker is sharp enough for light to catch on it. */
    private static final Map<Bitmap, Bitmap> SHARP = new WeakHashMap<>();
    private static final Map<Bitmap, Float> FEET = new WeakHashMap<>();

    /** How much what stands still shows of itself, from 0 to 1. */
    static final float SHOWS = 0.86f;
    /** How much of a sticker shows where no light gets to it. */
    private static final float DUSK = 0.32f;
    /** The same without a lantern, and how much light there is everywhere then. */
    private static final float UNLIT = 0.6f, GLOOM = 0.2f;
    /** And without a cellar around it. */
    private static final float ALONE = 0.9f;
    /** For {@link Wares}. */
    static int GLASS, GLASSY, SHINE, LID, FULL, HOOP, STAVE;
    private static int SNOW, SPARK, MIST, GROOVE;

    static {
        repaint();
    }

    /** Take on the theme's colour. */
    static void repaint() {
        IRON = Tint.of(0xA8CED6);
        STONE = Tint.of(Tone.STONE, 0xA8CED6);
        WOOD = Tint.of(Tone.WOOD, 0xA8CED6);
        GROOVE = Tint.of(Tone.WOOD, 0x001418);
        STAVE = Tint.of(Tone.WOOD, 0x000E12);
        HOOP = Tint.of(Tone.WOOD, 0xBEE1E8);
        ICICLE = Tint.of(Tone.ICE, 0xA8CED6);
        SNOW = Tint.of(Tone.ICE, 0xD7F0F5);
        GLASS = Tint.of(Tone.GLASS, 0xC8EBF0);
        GLASSY = Tint.of(Tone.GLASS, 0xA8CED6);
        SHINE = Tint.of(Tone.GLASS, 0xE1FAFC);
        LID = Tint.of(Tone.GLASS, 0xBAD4DA);
        LIGHT = Tint.of(Tone.LANTERN, 0x00FFFF);
        FULL = Tint.of(Tone.JARS, 0x00FFFF);
        SPARK = Tint.of(Tone.JARS, 0xD2FFFF);
        MIST = Tint.of(Tone.MIST, 0xA8CED6);
        INKS[0] = Tint.of(Tone.STICKERS, 0x04090B);
        INKS[1] = Tint.of(Tone.STICKERS, 0x2E7480);
        INKS[2] = Tint.of(Tone.STICKERS, 0xD7F0F5);
        PAINTED.clear();
        RIM = only(LIGHT);
    }

    /** Width, height and shape of what goes on a shelf: 0 a jar, 1 a round one with a cloth, 2 a bottle. */
    private static final float[][] KINDS = {{13f, 19f, 0}, {15f, 14f, 1}, {10.5f, 25f, 2}, {14f, 21f, 0}, {17f, 16f, 1},
            {9.5f, 22f, 2}, {13f, 17f, 0}, {15.5f, 20f, 1}, {11f, 27f, 2}, {14f, 15f, 0}};

    /** How high a barrel is, and the second one next to it. */
    private static final float BARREL = 36f, SECOND = 0.8f;
    /** A shelf this little above something's foot still holds it. */
    private static final float NEAR = 0.04f;
    /** From how far under its rim on something that is let down over a barrel goes into it, and how far over it that comes out. */
    private static final float ENTERS = 0.12f, LEAVES = -0.15f;
    /** How much of it can be under the rim, so that what is in a barrel can always be seen. */
    private static final float SUNK = 0.66f;
    /** One that leans more than this is not for things to be let down into. */
    private static final float LEANS = 35f;

    private final float width = WIDE, height = HIGH;
    /** The pixels of one of the page's dp, and of one of its own in the pictures it is made of. */
    private final float dp, density;
    private final float middle, left, right, bottom, archWidth, inside, lanternY;
    private final boolean built, lit;
    private final Arch arch;
    /** How big the things in it are, and how far the light gets. */
    private final float size, reach;
    private final Bitmap still, lantern;
    /** The same as {@link #still}, and how much of it shows in a frame this high: all of it down to a point, and nothing at the lower end. */
    private final Shader stones;
    private Shader veil;
    private float veiled, full, dim, gone;
    /** While one is being moved: what is behind it, what is in front of it, and what that hides. */
    private Bitmap behind, before, hides;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            picture = new Paint(Paint.FILTER_BITMAP_FLAG), sticker = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), glow = new Paint(), inJars = new Paint(), mist = new Paint(), out = new Paint();
    private final Path path = new Path();
    private final RectF box = new RectF();
    private final Wares wares = new Wares();
    /** All there is, from the back to the front, and for FrostAgram's own arrangement what each stands for in the list. */
    private final List<Item> items = new ArrayList<>();
    private final Map<Item, Item> stands = new IdentityHashMap<>();
    /** That, in the order it is painted: a barrel with something in it comes twice. */
    private final List<Step> steps = new ArrayList<>();
    private final List<Glow> glows = new ArrayList<>();
    /** The jars with a chat in them: only those have light in them. Null for all of them. */
    private Set<Integer> taken;
    private float drawn;
    private final Item held;
    /** What moves with the phone, or null when nothing does, and what is in the jars then. */
    private final Sway sway;
    private final List<Liquid> liquids = new ArrayList<>();

    private static final class Step {
        final Item item;
        final int part;

        Step(Item item, int part) {
            this.item = item;
            this.part = part;
        }
    }

    /** The light in a jar. */
    private static final class Glow {
        final Thing jar;
        final boolean moves;
        float x, y, wide;
        /** How much of it there is for now, from 0 to 1; less than that before it was drawn. */
        float lit = -1f;

        Glow(Thing jar, boolean moves) {
            this.jar = jar;
            this.moves = moves;
        }
    }

    private int seed = 11;

    /**
     * @param dp the pixels of a dp there
     * @param high how high it will be, in those: its pictures are as fine as that needs
     * @param order what is in it, from the back to the front
     * @param held one of those that is being moved, or null
     * @param built whether there is a cellar, or only stickers
     * @param lit whether that has its lantern
     */
    CellarArt(float dp, float high, List<Item> order, Item held, boolean built, boolean lit) {
        this(dp, high, order, held, built, lit, null);
    }

    /** @param sway what moves the lantern and what is in the jars, or null */
    CellarArt(float dp, float high, List<Item> order, Item held, boolean built, boolean lit, Sway sway) {
        this.sway = built && held == null ? sway : null;
        wares.dry = this.sway != null;
        this.held = held;
        this.built = built;
        this.dp = dp;
        density = dp * zoom(high);
        this.lit = built && lit;
        wares.lit = lit;
        middle = width / 2f;
        bottom = GROUND;
        left = 26f + WALL;
        right = width - left;
        archWidth = middle - left;
        float archHeight = Math.min((bottom - TOP) * 0.54f - WALL, archWidth * 1.02f);
        arch = new Arch(left, right, bottom, TOP + WALL + archHeight, archHeight);
        inside = bottom - TOP - WALL;
        lanternY = TOP + WALL + inside * 0.23f;
        reach = 70f * Math.max(1f, inside / 230f);
        size = 1.55f;
        int widthPx = Math.round(width * density), heightPx = Math.round(height * density);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        still = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(still);
        canvas.scale(density, density);
        if (built) {
            wall(canvas);
            ring(canvas, 0f, WALL - 2f, 1f);
            ring(canvas, WALL - 1.4f, 8f, 0.24f);
        }
        // Without anything to stand on them there are no shelves. Drawn to nowhere, so that chance goes on the same way.
        boolean bare = true;
        for (Item one : order) bare &= !built || one instanceof Sticker;
        canvas.save();
        if (bare) canvas.clipRect(0f, 0f, 0f, 0f);
        for (float shelf : new float[]{Item.UPPER, Item.LOWER}) shelf(canvas, TOP + WALL + inside * shelf);
        canvas.restore();
        furnish(order);
        plan();
        if (built) floor(canvas);
        out.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        if (held == null) {
            // On a layer of its own: what hides something takes it out of that, and leaves the wall.
            canvas.saveLayer(0f, 0f, width, height, null);
            for (Step step : steps) paint(canvas, step, null);
            canvas.restore();
            snow(canvas);
        } else {
            behind = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
            before = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
            hides = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
            Canvas back = scaled(new Canvas(behind)), front = scaled(new Canvas(before)), mask = scaled(new Canvas(hides));
            boolean passed = false;
            for (Step step : steps) {
                if (isHeld(step)) passed = true;
                else if (passed) paint(front, step, mask);
                else paint(back, step, null);
            }
            snow(front);
        }
        sides(canvas);
        for (int i = 0; this.sway != null && i < steps.size(); i++) pour(i);
        lantern = this.lit ? lantern() : null;
        fill.setShader(null);

        picture.setAlpha(Math.round(255f * SHOWS));
        stones = new BitmapShader(still, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix own = new Matrix();
        own.setScale(1f / density, 1f / density);
        stones.setLocalMatrix(own);
        glow.setShader(halo(LIGHT));
        inJars.setShader(halo(FULL));
        mist.setShader(new RadialGradient(0f, 0f, 1f, color(MIST, 0.1f), color(MIST, 0f), Shader.TileMode.CLAMP));
    }

    // --- A frame -----------------------------------------------------------------------

    /**
     * How big all of it is with this much room from top to bottom, next to {@link #HIGH}. What there is less of the vault and
     * the floor share, always in the same way: moving from one height to another is one even motion. In a very low frame its
     * ground is under the lower end.
     */
    static float scale(float high) {
        return 1f + GIVES * (high - HIGH) / (GROUND - TOP);
    }

    /** The same for this one: stickers alone stay in sight. */
    private float zoom(float high) {
        return built ? scale(high) : Math.min(scale(high), (high - 12f - TOP) / (GROUND - TOP));
    }

    /**
     * Paint it as it looks this many seconds in.
     *
     * @param wide how wide the frame is that it is in the middle of, in pixels
     * @param high and how high, which is how big it is
     */
    void draw(Canvas canvas, float now, float wide, float high) {
        float zoom = zoom(high / dp), own = density / dp;
        // At the size it was painted for each of its pixels is one of the screen's.
        boolean sharp = Math.abs(zoom - own) < 0.0003f;
        if (sharp) zoom = own;
        float start = TOP - TOP / zoom, end = start + high / dp / zoom, x = wide / 2f - middle * zoom * dp, y = TOP * dp * (1f - zoom);
        veil(high / dp, zoom);
        canvas.save();
        canvas.translate(sharp ? Math.round(x) : x, sharp ? Math.round(y) : y);
        canvas.scale(zoom * dp, zoom * dp);
        canvas.clipRect(0f, start, width, end);
        canvas.drawRect(0f, Math.max(0f, start), width, Math.min(height, end), picture);
        if (held != null) {
            canvas.saveLayerAlpha(0f, 0f, width, height, Math.round(255f * SHOWS));
            layer(canvas, behind, null);
            for (Step step : steps) if (isHeld(step)) paint(canvas, step, null);
            layer(canvas, hides, out);
            layer(canvas, before, null);
            sides(canvas);
            if (built) {
                shade(veil);
                fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
                canvas.drawRect(0f, 0f, width, height, fill);
                fill.setXfermode(null);
                fill.setShader(null);
            }
            canvas.restore();
        }
        for (Liquid one : liquids) one.draw(canvas, sway, shown(one.y));
        // Time stands still without animations.
        float step = now == drawn ? 1f : Math.max(0f, Math.min(1f, (now - drawn) / LIGHTS_UP));
        drawn = now;
        for (int i = 0; i < glows.size(); i++) {
            Glow one = glows.get(i);
            boolean light = taken == null || taken.contains(one.jar.id);
            if (one.lit < 0f) one.lit = light ? 1f : 0f;
            else one.lit = light ? Math.min(1f, one.lit + step) : Math.max(0f, one.lit - step);
            if (one.lit == 0f) continue;
            float beat = 0.5f + 0.5f * (float) Math.sin(now * (0.55f + i * 37 % 11 * 0.045f) + i * 2.4f);
            if (one.moves) {
                place(one);
                // Under the rim of the barrel it is in.
                Thing barrel = barrelOf(one.jar);
                float[] in = barrel == null ? null : pose(barrel);
                if (in != null && inside(barrel, in, one.x, one.y)[1] > -in[3] / 2f) continue;
            }
            float shows = one.lit * shown(one.y);
            glow(canvas, inJars, one.x, one.y, one.wide * TAKEN_REACH, TAKEN_GLOW * shows);
            glow(canvas, inJars, one.x, one.y, one.wide * 0.85f, (0.2f + 0.2f * beat) * shows);
            fill.setColor(color(SPARK, (0.4f + 0.35f * beat) * shows));
            canvas.drawCircle(one.x, one.y, 0.8f * size, fill);
        }
        if (lit) {
            float hook = TOP + WALL - 1f;
            canvas.save();
            canvas.rotate((float) Math.sin(now * 0.7f) * 2f - (sway == null ? 0f : sway.lantern()), middle, hook);
            glow(canvas, glow, middle, lanternY, 46f * size, 0.34f + 0.05f * (float) Math.sin(now * 1.3f));
            canvas.scale(1f / density, 1f / density);
            canvas.drawBitmap(lantern, middle * density - lantern.getWidth() / 2f, hook * density, picture);
            canvas.restore();
        }
        mist.setAlpha(Math.round(255f * Math.min(1f, shown(bottom) / 0.88f)));
        for (int i = 0; built && i < 3; i++) {
            canvas.save();
            canvas.translate(middle + (i - 1) * width * 0.24f + (float) Math.sin(now * 0.13f + i * 2) * 14f, bottom - 1f + i % 2 * 2f);
            canvas.scale(width * 0.28f, 16f);
            canvas.drawRect(-1f, -1f, 1f, 1f, mist);
            canvas.restore();
        }
        canvas.restore();
    }

    /** Whether anything in it moves with the phone. */
    boolean sways() {
        return sway != null && (lit || !liquids.isEmpty());
    }

    private Canvas scaled(Canvas canvas) {
        canvas.scale(density, density);
        return canvas;
    }

    /** Lay one of the pictures it is made of over it. */
    private void layer(Canvas canvas, Bitmap one, Paint how) {
        canvas.save();
        canvas.scale(1f / density, 1f / density);
        canvas.drawBitmap(one, 0f, 0f, how);
        canvas.restore();
    }

    /** Nothing ends all at once: in a frame this high it gets lost towards the lower end of that. */
    private void veil(float high, float zoom) {
        if (high == veiled) return;
        veiled = high;
        if (!built) {
            picture.setShader(stones);
            return;
        }
        float start = TOP - TOP / zoom;
        full = start + 0.55f * high / zoom;
        dim = Math.min(bottom - 6f, start + (high - LOST) / zoom);
        gone = Math.min(height, start + high / zoom);
        veil = new LinearGradient(0f, full, 0f, gone, new int[]{0xFF000000, color(0, DIM), 0}, new float[]{0f, (dim - full) / (gone - full), 1f},
                Shader.TileMode.CLAMP);
        picture.setShader(new ComposeShader(stones, veil, PorterDuff.Mode.DST_IN));
    }

    private static final float DIM = 0.92f;

    /** How much of something at this height is left of that, from 0 to 1. */
    private float shown(float y) {
        if (!built || y <= full) return 1f;
        return y < dim ? 1f - (1f - DIM) * (y - full) / (dim - full) : Math.max(0f, DIM * (gone - y) / (gone - dim));
    }

    /** The floor gets lost to both sides as well: it may be on a page that is wider. */
    private void sides(Canvas canvas) {
        if (!built) return;
        float side = FLOOR_FADES / width;
        shade(new LinearGradient(0f, 0f, width, 0f, new int[]{0, 0xFF000000, 0xFF000000, 0}, new float[]{0f, side, 1f - side, 1f}, Shader.TileMode.CLAMP));
        fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        canvas.drawRect(0f, bottom + 2f, width, height, fill);
        fill.setXfermode(null);
        fill.setShader(null);
    }

    private static Shader halo(int color) {
        return new RadialGradient(0f, 0f, 1f, new int[]{0xFF000000 | color, 0x61000000 | color, 0x1A000000 | color, color},
                new float[]{0f, 0.3f, 0.62f, 1f}, Shader.TileMode.CLAMP);
    }

    private static void glow(Canvas canvas, Paint glow, float x, float y, float radius, float alpha) {
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(radius, radius);
        glow.setAlpha(Math.min(255, Math.round(alpha * strong() * 255f)));
        canvas.drawRect(-1f, -1f, 1f, 1f, glow);
        canvas.restore();
    }

    // --- Stone -------------------------------------------------------------------------

    /** The bricks at the back, which only show around the lantern. */
    private void wall(Canvas canvas) {
        canvas.save();
        arch.trace(path);
        canvas.clipPath(path);
        if (lit) {
            shade(new RadialGradient(middle, lanternY, reach * 2.1f, new int[]{color(LIGHT, 0.13f), color(LIGHT, 0.05f), color(LIGHT, 0f)},
                    new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, width, height, fill);
        }
        fill.setShader(null);
        for (float y = TOP + WALL - 4f; y < bottom; ) {
            float h = 9f + random() * 4f;
            for (float x = left - random() * 16f; x < right; ) {
                float w = 13f + random() * 15f, light = light(x + w / 2f, y + h / 2f);
                float alpha = (0.012f + 0.085f * light) * (0.5f + random());
                Arch.blob(path, new float[]{x + 1f, y + 1.4f, x + w / 2f, y + 0.7f + random(), x + w - 1f, y + 1.2f, x + w - 0.6f, y + h / 2f,
                        x + w - 1.2f, y + h - 1f, x + w / 2f, y + h - 0.7f - random(), x + 1.2f, y + h - 1.2f, x + 0.6f, y + h / 2f});
                fill.setColor(color(lamplit(STONE, light * 0.7f), alpha));
                canvas.drawPath(path, fill);
                x += w;
            }
            y += h;
        }
        canvas.restore();
    }

    private static final float FLOOR_FADES = 40f;

    /** Flagstones from the foot of the vault towards the viewer, the lantern's light on the first of them. */
    private void floor(Canvas canvas) {
        float far = bottom - 46f, wide = width * 0.62f, y = bottom + 3f;
        for (float deep = 7f; y < height; deep *= 1.42f) {
            float next = Math.min(height, y + deep), at = (y - far) / (bottom - far), near = (next - far) / (bottom - far);
            float gap = 0.5f + 0.05f * deep, middleY = (y + next) / 2f;
            for (float from = -wide - random() * 20f; from < wide; ) {
                float to = from + 26f + random() * 22f, a = middle + from * at, b = middle + to * at, c = middle + to * near, d = middle + from * near;
                float side = (a + b) / 2f - middle, light = (float) Math.exp(-Math.hypot(side * 0.9f, (y - bottom) * 1.25f + 30f) / (reach * 0.95f));
                if (!lit) light *= GLOOM;
                float edge = Math.max(0f, 1f - (float) Math.pow(Math.abs(side) / (width * 0.56f), 3));
                float alpha = (0.03f + 0.26f * light) * (0.6f + random() * 0.7f) * edge;
                Arch.blob(path, new float[]{a + 0.9f * at, y + gap, (a + b) / 2f, y + gap - 0.3f + random() * 0.6f, b - 0.9f * at, y + gap,
                        (b + c) / 2f - 0.9f * at, middleY, c - 0.9f * near, next - gap, (c + d) / 2f, next - gap + 0.3f - random() * 0.8f,
                        d + 0.9f * near, next - gap, (a + d) / 2f + 0.9f * at, middleY});
                vertical(y, next, color(lamplit(STONE, light * 0.8f), alpha), color(STONE, alpha * 0.55f));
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
            float light = light(ends[0], ends[1]), own = strength * (0.75f + random() * 0.5f);
            shade(new LinearGradient(ends[0], ends[1], ends[2], ends[3],
                    new int[]{color(lamplit(STONE, light), own * (0.1f + 0.62f * light)), color(STONE, own * (0.075f + 0.28f * light)), color(STONE, own * (0.028f + 0.07f * light))},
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
            fill.setColor(color(WOOD, 0.13f));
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
        shade(new LinearGradient(0f, shelf, 0f, shelf + 4.2f, new int[]{color(lamplit(WOOD, 0.6f), lit ? 0.46f : 0.34f), color(WOOD, 0.2f), color(WOOD, 0.09f)},
                new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fill);
        line.setStrokeWidth(0.4f);
        line.setColor(color(GROOVE, 0.35f));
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
            vertical(under, under + t, color(ICICLE, 0.36f), color(SNOW, 0.12f));
            canvas.drawPath(path, fill);
        }
        fill.setShader(null);
    }

    private void snow(Canvas canvas) {
        if (!built) return;
        snow(canvas, left + 2f, 30f, 5f);
        snow(canvas, right - 1f, 40f, 7f);
        snow(canvas, middle + 8f, 26f, 2.6f);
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
        vertical(ground - h, ground + 0.4f, color(SNOW, 0.26f), color(SNOW, 0.05f));
        canvas.drawPath(path, fill);
        fill.setShader(null);
    }

    // --- What stands in it ------------------------------------------------------------------

    /** Find a place for each barrel and jar that has none of its own. */
    private void furnish(List<Item> order) {
        seed = 29;
        float barrel = left + 8f + 16f * size, ground = barrel + 49f * size + 8f;
        List<Item> jars = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            boolean last = i == 2;
            int many = last ? ON_GROUND : ON_SHELF;
            float from = last ? ground : left + 10f, slot = ((last ? right - 8f : right - 10f) - from) / many;
            for (int j = 0; j < many; j++) {
                float[] kind = KINDS[((last ? 16 : i * ON_SHELF) + j) % KINDS.length];
                float x = from + slot * (j + 0.5f) + shake() * 2.5f;
                jars.add(new Thing(FIRST + i * ON_SHELF + j, (int) kind[2], (x - middle) / archWidth, last ? 1f : i == 0 ? Item.UPPER : Item.LOWER,
                        kind[1], kind[0] / kind[1], 0.3f + random() * 0.35f));
            }
        }
        boolean automatic = false;
        for (Item one : order) automatic |= one instanceof Thing && ((Thing) one).kind == Thing.JARS;
        for (Item one : order) {
            if (!automatic || one instanceof Sticker) {
                items.add(one);
                continue;
            }
            Thing thing = (Thing) one;
            if (!thing.isBarrel()) {
                for (Item jar : jars) stand(jar, one);
            } else if (thing.id == 1) {
                stand(new Thing(1, Thing.BARREL, (barrel - middle) / archWidth, 1f, BARREL, thing.wide, 0f), one);
            } else {
                stand(new Thing(2, Thing.BARREL, (barrel + 32f * size - middle) / archWidth, 1f, BARREL * SECOND, thing.wide, 0f), one);
            }
        }
    }

    private void stand(Item made, Item instead) {
        made.layer = instead.layer;
        items.add(made);
        stands.put(made, instead);
    }

    private boolean isFull(Item barrel) {
        for (Item one : items) if (one.in != 0 && barrelOf(one) == barrel) return true;
        return false;
    }

    /** The barrel it is in, or null. That one may be gone: then it is the first. */
    private Thing barrelOf(Item one) {
        if (one.in == 0) return null;
        Thing first = null;
        for (Item other : items) {
            if (!(other instanceof Thing) || !((Thing) other).isBarrel()) continue;
            if (((Thing) other).id == one.in) return (Thing) other;
            if (first == null) first = (Thing) other;
        }
        return first;
    }

    private void plan() {
        for (Item one : items) {
            if (barrelOf(one) != null) continue;
            if (!(one instanceof Thing) || !((Thing) one).isBarrel() || !isFull(one)) {
                steps.add(new Step(one, Wares.WHOLE));
                continue;
            }
            steps.add(new Step(one, Wares.BACK));
            for (Item in : items) if (barrelOf(in) == one) steps.add(new Step(in, Wares.WHOLE));
            steps.add(new Step(one, Wares.FRONT));
        }
        // Stickers that are in a barrel stay where that would be.
        if (!built) steps.removeIf(step -> step.item instanceof Thing);
        for (int i = 0; i < steps.size(); i++) {
            Item one = steps.get(i).item;
            if (!(one instanceof Thing) || ((Thing) one).isBarrel()) continue;
            Glow glow = new Glow((Thing) one, isHeld(steps.get(i)));
            place(glow);
            // A jar behind something would go on glowing through it.
            boolean hidden = false;
            for (int j = i + 1; j < steps.size(); j++) hidden |= !isHeld(steps.get(j)) && hides(steps.get(j), glow.x, glow.y);
            if (!hidden || glow.moves) glows.add(glow);
        }
    }

    private void place(Glow glow) {
        float[] spot = pose(glow.jar);
        double turn = Math.toRadians(spot[4]);
        float down = spot[3] * Wares.GLOW;
        glow.x = spot[0] - down * (float) Math.sin(turn);
        glow.y = spot[1] + down * (float) Math.cos(turn);
        glow.wide = spot[2];
    }

    private boolean isHeld(Step step) {
        return held != null && (step.item == held || barrelOf(step.item) == held);
    }

    private boolean hides(Step step, float x, float y) {
        float[] spot = pose(step.item);
        if (spot == null) return false;
        float[] in = inside(step.item, spot, x, y);
        if (step.item instanceof Thing) {
            return ((Thing) step.item).isBarrel() && Math.abs(in[0]) < spot[2] / 2f && Math.abs(in[1]) < spot[3] / 2f;
        }
        Bitmap bitmap = Stickers.picture((Sticker) step.item);
        int column = (int) ((in[0] / spot[2] + 0.5f) * bitmap.getWidth()), row = (int) ((in[1] / spot[3] + 0.5f) * bitmap.getHeight());
        return column >= 0 && row >= 0 && column < bitmap.getWidth() && row < bitmap.getHeight() && bitmap.getPixel(column, row) >>> 24 > 90;
    }

    /** Where this point is from the middle of something, on that, however it is turned. */
    private static float[] inside(Item one, float[] spot, float x, float y) {
        float[] in = turned(x - spot[0], y - spot[1], -spot[4]);
        if (one.mirrored) in[0] = -in[0];
        return in;
    }

    private static float[] turned(float x, float y, float turn) {
        float cos = (float) Math.cos(Math.toRadians(turn)), sin = (float) Math.sin(Math.toRadians(turn));
        return new float[]{x * cos - y * sin, x * sin + y * cos};
    }

    // --- Where things are -----------------------------------------------------------------------

    /** The one in this vault for one of the list, which may stand for all the jars: null then. */
    private Item here(Item one) {
        if (items.contains(one)) return one;
        for (Map.Entry<Item, Item> each : stands.entrySet()) {
            if (each.getValue() == one && ((Thing) each.getKey()).isBarrel()) return each.getKey();
        }
        return null;
    }

    /** Its middle, how wide and how high it is, and how far it is turned; or null if it is not there. */
    float[] pose(Item item) {
        Item one = here(item);
        if (one == null) return null;
        float h = one.size * size, w;
        if (one instanceof Thing) {
            w = h * ((Thing) one).wide;
        } else {
            Bitmap bitmap = Stickers.picture((Sticker) one);
            if (bitmap == null) return null;
            w = h * bitmap.getWidth() / bitmap.getHeight();
        }
        Thing barrel = barrelOf(one);
        if (barrel == null) {
            float foot = TOP + WALL + inside * one.y;
            return new float[]{middle + one.x * archWidth, foot + stands(one) - rise(one, w, h), w, h, one.turn};
        }
        float[] in = pose(barrel), from = turned(one.x * in[2] / 2f * Wares.MOUTH, (Math.min(one.y, SUNK * h / in[3]) - 0.5f) * in[3] - h / 2f, in[4]);
        return new float[]{in[0] + from[0], in[1] + from[1], w, h, in[4] + one.turn};
    }

    /** Things stand a little deeper on a shelf or the ground than those are drawn. */
    private static float stands(Item one) {
        return !(one instanceof Thing) ? 0f : Math.abs(one.y - 1f) < 0.01f ? 1f : 0.2f;
    }

    /** How far its middle is over its foot. A jar or barrel can lie there as well. */
    private static float rise(Item one, float w, float h) {
        if (one instanceof Sticker || one.turn == 0f) return h / 2f;
        double turn = Math.toRadians(one.turn);
        return (float) (Math.abs(Math.cos(turn)) * h + Math.abs(Math.sin(turn)) * w) / 2f;
    }

    /** Where the vault itself is in a frame, from its arch down to the ground. What is in it keeps its place in there at any size. */
    void room(RectF frame, RectF out) {
        float zoom = zoom(frame.height() / dp) * dp, side = archWidth * zoom, top = frame.top + TOP * dp;
        out.set(frame.centerX() - side, top + WALL * zoom, frame.centerX() + side, top + (bottom - TOP) * zoom);
    }

    /** Which point of the drawing is at this one of a frame. */
    float[] at(RectF frame, float x, float y) {
        float zoom = zoom(frame.height() / dp) * dp;
        return new float[]{middle + (x - frame.centerX()) / zoom, TOP + (y - frame.top - TOP * dp) / zoom};
    }

    /** The numbers of the jars that are here. */
    List<Integer> jars() {
        List<Integer> all = new ArrayList<>();
        for (Item one : items) if (built && one instanceof Thing && !((Thing) one).isBarrel()) all.add(((Thing) one).id);
        return all;
    }

    /** Where in the vault this jar is, from 0 to 1 across and down, or null if it is not here. */
    float[] jar(int number) {
        for (Item one : items) {
            if (!built || !(one instanceof Thing) || ((Thing) one).isBarrel() || ((Thing) one).id != number) continue;
            float[] spot = pose(one);
            return new float[]{(spot[0] - left) / (right - left), (spot[1] - TOP - WALL) / inside};
        }
        return null;
    }

    /** The number of the jar at this point of a frame, or 0. What stands in front of one covers it. */
    int jarAt(RectF frame, float pageX, float pageY) {
        float[] at = at(frame, pageX, pageY);
        float x = at[0], y = at[1], finger = FINGER / zoom(frame.height() / dp);
        int found = 0;
        float least = Float.MAX_VALUE;
        for (int i = steps.size() - 1; i >= 0; i--) {
            Step step = steps.get(i);
            if (!(step.item instanceof Thing) || ((Thing) step.item).isBarrel()) {
                if (found == 0 && step.part != Wares.BACK && hides(step, x, y)) return 0;
                continue;
            }
            float[] spot = pose(step.item), in = inside(step.item, spot, x, y);
            float across = Math.abs(in[0]), down = Math.abs(in[1]);
            if (across > Math.max(finger, spot[2] / 2f + 2f) || down > Math.max(finger, spot[3] / 2f + 4f) || across + down >= least) continue;
            least = across + down;
            found = ((Thing) step.item).id;
        }
        return found;
    }

    /** The jars that have light in them. All others are only glass. */
    void lightUp(Set<Integer> jars) {
        taken = jars;
    }

    /** All that are at this point, the one in front first. */
    List<Item> under(float x, float y, float finger, Predicate<Item> which) {
        List<Item> all = new ArrayList<>();
        for (int i = steps.size() - 1; i >= 0; i--) {
            Item one = steps.get(i).item, listed = stands.getOrDefault(one, one);
            float[] spot = pose(one);
            if (spot == null || steps.get(i).part == Wares.BACK || all.contains(listed) || !which.test(listed)) continue;
            float[] in = inside(one, spot, x, y);
            if (Math.abs(in[0]) <= Math.max(finger, spot[2] / 2f) && Math.abs(in[1]) <= Math.max(finger, spot[3] / 2f)) all.add(listed);
        }
        return all;
    }

    /** Whether one of the two is, at least in part, in front of the other. Either may stand for all the jars. */
    boolean touch(Item one, Item other) {
        for (RectF a : boxes(one)) for (RectF b : boxes(other)) if (RectF.intersects(a, b)) return true;
        return false;
    }

    private List<RectF> boxes(Item listed) {
        List<RectF> all = new ArrayList<>();
        for (Item one : items) {
            if (!built && one instanceof Thing) continue;
            Thing barrel = barrelOf(one);
            if (one != listed && stands.get(one) != listed && (barrel == null || barrel != listed && stands.get(barrel) != listed)) continue;
            float[] spot = pose(one);
            if (spot == null) continue;
            double turn = Math.toRadians(spot[4]);
            // The corners of a picture are mostly empty.
            float wide = 0.45f * (float) (Math.abs(Math.cos(turn)) * spot[2] + Math.abs(Math.sin(turn)) * spot[3]);
            float high = 0.45f * (float) (Math.abs(Math.sin(turn)) * spot[2] + Math.abs(Math.cos(turn)) * spot[3]);
            all.add(new RectF(spot[0] - wide, spot[1] - high, spot[0] + wide, spot[1] + high));
        }
        return all;
    }

    /** The jars and barrels as they are here, each by itself. */
    List<Thing> things() {
        List<Thing> all = new ArrayList<>();
        for (Item one : items) if (one instanceof Thing) all.add((Thing) one);
        return all;
    }

    // --- Moving them ------------------------------------------------------------------------------

    /**
     * Put its middle here. Let down into the mouth of a barrel it goes into that, and out again when it is lifted
     * from it, or pulled past its side or its bottom: it is in front of it then. True if it went in or out.
     */
    boolean move(Item one, float x, float y) {
        float[] spot = pose(one);
        if (spot == null) return false;
        Thing barrel = barrelOf(one), next = into(one, spot, x, y);
        if (next != barrel) {
            // Its foot stays where it is, however much smaller or bigger it is now.
            float foot = y + spot[3] / 2f;
            release(one);
            if (next == null) {
                one.in = 0;
                Cellar.put(one, stands.getOrDefault(barrel, barrel), true);
            } else {
                squeeze(one, pose(next));
                one.in = next.id;
            }
            spot[2] *= one.size * size / spot[3];
            spot[3] = one.size * size;
            y = foot - spot[3] / 2f;
        }
        if (next == null) {
            one.moveTo((x - middle) / archWidth, (y + rise(one, spot[2], spot[3]) - TOP - WALL) / inside);
        } else {
            float[] in = pose(next), from = turned(x - in[0], y - in[1], -in[4]);
            one.moveIn(from[0] / (in[2] / 2f * Wares.MOUTH), Math.min((from[1] + spot[3] / 2f) / in[3] + 0.5f, SUNK * spot[3] / in[3]));
        }
        return next != barrel;
    }

    /** The barrel it is in with its middle here, or null. */
    private Thing into(Item one, float[] spot, float x, float y) {
        if (!built || one instanceof Thing && ((Thing) one).isBarrel()) return null;
        Thing now = barrelOf(one), best = null;
        if (now != null && takes(now, one, spot, x, y)) return now;
        for (Thing each : things()) {
            if (!each.isBarrel() || each == now || !takes(each, one, spot, x, y)) continue;
            if (best == null || Math.abs(pose(each)[0] - x) < Math.abs(pose(best)[0] - x)) best = each;
        }
        return best;
    }

    /** Whether it is in this barrel there. One that is in it already stays until it is pulled all the way past it. */
    private boolean takes(Thing barrel, Item one, float[] spot, float x, float y) {
        float[] in = pose(barrel), from = turned(x - in[0], y - in[1], -in[4]);
        float deep = (from[1] + spot[3] / 2f) / in[3] + 0.5f, side = Math.abs(from[0]) / (in[2] / 2f);
        if (barrelOf(one) == barrel) return side < 1.1f && deep > LEAVES && deep < 1.05f;
        // As high as it is in there: it may have to be smaller for that. What is lower stands in front of it.
        float sunk = deep * in[3] / (spot[3] * squeezed(one, spot, in));
        return Math.abs(in[4]) < LEANS && side < 0.75f && deep > ENTERS && deep < 0.85f && sunk < 0.9f;
    }

    /** How much smaller this has to be for that barrel's mouth: 1 if it fits as it is. */
    private static float squeezed(Item one, float[] spot, float[] in) {
        float w = one instanceof Thing ? spot[2] * 1.25f : spot[2] * foot(Stickers.picture((Sticker) one)) / 1.05f;
        return Math.max(one.lowest() / one.size, Math.min(1f, in[2] * Wares.MOUTH / w));
    }

    private void squeeze(Item one, float[] in) {
        float was = one.size, fits = squeezed(one, pose(one), in);
        if (fits >= 1f) return;
        one.resize(was * fits);
        one.before = was;
    }

    /** Out of the barrel it is as big as it was. */
    private static void release(Item one) {
        if (one.before > 0f) one.resize(one.before);
    }

    /** How wide the part of a picture is that would be in a barrel, from its middle to the farther side, for its whole width. */
    private static float foot(Bitmap bitmap) {
        Float known = FEET.get(bitmap);
        if (known != null) return known;
        int width = bitmap.getWidth(), height = bitmap.getHeight(), from = height * 3 / 5, first = width, last = 0;
        int[] row = new int[width];
        for (int y = from; y < height; y += 2) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) {
                if (row[x] >>> 24 < 90) continue;
                first = Math.min(first, x);
                last = Math.max(last, x + 1);
            }
        }
        float wide = last <= first ? 1f : Math.max(0.1f, 2f * Math.max(0.5f - first / (float) width, last / (float) width - 0.5f));
        FEET.put(bitmap, wide);
        return wide;
    }

    private Thing nearest(float x) {
        Thing best = null;
        for (Thing one : things()) {
            if (one.isBarrel() && (best == null || Math.abs(pose(one)[0] - x) < Math.abs(pose(best)[0] - x))) best = one;
        }
        return best;
    }

    /** Put it in the closest barrel, so that most of it sticks out. */
    void putIn(Item one) {
        float[] spot = pose(one);
        Thing barrel = spot == null ? null : nearest(spot[0]);
        if (barrel == null) return;
        float[] in = pose(barrel);
        squeeze(one, in);
        float high = one.size * size;
        one.in = barrel.id;
        one.moveIn((spot[0] - in[0]) / (in[2] / 2f), Math.min(0.5f, 0.42f * high / in[3]));
    }

    /** Take it out again: it is in front of the barrel then. */
    void takeOut(Item one) {
        float[] spot = pose(one);
        Thing barrel = barrelOf(one);
        if (spot == null || barrel == null) return;
        one.in = 0;
        one.turnTo(spot[4]);
        release(one);
        // On the ground, or it would be in it again as soon as it is touched.
        one.moveTo((spot[0] - middle) / archWidth, 1f);
        Cellar.put(one, stands.getOrDefault(barrel, barrel), true);
    }

    /** Let a jar or barrel down on whatever is under it: a shelf, a barrel or the ground. */
    void settle(Thing one) {
        // On the floor in front of all that it can stand anywhere.
        if (one.in != 0 || one.y > 1.02f || !items.contains(one)) return;
        float ground = 1f;
        for (float shelf : new float[]{Item.LOWER, Item.UPPER}) if (Math.abs(one.x) <= 1f && one.y <= shelf + NEAR) ground = shelf;
        for (Thing other : things()) {
            if (other == one || !other.isBarrel() || other.in != 0 || Math.abs(other.turn) > 10f || isFull(other)) continue;
            float[] in = pose(other);
            float top = other.y - in[3] / inside;
            if (Math.abs(one.x - other.x) * archWidth < in[2] * 0.4f && one.y <= top + NEAR && top < ground) ground = top;
        }
        one.y = ground;
    }

    /** Stand a new one where there is room for it, if there is any. */
    void findPlace(Thing one) {
        float half = one.size * size * one.wide / 2f / archWidth;
        for (float level : one.isBarrel() ? new float[]{1f} : new float[]{Item.UPPER, Item.LOWER, 1f}) {
            for (float x = half + 0.06f - 1f; x <= 1f - half - 0.06f; x += 0.02f) {
                boolean free = true;
                for (Thing other : things()) {
                    if (other.in != 0 || Math.abs(other.y - level) > 0.02f) continue;
                    float[] at = pose(other);
                    free &= Math.abs(other.x - x) > half + at[2] / 2f / archWidth + 0.015f;
                }
                if (!free) continue;
                one.x = x;
                one.y = level;
                return;
            }
        }
        // In front of the others then, for the user to move.
        one.x = 0f;
        one.y = 1f;
    }

    // --- Painting them ----------------------------------------------------------------------------

    /** @param mask gets what this one hides of anything behind it, or is null */
    private void paint(Canvas canvas, Step step, Canvas mask) {
        Item one = step.item;
        float[] spot = pose(one);
        if (spot == null) return;
        Thing barrel = built ? barrelOf(one) : null;
        float[] in = barrel == null ? null : pose(barrel);
        if (in != null) {
            float far = (float) Math.hypot(spot[2], spot[3]) / 2f + 2f;
            canvas.save();
            enter(canvas, in);
            if (one instanceof Thing) cut(canvas, one, spot, step.part, false);
            canvas.saveLayer(spot[0] - far, spot[1] - far, spot[0] + far, spot[1] + far, null);
        }
        if (one instanceof Sticker) {
            paint(canvas, (Sticker) one, spot);
        } else {
            if (in == null) cut(canvas, one, spot, step.part, false);
            if (in == null && mask != null) cut(mask, one, spot, step.part, true);
            canvas.save();
            canvas.translate(spot[0], spot[1]);
            canvas.rotate(spot[4]);
            wares.draw(canvas, (Thing) one, spot[2], spot[3], step.part, spot[0] < middle ? 1 : -1);
            canvas.restore();
        }
        if (in == null) return;
        canvas.save();
        canvas.translate(in[0], in[1]);
        canvas.rotate(in[4]);
        wares.sink(canvas, in[2], in[3], false);
        canvas.restore();
        canvas.restore();
        canvas.restore();
    }

    /** From here on only what is over the front of this barrel's rim. */
    private void enter(Canvas canvas, float[] barrel) {
        canvas.translate(barrel[0], barrel[1]);
        canvas.rotate(barrel[4]);
        canvas.clipPath(wares.above(barrel[2], barrel[3]));
        canvas.rotate(-barrel[4]);
        canvas.translate(-barrel[0], -barrel[1]);
    }

    /** If this is a jar, get what is in it ready to be drawn: all of its glass but what is behind something, or down in a barrel. */
    private void pour(int index) {
        Item one = steps.get(index).item;
        float[] spot = one instanceof Thing && !((Thing) one).isBarrel() ? pose(one) : null;
        if (spot == null || ((Thing) one).full <= 0f) return;
        double turn = Math.toRadians(spot[4]);
        float sin = (float) Math.abs(Math.sin(turn)), cos = (float) Math.abs(Math.cos(turn));
        float across = (spot[2] * 1.12f * cos + spot[3] * sin) / 2f + 2f, down = (spot[2] * 1.12f * sin + spot[3] * cos) / 2f + 2f;
        int x = (int) Math.floor((spot[0] - across) * density), y = (int) Math.floor((spot[1] - down) * density);
        Bitmap window = Bitmap.createBitmap((int) Math.ceil(2f * across * density), (int) Math.ceil(2f * down * density), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(window);
        canvas.translate(-x, -y);
        canvas.scale(density, density);
        Thing barrel = barrelOf(one);
        float[] in = barrel == null ? null : pose(barrel);
        canvas.save();
        if (in != null) enter(canvas, in);
        canvas.translate(spot[0], spot[1]);
        canvas.rotate(spot[4]);
        wares.glass(canvas, (Thing) one, spot[2], spot[3]);
        canvas.restore();
        if (in != null) {
            canvas.save();
            canvas.translate(in[0], in[1]);
            canvas.rotate(in[4]);
            wares.sink(canvas, in[2], in[3], true);
            canvas.restore();
        }
        for (int i = index + 1; i < steps.size(); i++) {
            Step step = steps.get(i);
            float[] there = pose(step.item);
            // Far enough away.
            if (there == null || Math.hypot(there[0] - spot[0], there[1] - spot[1]) > (Math.hypot(there[2], there[3]) + Math.hypot(spot[2], spot[3])) * 0.6f) continue;
            if (step.item instanceof Thing) {
                Thing inside = barrelOf(step.item);
                float[] around = inside == null ? null : pose(inside);
                canvas.save();
                if (around != null) enter(canvas, around);
                cut(canvas, step.item, there, step.part, false);
                canvas.restore();
            }
            canvas.saveLayer(null, out);
            paint(canvas, step, null);
            canvas.restore();
        }
        sides(canvas);
        liquids.add(new Liquid((Thing) one, spot, new RectF(x / density, y / density, (x + window.getWidth()) / density, (y + window.getHeight()) / density), window, liquids.size()));
    }

    private void cut(Canvas canvas, Item one, float[] spot, int part, boolean keep) {
        canvas.save();
        canvas.translate(spot[0], spot[1]);
        canvas.rotate(spot[4]);
        wares.cut(canvas, (Thing) one, spot[2], spot[3], part, keep);
        canvas.restore();
    }

    /**
     * The sticker itself. It has no light of its own: the lantern's falls on it from where that
     * hangs, less of it the farther away it is, and catches on the side that faces it.
     */
    private void paint(Canvas canvas, Sticker one, float[] spot) {
        float[] lamp = inside(one, spot, middle, lanternY);
        Bitmap bitmap = Stickers.picture(one);
        canvas.save();
        canvas.translate(spot[0], spot[1]);
        canvas.rotate(spot[4]);
        if (one.mirrored) canvas.scale(-1f, 1f);
        box.set(-spot[2] / 2f, -spot[3] / 2f, spot[2] / 2f, spot[3] / 2f);
        canvas.saveLayer(box, null);
        canvas.drawBitmap(inked(bitmap), null, box, sticker);
        if (!lit) {
            fill.setShader(null);
            fill.setColor(0xFF000000 | Shade.mixed(0, 0xFFFFFF, built ? UNLIT : ALONE) & 0xFFFFFF);
            fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.MULTIPLY));
            canvas.drawRect(box, fill);
            fill.setXfermode(null);
            canvas.restore();
            canvas.restore();
            return;
        }
        int[] colors = new int[6];
        float[] at = new float[colors.length];
        for (int i = 0; i < colors.length; i++) {
            at[i] = i * i / 25f;
            colors[i] = 0xFF000000 | lamplight((float) Math.exp(-3f * at[i]));
        }
        shade(new RadialGradient(lamp[0], lamp[1], reach * 3f, colors, at, Shader.TileMode.CLAMP));
        fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.MULTIPLY));
        canvas.drawRect(box, fill);

        // The rim is what of its shape is left when that moves away from the lantern a little.
        fill.setShader(null);
        fill.setColor(0xFF000000);
        fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        canvas.saveLayer(box, fill);
        sticker.setColorFilter(RIM);
        canvas.drawBitmap(bitmap, null, box, sticker);
        sticker.setColorFilter(null);
        sticker.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        float away = Math.max(1f, (float) Math.hypot(lamp[0], lamp[1]));
        canvas.translate(-lamp[0] / away * 1.1f, -lamp[1] / away * 1.1f);
        canvas.drawBitmap(bitmap, null, box, sticker);
        canvas.translate(lamp[0] / away * 1.1f, lamp[1] / away * 1.1f);
        sticker.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        canvas.drawBitmap(sharp(bitmap), null, box, sticker);
        sticker.setXfermode(null);
        shade(new RadialGradient(lamp[0], lamp[1], reach * 2.4f, new int[]{color(0, 0.6f), color(0, 0.26f), color(0, 0f)},
                new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
        fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        canvas.drawRect(box, fill);
        fill.setXfermode(null);
        fill.setShader(null);
        canvas.restore();
        canvas.restore();
        canvas.restore();
    }

    /** What is left of white with this much of the lantern's light on it. */
    private static int lamplight(float light) {
        float bright = Math.min(1f, DUSK + 0.85f * light);
        return Shade.mixed(0, Shade.mixed(0xFFFFFF, LIGHT, 0.3f * Math.min(1f, light * 1.3f)), bright) & 0xFFFFFF;
    }

    /** A picture in greys ({@link StickerFilter}) in the theme's colour. */
    static Bitmap inked(Bitmap picture) {
        Bitmap before = PAINTED.get(picture);
        if (before != null) return before;
        int[] inks = new int[256];
        for (int i = 0; i < inks.length; i++) {
            float at = i / 255f;
            inks[i] = 0xFFFFFF & (at < MIDDLE_INK ? Shade.mixed(INKS[0], INKS[1], at / MIDDLE_INK)
                    : Shade.mixed(INKS[1], INKS[2], (at - MIDDLE_INK) / (1f - MIDDLE_INK)));
        }
        int width = picture.getWidth(), height = picture.getHeight();
        int[] pixels = new int[width * height];
        picture.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int i = 0; i < pixels.length; i++) pixels[i] = pixels[i] & 0xFF000000 | inks[pixels[i] & 255];
        Bitmap made = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        PAINTED.put(picture, made);
        return made;
    }

    private static Bitmap sharp(Bitmap picture) {
        Bitmap before = SHARP.get(picture);
        if (before != null) return before;
        int width = picture.getWidth(), height = picture.getHeight();
        int[] pixels = new int[width * height];
        picture.getPixels(pixels, 0, width, 0, 0, width, height);
        float[] sharp = StickerFilter.sharp(pixels, width, height);
        int[] made = new int[sharp.length];
        for (int i = 0; i < made.length; i++) made[i] = Math.round(255f * sharp[i]) << 24;
        Bitmap mask = Bitmap.createBitmap(made, (width + 1) / 2, (height + 1) / 2, Bitmap.Config.ARGB_8888);
        SHARP.put(picture, mask);
        return mask;
    }

    /** Has everything become this colour, as much of it as there was. */
    private static ColorMatrixColorFilter only(int color) {
        float[] matrix = new float[20];
        for (int i = 0; i < 3; i++) matrix[5 * i + 4] = color >> 16 - 8 * i & 255;
        matrix[18] = 1f;
        return new ColorMatrixColorFilter(matrix);
    }

    // --- The lantern ------------------------------------------------------------------------

    /** The lantern with its rope, in a picture of its own that starts at the hook. */
    private Bitmap lantern() {
        float hook = TOP + WALL - 1f, w = 16f * size, y = lanternY - hook, x = w / 2f, s = size;
        Bitmap bitmap = Bitmap.createBitmap(Math.round(w * density), Math.round((y + 10f * s) * density), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(density, density);
        line.setColor(color(IRON, 0.4f));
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

    /** The colour of something the lantern's light falls on, if there is one. */
    private int lamplit(int color, float light) {
        return lit ? lit(color, light) : color;
    }

    /** How much of the lantern's light gets here, up to 1. */
    private float light(float x, float y) {
        if (!lit) return GLOOM;
        return (float) Math.exp(-Math.hypot(x - middle, (y - lanternY) * 0.9f) / reach);
    }

    /** The colour of stone, or wood, in that much of the lantern's light. */
    static int lit(int color, float light) {
        return lit(color, light, LIGHT);
    }

    static int lit(int color, float light, int lamp) {
        return Shade.mixed(color, lamp, Math.min(1f, light * 1.1f) * 0.75f) & 0xFFFFFF;
    }

    static int color(int rgb, float alpha) {
        // Black only takes away from the rest.
        return Math.round(Math.max(0f, Math.min(1f, rgb == 0 ? alpha : alpha * strong())) * 255f) << 24 | rgb;
    }

    /** How much more of everything shows with Vibrancy. */
    static float strong() {
        return Tint.isVivid() ? 1.35f : 1f;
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
