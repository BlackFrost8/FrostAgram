package com.frostagram.extension;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * What is in a jar that moves with the phone ({@link Sway}). {@link Wares} leaves that one empty, and this fills it anew in
 * every frame: level with the ground, however the phone and the jar are turned, and always as much of it.
 */
final class Liquid {

    private static final int POINTS = 20;

    final float y;
    private final float x, w, h, full, turn, far;
    private final int kind;
    /** Where it is, and what can be seen of it there. */
    private final RectF box;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), seen = new Paint(Paint.FILTER_BITMAP_FLAG), layer = new Paint();
    private final Path path = new Path(), top = new Path();

    /**
     * @param spot the jar's middle, how wide and how high it is, and how far it is turned
     * @param window what of it is not behind something, as big as the box and with nothing along its border
     */
    Liquid(Thing jar, float[] spot, RectF box, Bitmap window, int kind) {
        x = spot[0];
        y = spot[1];
        w = spot[2];
        h = spot[3];
        turn = spot[4];
        full = jar.full;
        this.box = box;
        this.kind = kind;
        far = (float) Math.hypot(w, h) * 0.6f;
        int filling = CellarArt.FULL;
        fill.setShader(new LinearGradient(0f, 0f, 0f, h * full, new int[]{CellarArt.color(filling, 0.2f), CellarArt.color(filling, 0.09f), CellarArt.color(filling, 0.17f)},
                new float[]{0f, 0.06f, 1f}, Shader.TileMode.CLAMP));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(0.7f);
        line.setColor(CellarArt.color(filling, 0.34f));
        // Reaches past the box, so that nothing is left at its border.
        BitmapShader shader = new BitmapShader(window, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix place = new Matrix();
        place.setRectToRect(new RectF(0f, 0f, window.getWidth(), window.getHeight()), box, Matrix.ScaleToFit.FILL);
        shader.setLocalMatrix(place);
        seen.setShader(shader);
        seen.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    /**
     * How far under the middle of a jar its surface is, measured straight down, so that as much of the jar is under it as
     * is full.
     *
     * @param angle how far the jar is turned against the ground, in degrees
     */
    static float level(float w, float h, float full, float angle) {
        double turn = Math.toRadians(angle);
        float a = w * (float) Math.abs(Math.sin(turn)), b = h * (float) Math.abs(Math.cos(turn)), less = Math.min(a, b), more = Math.max(a, b);
        // Up to its lowest and from its highest corner on it gets wider and narrower, in between it is as wide everywhere.
        float corner = less / (2f * more), deep;
        if (full < corner) deep = (float) Math.sqrt(2f * full * less * more);
        else if (full > 1f - corner) deep = less + more - (float) Math.sqrt(2f * (1f - full) * less * more);
        else deep = full * more + less / 2f;
        return (less + more) / 2f - deep;
    }

    /** @param shows how much of it, from 0 to 1 */
    void draw(Canvas canvas, Sway sway, float shows) {
        if (shows <= 0f) return;
        layer.setAlpha(Math.round(255f * CellarArt.SHOWS * shows));
        float angle = sway.liquid(kind), high = sway.wave(kind) * w * 0.09f;
        canvas.saveLayer(box, layer);
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(-angle);
        canvas.translate(0f, level(w, h, full, turn + angle));
        top.rewind();
        for (int i = 0; i <= POINTS; i++) {
            float at = (i / (float) POINTS - 0.5f) * 2f, up = high * (float) Math.cos(at * Math.PI * 2f * far / w);
            if (i == 0) top.moveTo(at * far, up);
            else top.lineTo(at * far, up);
        }
        path.set(top);
        path.lineTo(far, 3f * far);
        path.lineTo(-far, 3f * far);
        path.close();
        canvas.drawPath(path, fill);
        canvas.drawPath(top, line);
        canvas.restore();
        canvas.drawRect(box.left - 1f, box.top - 1f, box.right + 1f, box.bottom + 1f, seen);
        canvas.restore();
    }
}
