package com.frostagram.extension;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import android.widget.FrameLayout;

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
        private static final int EDGE_DP = 16;
        /** A grey for a dark page and a light one. */
        private static final int LINE = 0x4D7D9AA2;
        private final Paint line = new Paint();
        private int fadedFor;

        Host(Context context) {
            super(context);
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
