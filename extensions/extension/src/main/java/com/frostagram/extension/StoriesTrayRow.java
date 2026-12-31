package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The stories row of the Direct inbox in Cold Cellar mode: a row type of
 * Instagram's own list adapter ({@code IgRecyclerViewAdapter}), like the Notes
 * tray row or a thread.
 *
 * Instagram's row types extend an obfuscated "item definition" base class
 * (create a view holder, name the model class it shows, bind a model to a
 * holder). This class cannot name it at compile time, so the Quoicouview patch
 * makes it a subclass of that base when patching and adds the three methods
 * under the base's obfuscated names, each calling into {@link Quoicouview}:
 * {@code createStoriesRow} (in a {@link Holder}), the {@link Model} class,
 * {@code bindStoriesRow}.
 * Likewise {@link Model} is made to implement Instagram's list-model interface,
 * whose obfuscated content-equality method is bridged to
 * {@link Model#sameContentAs}.
 */
public final class StoriesTrayRow {

    public StoriesTrayRow() {}

    /** The one model of the row: there is a single stories tray. */
    public static final class Model {
        static final Model INSTANCE = new Model();

        private Model() {}

        /** Identity of the row for the adapter's list diffing. */
        public Object getKey() {
            return "frostagram_stories_tray";
        }

        /** The row's content never changes from the list's point of view: the tray updates itself. */
        public boolean sameContentAs(Object other) {
            return other instanceof Model;
        }
    }

    /**
     * The row's view holder. Instagram's holder base class is abstract and
     * obfuscated: the patch makes this its subclass and gives it a constructor
     * taking the row's view, as Instagram's own holders have.
     */
    public static final class Holder {
        private Holder() {}
    }

    static void recolor(View row) {
        if (!(row instanceof Host)) return;
        ((Host) row).fadedFor = 0;
        row.invalidate();
    }

    /** The row's view: a frame the stories tray is placed in, with a thin line under it. */
    static final class Host extends FrameLayout {
        private static final int EDGE_DP = 16, SLIDE_MS = 340;
        /** A grey for a dark page and a light one. */
        private static final int LINE = 0x4D7D9AA2;
        private final Paint line = new Paint();
        private int fadedFor;
        /** How far to the right the pictures are, and where they are going. */
        private float shift;
        private int goal;
        private boolean placed;
        private ValueAnimator slide;
        private String ownName;
        /** Names that are out of sight. */
        private final Set<View> nameless = Collections.newSetFromMap(new WeakHashMap<>());

        Host(Context context) {
            super(context);
        }

        /** The tray's own list of pictures. */
        ViewGroup tray() {
            View frame = getChildAt(0);
            if (!(frame instanceof ViewGroup)) return null;
            for (int i = 0; i < ((ViewGroup) frame).getChildCount(); i++) {
                View child = ((ViewGroup) frame).getChildAt(i);
                if (child instanceof ViewGroup && child.getVisibility() == VISIBLE) return (ViewGroup) child;
            }
            return null;
        }

        /**
         * Your own story is in the middle, over the cellar, while nobody else's is there, and slides
         * to the left once somebody's is. Called before every frame.
         */
        void balance() {
            ViewGroup tray = tray();
            if (tray == null || getWidth() == 0) return;
            leaveOutOwnName(tray);
            int left = Integer.MAX_VALUE, right = 0, pictures = tray.getChildCount();
            for (int i = 0; i < pictures; i++) {
                left = Math.min(left, tray.getChildAt(i).getLeft());
                right = Math.max(right, tray.getChildAt(i).getRight());
            }
            int others = QuietStories.othersCount(), next = shift(others, pictures, getWidth(), left, right, goal);
            if (next != goal) {
                goal = next;
                if (slide != null) slide.cancel();
                // Where they belong at first is no movement.
                if (placed && ValueAnimator.areAnimatorsEnabled()) {
                    slide = ValueAnimator.ofFloat(shift, goal).setDuration(SLIDE_MS);
                    slide.setInterpolator(new DecelerateInterpolator(2f));
                    slide.addUpdateListener(at -> {
                        shift = (float) at.getAnimatedValue();
                        invalidate();
                    });
                    slide.start();
                } else {
                    shift = goal;
                }
            }
            placed |= others >= 0 && pictures > 0;
            if (getChildAt(0).getTranslationX() != shift) getChildAt(0).setTranslationX(shift);
        }

        /**
         * Your own picture needs nothing under it that says whose it is. Its place in the row is the
         * first one, but its view is another person's after some scrolling, so it is told by its words.
         */
        private void leaveOutOwnName(ViewGroup tray) {
            int id = Hiders.resolveId(getContext(), "username");
            if (id == 0) return;
            if (QuietStories.isOwnFirst() && !tray.canScrollHorizontally(-1)) {
                View first = null;
                for (int i = 0; i < tray.getChildCount(); i++) {
                    View picture = tray.getChildAt(i);
                    if (first == null || picture.getLeft() < first.getLeft()) first = picture;
                }
                View name = first == null ? null : first.findViewById(id);
                if (name instanceof TextView && ((TextView) name).length() > 0) ownName = ((TextView) name).getText().toString();
            }
            for (int i = 0; ownName != null && i < tray.getChildCount(); i++) {
                View name = tray.getChildAt(i).findViewById(id);
                if (!(name instanceof TextView)) continue;
                boolean own = ownName.contentEquals(((TextView) name).getText());
                if (own && name.getVisibility() == VISIBLE) {
                    name.setVisibility(INVISIBLE);
                    nameless.add(name);
                } else if (!own && nameless.remove(name)) {
                    name.setVisibility(VISIBLE);
                }
            }
        }

        /** How far that is for what reaches from left to right in a row this wide. */
        static int shift(int others, int pictures, int width, int left, int right, int before) {
            // Not read yet, or between two lists: it stays.
            if (others < 0 || pictures == 0) return before;
            return others > 0 || pictures > 1 ? 0 : Math.max(0, (width - left - right) / 2);
        }

        /** The tray goes back to where Instagram has it. */
        @Override
        public void onViewRemoved(View child) {
            super.onViewRemoved(child);
            if (slide != null) slide.cancel();
            child.setTranslationX(0f);
            shift = goal = 0;
            placed = false;
            for (View name : nameless) name.setVisibility(VISIBLE);
            nameless.clear();
        }

        /** It parts the stories from the chats, and gets lost towards the edges. */
        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (getChildCount() == 0) return;
            int edge = Settings.dp(getContext(), EDGE_DP), width = getWidth();
            if (fadedFor != width) {
                fadedFor = width;
                int grey = Tint.of(Tone.TRAY, LINE), clear = grey & 0xFFFFFF;
                line.setShader(new LinearGradient(edge, 0f, width - edge, 0f, new int[]{clear, grey, grey, clear},
                        new float[]{0f, 0.18f, 0.82f, 1f}, Shader.TileMode.CLAMP));
            }
            float thick = Math.max(1f, getResources().getDisplayMetrics().density * 0.75f);
            canvas.drawRect(edge, getHeight() - thick, width - edge, getHeight(), line);
        }
    }
}
