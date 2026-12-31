package com.frostagram.extension;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

/** The page where a sticker is cropped: the picture as it was, and a frame around what stays of it. */
final class StickerCrop extends View {

    private static final int HEIGHT_DP = 440, AROUND_DP = 30, FINGER_DP = 30, CORNER_DP = 20;
    private static final int LEFT = 1, TOP = 2, RIGHT = 4, BOTTOM = 8, ALL = 15;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    /** Where the picture is, and which part of it stays, from 0 to 1. */
    private final RectF box = new RectF();
    private final float[] sides;
    private Bitmap picture;
    /** Which of the sides are being moved, and where the finger was before. */
    private int held;
    private float lastX, lastY;

    static void open(Settings.Pages pages, Sticker one) {
        pages.open("Crop", 1, () -> CellarSettings.openStickers(pages, -1, one), (context, column) -> {
            pages.part();
            StickerCrop view = new StickerCrop(context, one.crop);
            column.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, HEIGHT_DP)));
            Button use = Settings.makeButton(context, "Crop", Settings.PRIMARY, Settings.ON_PRIMARY, true);
            Settings.setAvailable(use, false);
            use.setOnClickListener(v -> {
                Settings.setAvailable(use, false);
                Stickers.crop(context, one, view.picture, view.sides.clone(), done -> {
                    // Left in the meantime.
                    if (!view.isAttachedToWindow()) return;
                    Settings.setAvailable(use, true);
                    if (done) CellarSettings.openStickers(pages, -1, one);
                    else Toast.makeText(context, "There is nothing in that part", Toast.LENGTH_SHORT).show();
                });
            });
            column.addView(use, Settings.stackedButtonParams(context, 16));
            Button whole = Settings.plainButton(context, "Whole picture", Settings.ON_SURFACE_VARIANT, 18f);
            whole.setOnClickListener(v -> view.show(Sticker.ALL));
            column.addView(whole, Settings.stackedButtonParams(context, 4));
            Stickers.source(context, one, picture -> {
                view.picture = picture;
                view.place();
                Settings.setAvailable(use, picture != null);
            });
        });
    }

    private StickerCrop(Context context, float[] crop) {
        super(context);
        sides = crop == null ? Sticker.ALL.clone() : crop.clone();
        setContentDescription("Picture with a frame to crop it");
    }

    private void show(float[] crop) {
        System.arraycopy(crop, 0, sides, 0, sides.length);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        place();
    }

    /** The picture in the middle, as big as it fits with room for a finger around it. */
    private void place() {
        if (picture == null || getWidth() == 0) return;
        float around = Settings.dp(getContext(), AROUND_DP), wide = getWidth() - 2f * around, high = getHeight() - 2f * around;
        float scale = Math.min(wide / picture.getWidth(), high / picture.getHeight());
        float halfWide = picture.getWidth() * scale / 2f, halfHigh = picture.getHeight() * scale / 2f;
        box.set(getWidth() / 2f - halfWide, getHeight() / 2f - halfHigh, getWidth() / 2f + halfWide, getHeight() / 2f + halfHigh);
        invalidate();
    }

    // --- Touches ------------------------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (picture == null) return false;
        float x = (event.getX() - box.left) / box.width(), y = (event.getY() - box.top) / box.height();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float finger = Settings.dp(getContext(), FINGER_DP);
                held = grabbed(sides, x, y, finger / box.width(), finger / box.height());
                if (held == 0) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                move(sides, held, x - lastX, y - lastY);
                lastX = x;
                lastY = y;
                invalidate();
                return true;
            default:
                held = 0;
                return true;
        }
    }

    /** What a finger here takes hold of: one side, two at a corner, all in the middle, or nothing. */
    static int grabbed(float[] sides, float x, float y, float fingerX, float fingerY) {
        if (x < sides[0] - fingerX || x > sides[2] + fingerX || y < sides[1] - fingerY || y > sides[3] + fingerY) return 0;
        // On a narrow frame both are in reach: the closer one it is.
        boolean left = Math.abs(x - sides[0]) <= Math.abs(x - sides[2]), top = Math.abs(y - sides[1]) <= Math.abs(y - sides[3]);
        // From inside less far, so that there is something left to move it by.
        float inX = Math.min(fingerX, (sides[2] - sides[0]) / 4f), inY = Math.min(fingerY, (sides[3] - sides[1]) / 4f);
        int held = 0;
        if (left ? x < sides[0] + inX : x > sides[2] - inX) held |= left ? LEFT : RIGHT;
        if (top ? y < sides[1] + inY : y > sides[3] - inY) held |= top ? TOP : BOTTOM;
        return held == 0 ? ALL : held;
    }

    /** Move these sides by that much, but not out of the picture nor over each other. */
    static void move(float[] sides, int held, float byX, float byY) {
        float least = Sticker.NARROWEST;
        if (held == ALL) {
            byX = Math.max(-sides[0], Math.min(1f - sides[2], byX));
            byY = Math.max(-sides[1], Math.min(1f - sides[3], byY));
            sides[0] += byX;
            sides[1] += byY;
            sides[2] += byX;
            sides[3] += byY;
            return;
        }
        if ((held & LEFT) != 0) sides[0] = Math.max(0f, Math.min(sides[2] - least, sides[0] + byX));
        if ((held & TOP) != 0) sides[1] = Math.max(0f, Math.min(sides[3] - least, sides[1] + byY));
        if ((held & RIGHT) != 0) sides[2] = Math.min(1f, Math.max(sides[0] + least, sides[2] + byX));
        if ((held & BOTTOM) != 0) sides[3] = Math.min(1f, Math.max(sides[1] + least, sides[3] + byY));
    }

    // --- Drawing -------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        if (picture == null) return;
        // A little lighter than the page, or the end of a dark picture could not be seen.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Tint.of(0xFF1A2F36));
        canvas.drawRect(box, paint);
        paint.setColor(0xFF000000);
        canvas.drawBitmap(picture, null, box, paint);

        float left = box.left + sides[0] * box.width(), top = box.top + sides[1] * box.height();
        float right = box.left + sides[2] * box.width(), bottom = box.top + sides[3] * box.height();
        paint.setColor(0xB8000000);
        canvas.drawRect(box.left, box.top, box.right, top, paint);
        canvas.drawRect(box.left, bottom, box.right, box.bottom, paint);
        canvas.drawRect(box.left, top, left, bottom, paint);
        canvas.drawRect(right, top, box.right, bottom, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float dp = Settings.dp(getContext(), 1);
        paint.setStrokeWidth(dp);
        paint.setColor(Settings.ON_SURFACE & 0xFFFFFF | 0x66000000);
        canvas.drawRect(left, top, right, bottom, paint);
        paint.setStrokeWidth(3f * dp);
        paint.setColor(Settings.PRIMARY);
        float longX = Math.min(CORNER_DP * dp, (right - left) / 3f), longY = Math.min(CORNER_DP * dp, (bottom - top) / 3f);
        corners(canvas, left, top, right, bottom, longX, longY, paint);
    }

    /** Only the four corners of a frame. */
    static void corners(Canvas canvas, float left, float top, float right, float bottom, float longX, float longY, Paint paint) {
        for (int i = 0; i < 4; i++) {
            float x = i % 2 == 0 ? left : right, y = i < 2 ? top : bottom;
            canvas.drawLine(x, y, x + (i % 2 == 0 ? longX : -longX), y, paint);
            canvas.drawLine(x, y, x, y + (i < 2 ? longY : -longY), paint);
        }
    }
}
