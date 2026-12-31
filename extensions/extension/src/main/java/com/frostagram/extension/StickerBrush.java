package com.frostagram.extension;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The page where the edge of a sticker is made soft, with a brush: it fades where that goes, a little more
 * each time, and comes back with the other one. What was brushed away is kept apart from the picture
 * ({@link Stickers.Brushed}), so all of it can be brought back later on as well.
 */
final class StickerBrush extends View {

    private static final int HEIGHT_DP = 400, AROUND_DP = 20, STEPS = 100, UNDOS = 12;
    /** How far the smallest and the biggest brush reach, and how much of them there is in one place while they pass it. */
    private static final float SMALL_DP = 7f, BIG_DP = 64f, SPACING = 0.2f, PASSES = 5f;
    private static final long KEEP_MS = 400L;

    /** The brush of the last time. */
    private static int sSize = 38, sStrength = 55;

    private final Sticker sticker;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), out = new Paint(Paint.FILTER_BITMAP_FLAG),
            brush = new Paint(Paint.ANTI_ALIAS_FLAG), behind = new Paint(), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix place = new Matrix();
    /** Where the sticker is. */
    private final RectF box = new RectF();
    private final Deque<Bitmap> before = new ArrayDeque<>();
    private final Runnable keep = this::keep;
    private Stickers.Brushed brushed;
    private Canvas mask;
    private boolean restores, touched, changed, sizing;
    private float lastX, lastY, atX, atY;
    private Button fade, restore, undo, clear, edges;

    static void open(Settings.Pages pages, Sticker one) {
        pages.open("Soft edge", 1, () -> CellarSettings.openStickers(pages, -1, one), (context, column) -> {
            StickerBrush view = new StickerBrush(context, one);
            column.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, HEIGHT_DP)));
            LinearLayout brushes = row(context, column);
            view.fade = button(context, brushes, "Fade", 20f, () -> view.take(false));
            view.restore = button(context, brushes, "Restore", 20f, () -> view.take(true));
            LinearLayout sliders = new LinearLayout(context);
            column.addView(sliders);
            view.slider(ThemeSettings.half(context, sliders), "Size", true);
            view.slider(ThemeSettings.half(context, sliders), "Strength", false);
            LinearLayout actions = row(context, column);
            view.edges = button(context, actions, "All edges", 18f, view::fadeEdges);
            view.undo = button(context, actions, "Undo", 18f, view::undo);
            view.clear = button(context, actions, "Clear", 18f, view::clear);
            view.take(false);
            view.follow();
            Stickers.brushed(context, one, view::show);
        });
    }

    private static LinearLayout row(Context context, LinearLayout column) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        column.addView(row);
        return row;
    }

    private static Button button(Context context, LinearLayout row, String name, float size, Runnable run) {
        Button button = Settings.plainButton(context, name, Settings.ON_SURFACE_VARIANT, size);
        button.setOnClickListener(v -> run.run());
        row.addView(button);
        return button;
    }

    private StickerBrush(Context context, Sticker sticker) {
        super(context);
        this.sticker = sticker;
        setContentDescription("Sticker to brush over");
        out.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        // All of it in the middle, and less and less towards its rim.
        int[] colors = new int[9];
        for (int i = 0; i < colors.length; i++) {
            float in = 1f - i / (colors.length - 1f);
            colors[i] = Math.round(255f * in * in * (3f - 2f * in)) << 24;
        }
        brush.setShader(new RadialGradient(0f, 0f, 1f, colors, null, Shader.TileMode.CLAMP));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Settings.dp(context, 1.5f));
        ring.setColor(Settings.PRIMARY & 0xFFFFFF | 0xB0000000);
    }

    private void slider(LinearLayout column, String name, boolean size) {
        SeekBar bar = ThemeSettings.bar(getContext(), column, name, STEPS);
        ((ThemeSettings.Track) bar.getProgressDrawable()).show(new int[]{Settings.OUTLINE_VARIANT, Settings.OUTLINE_VARIANT});
        ((ThemeSettings.Knob) bar.getThumb()).show(Settings.PRIMARY);
        bar.setProgress(size ? sSize : sStrength);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (size) sSize = progress;
                else sStrength = progress;
                invalidate();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                sizing = size;
                invalidate();
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                sizing = false;
                invalidate();
            }
        });
    }

    // --- What there is to do ------------------------------------------------------------------------

    private void take(boolean restores) {
        this.restores = restores;
        for (Button one : new Button[]{fade, restore}) {
            boolean chosen = one == (restores ? restore : fade);
            one.setSelected(chosen);
            one.setTextColor(chosen ? Settings.PRIMARY : Settings.ON_SURFACE_VARIANT);
        }
    }

    private void show(Stickers.Brushed next) {
        brushed = next;
        if (next != null) mask = new Canvas(next.gone);
        place();
        follow();
    }

    /** Which of the buttons do something now. */
    private void follow() {
        Settings.setAvailable(edges, brushed != null);
        Settings.setAvailable(undo, !before.isEmpty());
        Settings.setAvailable(clear, brushed != null && brushed.any);
    }

    /** About to change what is brushed away: this is how it was. An empty one is not worth its room. */
    private void remember() {
        if (before.size() == UNDOS) before.removeLast();
        before.push(brushed.any ? brushed.gone.copy(Bitmap.Config.ARGB_8888, false) : Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
    }

    private void undo() {
        if (brushed == null || before.isEmpty()) return;
        Bitmap was = before.pop();
        brushed.gone.eraseColor(0);
        brushed.any = was.getWidth() > 1;
        if (brushed.any) mask.drawBitmap(was, 0f, 0f, null);
        changed();
    }

    private void clear() {
        if (brushed == null) return;
        remember();
        brushed.gone.eraseColor(0);
        brushed.any = false;
        changed();
    }

    /** All around at once, as far in as the brush reaches. */
    private void fadeEdges() {
        if (brushed == null) return;
        remember();
        Bitmap picture = brushed.picture;
        int width = picture.getWidth(), height = picture.getHeight();
        int[] pixels = new int[width * height];
        picture.getPixels(pixels, 0, width, 0, 0, width, height);
        float[] stays = StickerFilter.edges(pixels, width, height, 0.12f + 0.88f * sSize / STEPS);
        for (int i = 0; i < pixels.length; i++) pixels[i] = Math.round(255f * (1f - stays[i])) << 24;
        paint.setAlpha(255);
        mask.save();
        mask.scale(brushed.scale, brushed.scale);
        mask.drawBitmap(Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888), null, brushed.part, paint);
        mask.restore();
        brushed.any = true;
        changed();
    }

    private void changed() {
        changed = true;
        follow();
        invalidate();
        removeCallbacks(keep);
        postDelayed(keep, KEEP_MS);
    }

    private void keep() {
        removeCallbacks(keep);
        if (!changed) return;
        changed = false;
        Stickers.brush(getContext(), sticker, brushed);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        keep();
    }

    // --- Touches ------------------------------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (brushed == null) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                remember();
                touched = true;
                lastX = event.getX();
                lastY = event.getY();
                stamp(lastX, lastY);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!touched) return true;
                for (int i = 0; i < event.getHistorySize(); i++) stroke(event.getHistoricalX(i), event.getHistoricalY(i));
                stroke(event.getX(), event.getY());
                break;
            default:
                if (!touched) return true;
                touched = false;
                changed();
                return true;
        }
        atX = event.getX();
        atY = event.getY();
        invalidate();
        return true;
    }

    /** From where it was last to here. */
    private void stroke(float x, float y) {
        float step = Math.max(1f, radius() * SPACING), far = (float) Math.hypot(x - lastX, y - lastY);
        for (float at = step; at <= far; at += step) stamp(lastX + (x - lastX) * at / far, lastY + (y - lastY) * at / far);
        // What is left of it counts for the next time.
        float done = far - far % step;
        if (done <= 0f) return;
        lastX += (x - lastX) * done / far;
        lastY += (y - lastY) * done / far;
    }

    private void stamp(float x, float y) {
        float scale = brushed.scale * brushed.part.width() / box.width(), reach = Math.max(0.75f, radius() * scale);
        // So much each time that one stroke comes to the strength that was chosen.
        float strength = 0.06f + 0.93f * sStrength / STEPS;
        brush.setAlpha(Math.max(2, Math.round(255f * (1f - (float) Math.pow(1f - strength, 1f / PASSES)))));
        brush.setXfermode(restores ? new PorterDuffXfermode(PorterDuff.Mode.DST_OUT) : null);
        mask.save();
        mask.translate(brushed.part.left * brushed.scale + (x - box.left) * scale, brushed.part.top * brushed.scale + (y - box.top) * scale);
        mask.scale(reach, reach);
        mask.drawCircle(0f, 0f, 1f, brush);
        mask.restore();
        if (!restores) brushed.any = true;
    }

    private float radius() {
        float at = sSize / (float) STEPS;
        return Settings.dp(getContext(), SMALL_DP + (BIG_DP - SMALL_DP) * at * at);
    }

    // --- Drawing --------------------------------------------------------------------------------------

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        place();
    }

    /** The sticker in the middle, as big as it fits. */
    private void place() {
        if (brushed == null || getWidth() == 0) return;
        float around = 2f * Settings.dp(getContext(), AROUND_DP), wide = brushed.picture.getWidth(), high = brushed.picture.getHeight();
        float scale = Math.min((getWidth() - around) / wide, (getHeight() - around) / high) / 2f;
        box.set(getWidth() / 2f - wide * scale, getHeight() / 2f - high * scale, getWidth() / 2f + wide * scale, getHeight() / 2f + high * scale);
        place.setScale(1f / brushed.scale, 1f / brushed.scale);
        place.postTranslate(-brushed.part.left, -brushed.part.top);
        place.postScale(box.width() / brushed.part.width(), box.height() / brushed.part.height());
        place.postTranslate(box.left, box.top);
        // Some light behind it, or the edge of a dark one could not be told from the page.
        int glow = Tint.of(0x1F4650) & 0xFFFFFF;
        behind.setShader(new RadialGradient(getWidth() / 2f, getHeight() / 2f, Math.max(getWidth(), getHeight()) / 2f,
                new int[]{0xFF000000 | glow, 0xC0000000 | glow, glow}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (brushed == null || behind.getShader() == null) return;
        canvas.drawRect(0f, 0f, getWidth(), getHeight(), behind);
        canvas.saveLayer(box, null);
        canvas.drawBitmap(CellarArt.inked(brushed.picture), null, box, paint);
        canvas.drawBitmap(brushed.gone, place, out);
        canvas.restore();
        if (touched) canvas.drawCircle(atX, atY, radius(), ring);
        else if (sizing) canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, radius(), ring);
    }
}
