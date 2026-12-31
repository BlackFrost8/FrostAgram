package com.frostagram.extension;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/**
 * A card over the darkened Messages page, above the bottom bar: everyone's notes
 * ({@link NotesButton}), the quiet chats ({@link QuietChatsButton}) or the day
 * ({@link TodaySheet}). One at a time. A tap beside it, its
 * cross and Back all close it.
 *
 * It lies in the page rather than in a window of its own, so that what Instagram draws in
 * it finds the page around it.
 */
class PageSheet extends FrameLayout {

    private static final int SCRIM = 0x99000000;
    private static final int FADE_DP = 96;
    private static final long OPEN_MS = 260L;
    private static final long CLOSE_MS = 150L;

    private static PageSheet sOpen;
    /** The space to leave under the card, for the bottom bar. */
    private static int sFloor;

    private final Paint scrim = new Paint(Paint.DITHER_FLAG);
    private final LinearLayout card;
    /** What the card shows, under its title. */
    final LinearLayout body;
    /** Stops listening for the back gesture, which works without a page around the card too. */
    private Runnable back;
    private boolean closing;

    /** @param scrolls whether the content is ours, and may scroll when the page is too short */
    PageSheet(Context context, String name, boolean scrolls) {
        super(context);
        setWillNotDraw(false);
        setClickable(true);
        setOnClickListener(v -> close());
        setContentDescription("Close " + name.toLowerCase(java.util.Locale.ROOT));

        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Glass.panel(context, Settings.CORNER_CARD));
        card.setClipToOutline(true);
        card.setClickable(true);

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Settings.dp(context, 20), Settings.dp(context, 8), Settings.dp(context, 8), 0);
        TextView title = new TextView(context);
        title.setText(name);
        Settings.titleLarge(title);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView done = new ImageView(context);
        done.setImageDrawable(Settings.igIcon(context, Settings.ON_SURFACE_VARIANT,
                "instagram_x_pano_outline_24", "instagram_x_outline_24"));
        done.setScaleType(ImageView.ScaleType.CENTER);
        done.setContentDescription("Close");
        done.setBackground(Settings.ripple(Settings.RIPPLE, null));
        Press.on(done);
        done.setOnClickListener(v -> close());
        header.addView(done, new LinearLayout.LayoutParams(Settings.dp(context, 48), Settings.dp(context, 48)));
        card.addView(header);

        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, Settings.dp(context, 14));
        View content = body;
        if (scrolls) {
            ScrollView scroll = new ScrollView(context);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(body);
            content = scroll;
        }
        card.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.leftMargin = lp.rightMargin = Settings.dp(context, 12);
        lp.topMargin = Settings.dp(context, 12);
        lp.bottomMargin = sFloor;
        addView(card, lp);
        setFocusableInTouchMode(true);
    }

    /** Keep a tall card this far from the top of the page. */
    void leaveAbove(int space) {
        ((FrameLayout.LayoutParams) card.getLayoutParams()).topMargin = space;
    }

    static boolean isOpen() {
        return sOpen != null;
    }

    /** Show it on the page, growing from its lower edge: from 0, the left corner, to 1, the right one. */
    void open(ViewGroup page, float from) {
        closeNow();
        page.addView(this, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sOpen = this;
        showButtons(page, false);
        // Android 13's back gesture, and the back key before it.
        if (Build.VERSION.SDK_INT >= 33) back = Back.register(this);
        requestFocus();
        setAlpha(0f);
        animate().alpha(1f).setDuration(CLOSE_MS).start();
        card.setScaleX(0.86f);
        card.setScaleY(0.86f);
        card.post(() -> {
            card.setPivotX(card.getWidth() * from);
            card.setPivotY(card.getHeight());
            card.animate().scaleX(1f).scaleY(1f).setDuration(OPEN_MS)
                    .setInterpolator(new PathInterpolator(0.2f, 1.1f, 0.4f, 1f)).start();
        });
    }

    void close() {
        if (closing) return;
        closing = true;
        forgetBack();
        showButtons((ViewGroup) getParent(), true);
        card.animate().scaleX(0.9f).scaleY(0.9f).setDuration(CLOSE_MS).start();
        animate().alpha(0f).setDuration(CLOSE_MS).withEndAction(() -> {
            if (sOpen == this) closeNow();
        }).start();
    }

    /** Without a movement, as when the page is no longer on screen. */
    static void closeNow() {
        final PageSheet sheet = sOpen;
        sOpen = null;
        if (sheet == null) return;
        sheet.forgetBack();
        sheet.animate().cancel();
        showButtons((ViewGroup) sheet.getParent(), true);
        sheet.onGone();
        // Not from within a layout or drawing pass, which may be what found the page gone.
        new Handler(Looper.getMainLooper()).post(() -> {
            if (sheet.getParent() instanceof ViewGroup) ((ViewGroup) sheet.getParent()).removeView(sheet);
        });
    }

    /** The buttons in the page's corners would shine through the card. */
    private static void showButtons(ViewGroup page, boolean show) {
        for (int i = 0; page != null && i < page.getChildCount(); i++) {
            View button = page.getChildAt(i);
            if (button instanceof CornerButton) button.animate().alpha(show ? 1f : 0f).setDuration(CLOSE_MS).start();
        }
    }

    /** Instagram may build the page anew under an open card, which is then on none. */
    static void keepOn(ViewGroup page) {
        if (sOpen != null && sOpen.getParent() != page) closeNow();
    }

    void onGone() {
    }

    static void setFloor(int space) {
        sFloor = space;
        PageSheet sheet = sOpen;
        if (sheet == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sheet.card.getLayoutParams();
        if (lp.bottomMargin == space) return;
        lp.bottomMargin = space;
        sheet.card.setLayoutParams(lp);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        // The status bar over the page stays as light as it was: fade towards it.
        scrim.setShader(new LinearGradient(0f, 0f, 0f, Settings.dp(getContext(), FADE_DP),
                0, SCRIM, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawRect(0f, 0f, getWidth(), getHeight(), scrim);
    }

    /** Back closes the card, unless something Instagram opened over it is in front. */
    private void onBack() {
        Activity activity = Activities.unwrap(getContext());
        if (activity != null && isCovered()) activity.onBackPressed();
        else close();
    }

    private boolean isCovered() {
        int id = Hiders.resolveId(getContext(), "bottom_sheet_container");
        View over = id == 0 ? null : getRootView().findViewById(id);
        return over instanceof ViewGroup && over.isShown() && ((ViewGroup) over).getChildCount() > 0;
    }

    private void forgetBack() {
        if (back != null) back.run();
        back = null;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) onBack();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** Apart from {@link PageSheet}, since these types do not exist before Android 13. */
    private static final class Back {
        static Runnable register(PageSheet sheet) {
            OnBackInvokedDispatcher dispatcher = sheet.findOnBackInvokedDispatcher();
            if (dispatcher == null) return null;
            OnBackInvokedCallback callback = sheet::onBack;
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }
}
