package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * A short look around for somebody new, before {@link Onboarding} points at the button that opens the settings:
 * what Cold Cellar is, where a quiet chat goes, and a colour to pick. A picture that moves ({@link TutorialStage})
 * and a line or two on each page, no more. What is switched on or picked there is real, and everything can be
 * changed later. The About page opens it again.
 */
final class Tutorial extends LinearLayout {

    private static final int PER_ROW = 6;
    private static final long LEAVES_MS = 130L, COMES_MS = 260L, TURNS_MS = 460L, LIGHTS_MS = 650L;
    private static final int SLIDE_DP = 24, SWIPE_DP = 36, WORDS_DP = 340;
    /** The lantern on the first page is a big one. */
    private static final float LANTERN = 1.9f;

    private final Activity activity;
    private final Dialog dialog;
    /** Shown by itself, as opposed to from the settings, which restart Instagram when they are left. */
    private final boolean first;
    private final Runnable then;
    /** Whether it is a new installation, still in the colours that come with it. */
    private final boolean fresh;

    private final LinearLayout middle;
    private final FrameLayout scene, words;
    private final TutorialStage stage;
    private final Lantern lantern;
    private final Lamps lamps;
    private final Button skip, next;
    private final List<LinearLayout> pages = new ArrayList<>();
    private final List<TextView> titles = new ArrayList<>(), bodies = new ArrayList<>();
    private final List<ThemeSettings.Spot> spots = new ArrayList<>();
    private CellarSwitch cellarSwitch;

    private int page;
    private float at;
    private ValueAnimator turn;
    /** Whether Cold Cellar is to be on. Only kept at the end, so that nothing changes behind this in the meantime. */
    private boolean cellar = Config.isQuoicouviewEnabled();
    private boolean over;
    private float downX, downY;
    private boolean swipes;

    /**
     * @param then what to do once it is gone, unless that restarts Instagram
     * @return whether it is on the screen
     */
    static boolean show(Activity activity, boolean first, Runnable then) {
        try {
            if (activity.isFinishing() || activity.isDestroyed()) return false;
            Tutorial[] tutorial = new Tutorial[1];
            Dialog dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar) {
                /** One page back, and from the first one out of it. */
                @Override
                @SuppressWarnings("deprecation")
                public void onBackPressed() {
                    if (tutorial[0].page > 0) tutorial[0].open(tutorial[0].page - 1);
                    else tutorial[0].finish();
                }
            };
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            tutorial[0] = new Tutorial(activity, dialog, first, then);
            dialog.setContentView(tutorial[0]);
            dialog.setCanceledOnTouchOutside(false);
            Settings.styleWindow(dialog, Color.TRANSPARENT, 0f);
            tutorial[0].setAlpha(0f);
            dialog.setOnShowListener(d -> tutorial[0].animate().alpha(1f).setDuration(COMES_MS).start());
            dialog.show();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private Tutorial(Activity activity, Dialog dialog, boolean first, Runnable then) {
        super(activity);
        this.activity = activity;
        this.dialog = dialog;
        this.first = first;
        this.then = then;
        fresh = first && Tint.now().isSame(FirstRun.look());
        setOrientation(VERTICAL);
        setBackground(Frost.page(Settings.SURFACE));
        Settings.applyPageInsets(this, 12, 0, 620);

        middle = new LinearLayout(activity);
        middle.setOrientation(VERTICAL);
        middle.setGravity(Gravity.CENTER_VERTICAL);
        addView(middle, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        scene = new FrameLayout(activity);
        stage = new TutorialStage(activity);
        stage.setLit(cellar);
        scene.addView(stage);
        lantern = new Lantern(activity, false);
        lantern.setScaleX(LANTERN);
        lantern.setScaleY(LANTERN);
        scene.addView(lantern, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Settings.dp(activity, Lantern.HEIGHT_DP), Gravity.CENTER));
        words = new FrameLayout(activity);
        middle.addView(scene);
        middle.addView(words);
        arrange(false);

        buildPages();

        FrameLayout actions = new FrameLayout(activity);
        LayoutParams actionsLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        actionsLp.setMargins(0, Settings.dp(activity, 8), 0, Settings.dp(activity, 4));
        addView(actions, actionsLp);
        skip = Settings.plainButton(activity, "Skip", Settings.ON_SURFACE_VARIANT, 18f);
        skip.setOnClickListener(v -> finish());
        actions.addView(skip, foot(Gravity.START));
        lamps = new Lamps(activity);
        actions.addView(lamps, new FrameLayout.LayoutParams(Settings.dp(activity, Lamps.APART_DP * pages.size()),
                Settings.dp(activity, 24), Gravity.CENTER));
        next = Settings.plainButton(activity, "Next", Settings.PRIMARY, 22f);
        next.setOnClickListener(v -> {
            if (page + 1 < pages.size()) open(page + 1);
            else finish();
        });
        actions.addView(next, foot(Gravity.END));
        say();

        // It is dark until the lantern burns.
        postDelayed(() -> lantern.setLit(true), LIGHTS_MS);
    }

    private static FrameLayout.LayoutParams foot(int side) {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                side | Gravity.CENTER_VERTICAL);
    }

    // --- The pages ------------------------------------------------------------------------------

    private void buildPages() {
        TextView name = title(addPage(), Project.NAME);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f);

        LinearLayout cold = addPage();
        title(cold, "Cold Cellar");
        body(cold, "Messages become the main page, with stories on top. Home and Reels are hidden.");
        cold.addView(buildSwitch(), centered());

        LinearLayout quiet = addPage();
        title(quiet, "Quiet chats");
        body(quiet, QuietChats.isEveryone() ? "All chats rest in the cellar until they have a new message. The button at the lower right lists them."
                : "A chat you make quiet rests in the cellar and comes back with a new message.");

        if (!Tint.isAvailable()) return;
        LinearLayout color = addPage();
        title(color, "Your color");
        for (int i = 0; i < ThemeSettings.COLORS.length; i += PER_ROW) {
            LinearLayout row = new LinearLayout(activity);
            for (int j = i; j < i + PER_ROW; j++) {
                ThemeSettings.Spot spot = new ThemeSettings.Spot(activity, Shade.readable(ThemeSettings.COLORS[j]));
                spot.setContentDescription(ThemeSettings.NAMES[j]);
                spot.follow(Tint.color());
                spot.setOnClickListener(v -> {
                    pick(spot.color);
                    recolor();
                });
                spots.add(spot);
                row.addView(spot, new LayoutParams(0, Settings.dp(activity, 54), 1f));
            }
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            if (i == 0) lp.topMargin = Settings.dp(activity, 4);
            color.addView(row, lp);
        }
    }

    /** What has a colour of its own by now keeps it, unless that only came with the colours of a new installation. */
    private void pick(int color) {
        if (fresh && color == FirstRun.look().color) {
            Tint.take(FirstRun.look());
            return;
        }
        Tint.show(color, fresh);
        Tint.save();
    }

    private LinearLayout addPage() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        if (!pages.isEmpty()) column.setVisibility(INVISIBLE);
        pages.add(column);
        words.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return column;
    }

    private TextView title(LinearLayout column, String text) {
        TextView title = new TextView(activity);
        title.setText(text);
        Settings.headline(title);
        title.setTextColor(Settings.TITLE);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        title.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        column.addView(title);
        titles.add(title);
        return title;
    }

    private void body(LinearLayout column, String text) {
        TextView body = new TextView(activity);
        body.setText(text);
        Settings.body(body);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setMaxWidth(Settings.dp(activity, WORDS_DP));
        LayoutParams lp = centered();
        lp.topMargin = Settings.dp(activity, 8);
        column.addView(body, lp);
        bodies.add(body);
    }

    private static LayoutParams centered() {
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    private View buildSwitch() {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER);
        row.setPadding(Settings.dp(activity, 12), 0, 0, 0);
        TextView label = new TextView(activity);
        label.setText(cellar ? "On" : "Off");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        label.setTextColor(Settings.ON_SURFACE);
        label.setTypeface(Settings.typeface(activity, Settings.MEDIUM));
        row.addView(label);
        cellarSwitch = new CellarSwitch(activity);
        cellarSwitch.setChecked(cellar);
        cellarSwitch.setContentDescription("Cold Cellar");
        cellarSwitch.setOnCheckedChangeListener((button, on) -> {
            cellar = on;
            label.setText(on ? "On" : "Off");
            stage.setLit(on);
            say();
        });
        row.addView(cellarSwitch);
        row.setOnClickListener(v -> cellarSwitch.toggle());
        // The permanent lock may rule it out.
        if (!Config.isQuoicouviewAvailable()) Settings.greyOut(row);
        return row;
    }

    // --- From one to the next -------------------------------------------------------------------------

    private void open(int to) {
        if (over || to < 0 || to >= pages.size() || to == page) return;
        int slide = Settings.dp(activity, SLIDE_DP) * (to > page ? 1 : -1);
        for (int i = 0; i < pages.size(); i++) {
            View one = pages.get(i);
            one.animate().cancel();
            if (i == to) {
                one.setVisibility(VISIBLE);
                one.setAlpha(0f);
                one.setTranslationX(slide);
                one.animate().alpha(1f).translationX(0f).setStartDelay(LEAVES_MS / 2).setDuration(COMES_MS)
                        .setInterpolator(new DecelerateInterpolator(2f)).withEndAction(null).start();
            } else if (i == page) {
                one.animate().alpha(0f).translationX(-slide).setStartDelay(0L).setDuration(LEAVES_MS)
                        .withEndAction(() -> one.setVisibility(INVISIBLE)).start();
            } else {
                one.setVisibility(INVISIBLE);
            }
        }
        page = to;
        stage.open(to);
        if (turn != null) turn.cancel();
        turn = ValueAnimator.ofFloat(at, to).setDuration(TURNS_MS);
        turn.setInterpolator(new DecelerateInterpolator(1.6f));
        turn.addUpdateListener(animator -> turnTo((float) animator.getAnimatedValue()));
        turn.start();
        say();
    }

    private void turnTo(float now) {
        at = now;
        stage.turnTo(now);
        lamps.invalidate();
        // The big lantern goes up into the dark, and the one in the cellar takes over.
        float gone = Math.min(1f, now);
        lantern.setAlpha(1f - gone);
        lantern.setTranslationY(-gone * Settings.dp(activity, 60));
        lantern.setVisibility(gone < 1f ? VISIBLE : INVISIBLE);
    }

    /** What the buttons say on this page. */
    private void say() {
        // Called once from the switch while the page is being built.
        if (next == null) return;
        boolean last = page == pages.size() - 1;
        skip.setVisibility(last ? INVISIBLE : VISIBLE);
        next.setText(!last ? "Next" : first && restarts() ? "Restart" : "Done");
        lamps.setContentDescription("Page " + (page + 1) + " of " + pages.size());
        if (Build.VERSION.SDK_INT >= 28) setAccessibilityPaneTitle(titles.get(page).getText());
    }

    private boolean restarts() {
        return cellar != Config.isQuoicouviewEnabled() || Config.isRestartPending();
    }

    private void recolor() {
        for (TextView title : titles) title.setTextColor(Settings.TITLE);
        for (TextView body : bodies) body.setTextColor(Settings.ON_SURFACE_VARIANT);
        for (ThemeSettings.Spot spot : spots) spot.follow(Tint.color());
        ((TextView) ((ViewGroup) cellarSwitch.getParent()).getChildAt(0)).setTextColor(Settings.ON_SURFACE);
        cellarSwitch.repaint();
        skip.setTextColor(Settings.ON_SURFACE_VARIANT);
        next.setTextColor(Settings.PRIMARY);
        lantern.repaint();
        stage.recolor();
        lamps.invalidate();
        say();
    }

    /** Seen to the end, or enough of it. */
    private void finish() {
        if (over) return;
        over = true;
        Config.setTutorialDone();
        // It has just been here.
        Config.setQuoicouviewIntroShown();
        if (cellar != Config.isQuoicouviewEnabled()) {
            Config.setBlocked("quoicouview_mode", cellar);
            Config.setNeedsRestart();
        }
        dialog.dismiss();
        if (first && Config.isRestartPending()) CacheCleaner.clearAndRestart(activity);
        else then.run();
    }

    /** Taken off the screen with Instagram's own window: another try is up to whoever showed it. */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (turn != null) turn.cancel();
        if (over) return;
        over = true;
        then.run();
    }

    // --- Room ---------------------------------------------------------------------------------------------

    /** The words are under the picture, or next to it on a wide screen. */
    private void arrange(boolean wide) {
        middle.setOrientation(wide ? HORIZONTAL : VERTICAL);
        scene.setLayoutParams(wide ? new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f) : new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        words.setLayoutParams(wide ? new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f) : new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        boolean wide = MeasureSpec.getSize(widthSpec) > MeasureSpec.getSize(heightSpec);
        if (wide != (middle.getOrientation() == HORIZONTAL)) arrange(wide);
        super.onMeasure(widthSpec, heightSpec);
    }

    // --- Swiping ------------------------------------------------------------------------------------------------

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            swipes = false;
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            float x = Math.abs(event.getX() - downX), y = Math.abs(event.getY() - downY);
            swipes |= x > 2 * ViewConfiguration.get(activity).getScaledTouchSlop() && x > 1.5f * y;
        }
        return swipes;
    }

    /** What begins on none of the buttons comes here as well. */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            float x = event.getX() - downX, y = event.getY() - downY;
            if (Math.abs(x) > Settings.dp(activity, SWIPE_DP) && Math.abs(x) > 1.5f * Math.abs(y)) open(page + (x < 0 ? 1 : -1));
        }
        return true;
    }

    /** One for each page: the one you are on burns. */
    private final class Lamps extends View {
        static final int APART_DP = 16;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Lamps(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density;
            canvas.scale(density, density);
            for (int i = 0; i < pages.size(); i++) {
                float light = Math.max(0f, 1f - Math.abs(at - i)), x = APART_DP * (i + 0.5f), y = getHeight() / density / 2f;
                paint.setColor(Settings.OUTLINE);
                canvas.drawCircle(x, y, 2.4f, paint);
                paint.setColor(Settings.PRIMARY);
                paint.setAlpha(Math.round(60f * light));
                canvas.drawCircle(x, y, 7f, paint);
                paint.setAlpha(Math.round(255f * light));
                canvas.drawCircle(x, y, 2.4f + 1.4f * light, paint);
            }
        }
    }
}
