package com.frostagram.extension;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The layers of the cellar as a list, the one in front at the top. A row dragged by its grip takes what it
 * stands for further to the front or to the back ({@link Cellar#put}). What is in a barrel is right under
 * that, and only changes places with the rest in there. Jars that nothing touches are not listed: it makes
 * no difference where those are.
 */
final class LayerSettings {

    private static final float VAULT = 0.55f;
    /** How close to an end of the page the list goes on by itself, and how far each time. */
    private static final int EDGE_DP = 64, SCROLL_DP = 7;
    private static final long SCROLL_MS = 16L, MOVE_MS = 140L;

    private final Context context;
    private final Settings.Pages pages;
    private final boolean stickers;
    private final Vault vault;
    private final LinearLayout list;
    private final List<Row> rows = new ArrayList<>();

    private static final class Row {
        final Item item;
        final View view;

        Row(Item item, View view) {
            this.item = item;
            this.view = view;
        }
    }

    /** @param stickers whether this comes from their page, and goes back to that */
    static void open(Settings.Pages pages, Item chosen, boolean stickers) {
        LayerSettings[] page = new LayerSettings[1];
        pages.open("Layers", 1, () -> {
            Item one = page[0].vault.chosen();
            CellarSettings.open(pages, -1, one instanceof Sticker == stickers ? one : null, stickers);
        }, (context, column) -> {
            pages.part();
            page[0] = new LayerSettings(context, column, pages, chosen, stickers);
        });
    }

    private LayerSettings(Context context, LinearLayout column, Settings.Pages pages, Item chosen, boolean stickers) {
        this.context = context;
        this.pages = pages;
        this.stickers = stickers;
        vault = new Vault(context, one -> true, !stickers, false, VAULT, this::follow);
        column.addView(vault, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        list = Settings.addGroup(context, column);
        vault.choose(chosen);
    }

    /** The vault is there, or another one is chosen in it. */
    private void follow() {
        if (vault == null || list == null) return;
        if (rows.isEmpty()) build();
        for (Row row : rows) {
            boolean is = row.item == vault.chosen();
            row.view.setSelected(is);
            ((TextView) ((ViewGroup) ((ViewGroup) row.view).getChildAt(1)).getChildAt(0)).setTextColor(is ? Settings.TITLE : Settings.ON_SURFACE);
        }
    }

    private void build() {
        CellarArt art = vault.art();
        if (art == null) return;
        List<Item> all = Cellar.order();
        Collections.reverse(all);
        for (Item one : all) {
            if (one.in != 0 || isAlone(one, all, art) || isGone(one, all)) continue;
            add(one);
            if (!(one instanceof Thing) || !((Thing) one).isBarrel()) continue;
            for (Item in : all) if (in.in == ((Thing) one).id && !isGone(in, all)) add(in);
        }
        Settings.sealGroup(context, list);
    }

    /** Without the cellar there are only stickers, and barrels that some are in. */
    private boolean isGone(Item one, List<Item> all) {
        if (!stickers || Config.isCellarShown() || one instanceof Sticker) return false;
        for (Item in : all) if (in instanceof Sticker && ((Thing) one).isBarrel() && in.in == ((Thing) one).id) return false;
        return true;
    }

    private static boolean isAlone(Item one, List<Item> all, CellarArt art) {
        if (!(one instanceof Thing) || ((Thing) one).isBarrel() || ((Thing) one).kind == Thing.JARS) return false;
        for (Item other : all) if (other != one && art.touch(one, other)) return false;
        return true;
    }

    private void add(Item one) {
        LinearLayout row = Settings.makeRow(context, list, Vault.nameOf(one), null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Settings.dp(context, 44), Settings.dp(context, 44));
        lp.leftMargin = one.in != 0 ? Settings.dp(context, 28) : 0;
        lp.rightMargin = Settings.dp(context, 14);
        row.addView(new Glimpse(context, one), 0, lp);
        Grip grip = new Grip(context);
        row.addView(grip, new LinearLayout.LayoutParams(Settings.dp(context, 56), Settings.dp(context, 48)));
        row.setOnClickListener(v -> vault.choose(one));
        Row made = new Row(one, row);
        grip.setOnTouchListener(new Drag(made));
        rows.add(made);
    }

    // --- Dragging ------------------------------------------------------------------------------------

    /** A row with those of what is in it. */
    private List<Row> block(Row first) {
        List<Row> all = new ArrayList<>();
        all.add(first);
        if (!(first.item instanceof Thing) || !((Thing) first.item).isBarrel()) return all;
        for (Row row : rows) if (row.item.in == ((Thing) first.item).id) all.add(row);
        return all;
    }

    /** The row of the next one over or under this that it can change places with. */
    private Row beside(Row one, boolean under) {
        for (int i = rows.indexOf(one) + (under ? 1 : -1); i >= 0 && i < rows.size(); i += under ? 1 : -1) {
            if (rows.get(i).item.in == one.item.in) return rows.get(i);
            // Out of its barrel.
            if (one.item.in != 0) return null;
        }
        return null;
    }

    private static int height(List<Row> block) {
        int all = 0;
        for (Row row : block) all += row.view.getHeight();
        return all;
    }

    private final class Drag implements View.OnTouchListener, Runnable {
        private final Row row;
        private List<Row> held = Collections.emptyList();
        private Drawable[] backs;
        private float from, finger;

        Drag(Row row) {
            this.row = row;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.getParent().requestDisallowInterceptTouchEvent(true);
                    vault.choose(row.item);
                    held = block(row);
                    backs = new Drawable[held.size()];
                    for (int i = 0; i < backs.length; i++) {
                        View one = held.get(i).view;
                        backs[i] = one.getBackground();
                        one.setBackground(Settings.roundedRect(Settings.OUTLINE_VARIANT & 0xFFFFFF | 0xE6000000, 14f, context));
                        one.setTranslationZ(1f);
                    }
                    finger = event.getRawY();
                    from = finger + pages.scroll.getScrollY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (held.isEmpty()) return true;
                    finger = event.getRawY();
                    follow();
                    view.removeCallbacks(this);
                    view.post(this);
                    return true;
                default:
                    view.removeCallbacks(this);
                    let();
                    return true;
            }
        }

        private void follow() {
            float off = finger + pages.scroll.getScrollY() - from;
            for (Row other; (other = beside(row, off > 0f)) != null; ) {
                List<Row> passed = block(other);
                int high = height(passed);
                if (Math.abs(off) < high / 2f) break;
                boolean under = off > 0f;
                Cellar.put(row.item, other.item, !under);
                swap(passed, under);
                from += under ? high : -high;
                off += under ? -high : high;
                vault.redraw();
            }
            // Nothing beyond the first and the last one.
            if (beside(row, off > 0f) == null) off *= 0.25f;
            for (Row one : held) one.view.setTranslationY(off);
        }

        /** The others go to the other side of it, since taking out the one under the finger would end this. */
        private void swap(List<Row> passed, boolean up) {
            int by = height(held);
            rows.removeAll(passed);
            rows.addAll(up ? rows.indexOf(held.get(0)) : rows.indexOf(held.get(held.size() - 1)) + 1, passed);
            for (Row one : passed) {
                list.removeView(one.view);
                list.addView(one.view, rows.indexOf(one));
                one.view.setTranslationY(one.view.getTranslationY() + (up ? by : -by));
                one.view.animate().translationY(0f).setDuration(MOVE_MS).start();
            }
        }

        private void let() {
            if (held.isEmpty()) return;
            for (int i = 0; i < backs.length; i++) {
                View one = held.get(i).view;
                one.setBackground(backs[i]);
                one.setTranslationZ(0f);
                one.animate().translationY(0f).setDuration(MOVE_MS).start();
            }
            held = Collections.emptyList();
            vault.keep();
        }

        /** With the finger close to an end of the page, that goes on. */
        @Override
        public void run() {
            if (held.isEmpty() || !row.view.isAttachedToWindow()) return;
            int[] at = new int[2];
            pages.scroll.getLocationOnScreen(at);
            int edge = Settings.dp(context, EDGE_DP), by = finger < at[1] + edge ? -1 : finger > at[1] + pages.scroll.getHeight() - edge ? 1 : 0;
            if (by == 0) return;
            int before = pages.scroll.getScrollY();
            pages.scroll.scrollBy(0, by * Settings.dp(context, SCROLL_DP));
            if (pages.scroll.getScrollY() == before) return;
            follow();
            row.view.postDelayed(this, SCROLL_MS);
        }
    }

    /** What a row is dragged by. */
    private static final class Grip extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Grip(Context context) {
            super(context);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Settings.dp(context, 2));
            paint.setColor(Settings.ON_SURFACE_VARIANT);
            setContentDescription("Drag to change places");
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float dp = Settings.dp(getContext(), 1), x = getWidth() / 2f, y = getHeight() / 2f;
            for (int i = -1; i <= 1; i += 2) canvas.drawLine(x - 9f * dp, y + i * 3f * dp, x + 9f * dp, y + i * 3f * dp, paint);
        }
    }
}
