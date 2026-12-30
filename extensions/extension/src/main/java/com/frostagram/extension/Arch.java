package com.frostagram.extension;

import android.graphics.Path;
import android.graphics.RectF;

/** The opening of a vault: two upright sides and half an ellipse over them. In dp. */
final class Arch {

    final float left, right, bottom, spring;
    private final float middle, width, height, arc;

    /** @param spring where the sides end and the arch begins, @param height of the arch over that */
    Arch(float left, float right, float bottom, float spring, float height) {
        this.left = left;
        this.right = right;
        this.bottom = bottom;
        this.spring = spring;
        this.height = height;
        middle = (left + right) / 2f;
        width = middle - left;
        // Half the way around an ellipse, after Ramanujan.
        arc = (float) (Math.PI * (3f * (width + height) - Math.sqrt((3f * width + height) * (width + 3f * height))) / 2f);
    }

    /** From one foot to the other. */
    float length() {
        return 2f * (bottom - spring) + arc;
    }

    /** The point this far along it, from its left foot, and this far out of it. */
    void along(float[] to, int index, float at, float out) {
        float side = bottom - spring;
        if (at < side) {
            to[index] = left - out;
            to[index + 1] = bottom - at;
        } else if (at > side + arc) {
            to[index] = right + out;
            to[index + 1] = spring + at - side - arc;
        } else {
            double angle = Math.PI * (1d - (at - side) / arc);
            to[index] = middle + (float) Math.cos(angle) * (width + out);
            to[index + 1] = spring - (float) Math.sin(angle) * (height + out);
        }
    }

    void trace(Path path) {
        path.rewind();
        path.moveTo(left, bottom);
        path.lineTo(left, spring);
        path.arcTo(new RectF(left, spring - height, right, spring + height), 180f, 180f, false);
        path.lineTo(right, bottom);
        path.close();
    }

    /** A closed shape through these points without a corner in it. */
    static void blob(Path path, float[] points) {
        int n = points.length;
        path.rewind();
        path.moveTo((points[n - 2] + points[0]) / 2f, (points[n - 1] + points[1]) / 2f);
        for (int i = 0; i < n; i += 2) {
            float x = points[i], y = points[i + 1];
            path.quadTo(x, y, (x + points[(i + 2) % n]) / 2f, (y + points[(i + 3) % n]) / 2f);
        }
        path.close();
    }
}
