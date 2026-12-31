package com.frostagram.extension;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * A button in a lower corner of the Messages page: everyone's notes on the left
 * ({@link NotesButton}), the quiet chats on the right ({@link QuietChatsButton}). Only an icon:
 * no disc and no edge, so the page shows through.
 */
final class CornerButton extends ImageView {

    static final int SIZE_DP = 56;
    static final int EDGE_DP = 16;
    static final int GAP_DP = 12;

    private final String name;
    private final Glyph glyph;
    private int waiting;

    CornerButton(Context context, String name, boolean chats, Runnable action) {
        super(context);
        this.name = name;
        glyph = new Glyph(Settings.dp(context, 26), chats);
        setBackground(Settings.ripple(Settings.RIPPLE, null));
        setImageDrawable(glyph);
        setScaleType(ScaleType.CENTER);
        setContentDescription(name);
        Press.onClick(this, v -> action.run());
    }

    /** A dot on the icon while this many message requests wait. */
    void setWaiting(int requests) {
        if (requests == waiting) return;
        waiting = requests;
        glyph.dotted = requests > 0;
        setContentDescription(describe(name, requests));
        invalidate();
    }

    static String describe(String name, int requests) {
        return requests <= 0 ? name : name + ", " + requests + (requests == 1 ? " message request" : " message requests");
    }

    void addTo(ViewGroup page) {
        int size = Settings.dp(getContext(), SIZE_DP);
        page.addView(this, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.LEFT));
    }

    void remove() {
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
    }

    /** Where a button on the right ends: above the tab bar, and above Instants while those show. */
    static int lowest(ViewGroup page, int floor) {
        Context context = page.getContext();
        int bottom = lowestLeft(page, floor);
        int id = Hiders.resolveId(context, "direct_quick_snap_consumption_preview");
        View instants = id == 0 ? null : page.findViewById(id);
        if (instants != null && instants.isShown() && instants.getHeight() > 0) {
            bottom = Math.min(bottom, MessagesPage.topIn(instants, page));
        }
        return bottom;
    }

    /** And one on the left, where Instagram has nothing. */
    static int lowestLeft(ViewGroup page, int floor) {
        return floor - Settings.dp(page.getContext(), GAP_DP);
    }

    /** Keep a button in its corner, ending here. Returns where it starts, or no place at all without one. */
    static int place(CornerButton button, ViewGroup page, boolean onLeft, int bottom) {
        if (button == null || button.getParent() != page) return Integer.MAX_VALUE;
        Context context = page.getContext();
        int size = Settings.dp(context, SIZE_DP), edge = Settings.dp(context, EDGE_DP);
        int left = onLeft ? edge : page.getWidth() - size - edge, top = bottom - size;
        if (button.getTranslationX() != left) button.setTranslationX(left);
        if (button.getTranslationY() != top) button.setTranslationY(top);
        return top;
    }

    /** A chat bubble trailing two dots, or a sheet of paper with a folded corner. */
    private static final class Glyph extends Drawable {
        /** Where the dot sits and how big it is: on the bubble's upper right corner. */
        private static final float DOT_X = 20.6f, DOT_Y = 3.9f, DOT = 3.1f;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Path around = new Path();
        private final int size;
        private final boolean chats;
        boolean dotted;

        Glyph(int size, boolean chats) {
            this.size = size;
            this.chats = chats;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2f);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            int color = Tint.of(chats ? Tone.CHATS : Tone.NOTES, Shade.CYAN);
            line.setColor(color);
            dot.setColor(color);
            around.addCircle(DOT_X, DOT_Y, DOT + 2.2f, Path.Direction.CW);
            if (chats) {
                path.addRoundRect(2f, 2.5f, 22f, 16.5f, 6.5f, 6.5f, Path.Direction.CW);
                path.moveTo(7.5f, 7.7f);
                path.lineTo(16.5f, 7.7f);
                path.moveTo(7.5f, 11.4f);
                path.lineTo(13f, 11.4f);
                return;
            }
            path.moveTo(14f, 21f);
            path.lineTo(6.5f, 21f);
            path.quadTo(3f, 21f, 3f, 17.5f);
            path.lineTo(3f, 6.5f);
            path.quadTo(3f, 3f, 6.5f, 3f);
            path.lineTo(17.5f, 3f);
            path.quadTo(21f, 3f, 21f, 6.5f);
            path.lineTo(21f, 14f);
            path.close();
            path.moveTo(14f, 21f);
            path.lineTo(14f, 16.5f);
            path.quadTo(14f, 14f, 16.5f, 14f);
            path.lineTo(21f, 14f);
            path.moveTo(7.5f, 8f);
            path.lineTo(16.5f, 8f);
            path.moveTo(7.5f, 12f);
            path.lineTo(11f, 12f);
        }

        @Override
        public void draw(Canvas canvas) {
            canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(size / 24f, size / 24f);
            if (dotted) {
                canvas.drawCircle(DOT_X, DOT_Y, DOT, dot);
                // The bubble leaves some air around it.
                canvas.clipOutPath(around);
            }
            canvas.drawPath(path, line);
            if (chats) {
                canvas.drawCircle(8.2f, 19.8f, 1.6f, dot);
                canvas.drawCircle(5f, 22.7f, 0.95f, dot);
            }
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { line.setAlpha(alpha); dot.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { line.setColorFilter(filter); dot.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
