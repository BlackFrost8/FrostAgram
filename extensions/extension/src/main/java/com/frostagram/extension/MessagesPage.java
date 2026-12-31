package com.frostagram.extension;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.lang.ref.WeakReference;

/**
 * What FrostAgram adds to the Messages page, over the {@link Frost} every page has: a small
 * card under the chats when they leave room for one, a cellar for those that are quiet
 * ({@link CellarScene}), an eye for the hidden stories at the top ({@link InboxTop}), and the
 * buttons that hold everyone's notes ({@link NotesButton}) and the quiet chats
 * ({@link QuietChatsButton}).
 *
 * All of it is laid over Instagram's own page, looked up by its view ids, and put in
 * place again on every layout pass, since Instagram rebuilds the page now and then. A
 * page that no longer has those ids simply stays as Instagram made it.
 */
final class MessagesPage {

    private static final Rect SEEN = new Rect();
    private static final int[] AT = new int[2];
    private static final int LIST_FADE_DP = 24;

    /** For another screen to slide over the page. */
    private static final long COVERS_MS = 500L;
    /** The inbox's list was built again since the page was last put in order. */
    private static volatile boolean sListed;
    /** What the inbox's latest list held. */
    private static volatile boolean sSearching;
    private static volatile int sChats = -1;
    private static boolean sFrost;
    /** Where the tab bar and the buttons in the corner start, as of the last layout pass. */
    private static int sFloor, sNotesTop = Integer.MAX_VALUE, sQuietTop = Integer.MAX_VALUE;

    private static WeakReference<ViewGroup> sRoot = new WeakReference<>(null);
    private static WeakReference<ViewGroup> sPage = new WeakReference<>(null);
    private static WeakReference<ViewGroup> sList = new WeakReference<>(null);
    private static WeakReference<DayCard> sCard = new WeakReference<>(null);
    private static WeakReference<CellarScene> sCellar = new WeakReference<>(null);
    private static WeakReference<CellarGlide> sGlide = new WeakReference<>(null);
    private static WeakReference<QuietFlight> sFlight = new WeakReference<>(null);
    private static boolean sRecolored;
    /** Instagram's round "+" after the last chat, while it is out of sight. */
    private static WeakReference<View> sMore = new WeakReference<>(null);
    private static WeakReference<View> sStories = new WeakReference<>(null);

    private MessagesPage() {}

    /** Install on the tab bar's root. */
    static void install(ViewGroup root) {
        if (root == null) return;
        sRoot = new WeakReference<>(root);
        ViewTreeObserver observer = root.getViewTreeObserver();
        observer.addOnGlobalLayoutListener(MessagesPage::update);
        observer.addOnPreDrawListener(() -> {
            try {
                place();
            } catch (Throwable ignored) {
                // a page Instagram reshaped: everything stays where it was
            }
            return true;
        });
    }

    /** The inbox's list is ready, with this many chats and maybe a row of notes. */
    static void onInboxList(int chats, boolean notes) {
        sSearching = false;
        sChats = chats;
        sListed = true;
        if (!notes) NotesButton.forget();
        updateSoon();
    }

    /** The inbox's list holds search results: nothing of ours belongs over those. */
    static void onSearch() {
        sSearching = true;
        updateSoon();
    }

    static boolean isSearching() {
        return sSearching;
    }

    /** A switch changed: rebuild the list, and the page with it. */
    static void refresh() {
        QuietChats.refresh();
        Frost.refresh();
        updateSoon();
    }

    /** What is on the page has other colours now: it is made again. */
    static void recolor() {
        sRecolored = true;
        updateSoon();
    }

    static void updateSoon() {
        new Handler(Looper.getMainLooper()).post(MessagesPage::update);
    }

    // --- Putting the parts in place ------------------------------------------------

    private static void update() {
        try {
            ViewGroup list = findList();
            ViewGroup page = list == null ? null : pageOf(list);
            if (page == null) return;
            sPage = new WeakReference<>(page);
            sList = new WeakReference<>(list);
            if (sRecolored) {
                sRecolored = false;
                sCard = new WeakReference<>(keep(page, sCard.get(), false));
                sCellar = new WeakReference<>(keep(page, sCellar.get(), false));
                NotesButton.remove();
                QuietChatsButton.remove();
                InboxTop.remove();
                StoriesTrayRow.recolor(Quoicouview.storiesRow());
            }
            PageSheet.keepOn(page);
            Context context = page.getContext();

            // The + on your own story, which has a ring in the page's colour around it.
            sFrost = isDark(context);
            int id = Hiders.resolveId(context, "reel_empty_badge");
            View badge = id == 0 ? null : list.findViewById(id);
            if (badge instanceof ImageView) Glass.badge((ImageView) badge, sFrost);

            // Right over the list, in the room its rows leave, and under what floats on the page.
            boolean wantsCard = Config.isDayCardEnabled() && isDark(context);
            DayCard card = keep(page, sCard.get(), wantsCard);
            if (wantsCard && card == null) {
                card = new DayCard(context);
                page.addView(card, indexOf(page, list) + 1, card.placement());
            }
            if (sCard.get() != card) sCard = new WeakReference<>(card);
            if (card != null) card.update(sChats);

            // In what room is left after that.
            int resting = isDark(context) ? QuietChats.awayCount() : 0;
            boolean built = Config.isCellarShown();
            boolean wantsCellar = isDark(context) && (Stickers.any() || built && (resting > 0 || Cellar.isOwn()));
            CellarScene cellar = keep(page, sCellar.get(), wantsCellar);
            if (wantsCellar && cellar == null) {
                cellar = new CellarScene(context);
                page.addView(cellar, indexOf(page, list) + 1, cellar.placement());
                keep(page, sGlide.get(), false);
                CellarGlide glide = new CellarGlide(context, cellar);
                page.addView(glide, page.indexOfChild(cellar) + 1, CellarGlide.placement());
                cellar.glideWith(glide);
                sGlide = new WeakReference<>(glide);
            }
            if (cellar == null && sGlide.get() != null) sGlide = new WeakReference<>(keep(page, sGlide.get(), false));
            if (sCellar.get() != cellar) sCellar = new WeakReference<>(cellar);
            if (cellar != null) {
                cellar.update(resting, built);
                if (sListed) cellar.fill();
            }
            sListed = false;

            // Chats on their way there, over all of it.
            QuietFlight flight = keep(page, sFlight.get(), wantsCellar && built);
            if (wantsCellar && built && flight == null) {
                flight = new QuietFlight(context);
                page.addView(flight, page.indexOfChild(sGlide.get()) + 1, CellarGlide.placement());
            }
            if (sFlight.get() != flight) sFlight = new WeakReference<>(flight);
            if (flight == null) QuietFlight.forget();
            else flight.update();
            hideMore(list, resting > 0 && QuietChats.isEveryone() && !sSearching);

            NotesButton.update(page);
            QuietChatsButton.update(page);
            FrameLayout stories = Quoicouview.storiesRow();
            sStories = new WeakReference<>(stories);
            QuietStories.dropMuted();
            InboxTop.update(page);
            sFloor = tabBarTop(page);
            Glass.highlight(Hiders.tabBar(page), isDark(context));
            sNotesTop = NotesButton.place(page, CornerButton.lowestLeft(page, sFloor));
            sQuietTop = QuietChatsButton.place(page, CornerButton.lowest(page, sFloor));
            PageSheet.setFloor(page.getHeight() - sFloor + Settings.dp(context, CornerButton.GAP_DP));
            place();
        } catch (Throwable ignored) {
            // the page stays as Instagram made it
        }
    }

    /**
     * The part of ours in this page, or null. One belonging to a page since rebuilt, or
     * no longer wanted, is taken out.
     */
    private static <T extends View> T keep(ViewGroup page, T part, boolean wanted) {
        if (part != null && (!wanted || part.getParent() != page)) {
            if (part.getParent() instanceof ViewGroup) ((ViewGroup) part.getParent()).removeView(part);
            part = null;
        }
        return part;
    }

    /** Move what follows the lists; runs before every frame, so it looks nothing up. */
    private static void place() {
        ViewGroup page = sPage.get(), list = sList.get();
        if (page == null || list == null || !isOnScreen(page)) {
            // Nothing may stay open on a page that is no longer on screen.
            PageSheet.closeNow();
            if (page != null) QuietChats.onLeft();
            return;
        }
        // Rows leave under the header softly instead of being cut off there. Only while there
        // are some: a list at its top would fade its first row.
        boolean fades = sFrost && list.getChildCount() > 0 && list.getChildAt(0).getTop() < 0;
        if (list.isVerticalFadingEdgeEnabled() != fades) {
            list.setFadingEdgeLength(Settings.dp(page.getContext(), LIST_FADE_DP));
            list.setVerticalFadingEdgeEnabled(fades);
        }
        InboxTop.place(page, sFrost);
        View stories = sStories.get();
        if (stories instanceof StoriesTrayRow.Host) ((StoriesTrayRow.Host) stories).balance();

        DayCard card = sCard.get();
        CellarScene cellar = sCellar.get();
        if (card == null && cellar == null) return;
        // A list fills its height as long as it has rows left, so room under the last one means
        // that all of them are there. (canScrollVertically only estimates, and says otherwise.)
        // It may have none at all: every chat quiet, and neither stories nor a header over them.
        boolean fits = !sSearching && (list.getChildCount() > 0
                ? sChats >= 0 && list.getChildAt(0).getTop() >= 0 : sChats == 0);
        int gap = Settings.dp(page.getContext(), 8);
        int top = fits ? bottomOf(list, page) + gap : 0;
        if (fits && stories instanceof StoriesTrayRow.Host && stories.getParent() == list) top += ((StoriesTrayRow.Host) stories).yetToGrow();
        // One that was only just put there takes no room yet.
        if (card != null && card.getHeight() > 0) {
            boolean cardFits = fits;
            int bottom = top + card.getHeight() + gap;
            if (fits) {
                // Next to those buttons if it comes that far down, and never under the tab bar.
                card.makeRoom(bottom > sNotesTop, bottom > sQuietTop);
                cardFits = bottom <= sFloor;
            }
            card.showAt(cardFits, top);
            if (cardFits) top = bottom;
        }
        boolean calm = !sSearching && (list.getChildCount() == 0 || list.getChildAt(0).getTop() >= 0);
        if (cellar != null) cellar.showBetween(fits, top, sFloor - gap, calm);
        QuietFlight flight = sFlight.get();
        if (flight != null) flight.place(list);
    }

    /**
     * Take Instagram's "+" for older chats out of sight while everyone is quiet: it would stand
     * alone in the middle of the empty page, for chats that rest as well. A tap still works.
     */
    private static void hideMore(ViewGroup list, boolean hide) {
        int id = Hiders.resolveId(list.getContext(), "row_load_more_button");
        View more = id == 0 ? null : list.findViewById(id), before = sMore.get();
        // Its view may have been given to another list since.
        if (before != null && (before != more || !hide)) before.setAlpha(1f);
        if (more != null && hide) more.setAlpha(0f);
        if (!hide) more = null;
        if (more != before) sMore = new WeakReference<>(more);
    }

    /** The row of a list that has only that "+" in it, out of sight, or null. */
    static View moreRow(ViewGroup list) {
        View more = sMore.get();
        while (more != null && more.getParent() != list) {
            more = more.getParent() instanceof View ? (View) more.getParent() : null;
        }
        return more;
    }

    /** Where the list ends for now, or 0. */
    static int listEnd() {
        ViewGroup page = sPage.get(), list = sList.get();
        return page == null || list == null ? 0 : bottomOf(list, page);
    }

    /** The bottom of the last row of a list, within the page. */
    private static int bottomOf(ViewGroup list, ViewGroup page) {
        int bottom = 0;
        View more = moreRow(list);
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row != more && row.getVisibility() != View.GONE) bottom = Math.max(bottom, row.getBottom());
        }
        return bottom + topIn(list, page);
    }

    /** This screen of the app is in front now. Another one than the page's, like a chat, has it left as soon as it covers it. */
    static void onScreen(Activity activity) {
        ViewGroup page = sPage.get();
        if (page != null && Activities.unwrap(page.getContext()) != activity) page.postDelayed(QuietChats::onLeft, COVERS_MS);
    }

    static QuietFlight flight() {
        return sFlight.get();
    }

    static ViewGroup page() {
        return sPage.get();
    }

    static ViewGroup list() {
        return sList.get();
    }

    /** The part of the page that holds the list right now, or null. */
    static View listPart() {
        ViewGroup page = sPage.get(), list = sList.get();
        return page == null || list == null ? null : page.getChildAt(indexOf(page, list));
    }

    /** Which of the page's own parts holds a view. */
    private static int indexOf(ViewGroup page, View view) {
        ViewParent parent = view.getParent();
        while (parent instanceof View && parent != page) {
            view = (View) parent;
            parent = view.getParent();
        }
        return page.indexOfChild(view);
    }

    /** Where a view starts, vertically, within the page. */
    static int topIn(View view, View page) {
        view.getLocationInWindow(AT);
        int top = AT[1];
        page.getLocationInWindow(AT);
        return top - AT[1];
    }

    private static int tabBarTop(ViewGroup page) {
        ViewGroup bar = Hiders.tabBar(page);
        if (bar == null || !bar.isShown() || bar.getWidth() < bar.getHeight()) return page.getHeight();
        int top = topIn(bar, page);
        return top > 0 ? Math.min(top, page.getHeight()) : page.getHeight();
    }

    // --- Finding the page -------------------------------------------------------------

    private static ViewGroup findList() {
        ViewGroup root = sRoot.get();
        if (root == null) return null;
        int id = Hiders.resolveId(root.getContext(), "inbox_refreshable_thread_list_recyclerview");
        View list = id == 0 ? null : root.getRootView().findViewById(id);
        return list instanceof ViewGroup ? (ViewGroup) list : null;
    }

    /** The frame holding the whole page: the list, its header and what floats over them. */
    private static ViewGroup pageOf(View list) {
        int id = Hiders.resolveId(list.getContext(), "container");
        if (id == 0) return null;
        for (ViewParent parent = list.getParent(); parent instanceof View; parent = parent.getParent()) {
            if (((View) parent).getId() == id) return parent instanceof FrameLayout ? (ViewGroup) parent : null;
        }
        return null;
    }

    /** Whether any of a view is in the window's visible area, with nothing hiding it. */
    static boolean isOnScreen(View view) {
        return view.isAttachedToWindow() && view.isShown() && view.getGlobalVisibleRect(SEEN);
    }

    /** The black parts only suit Instagram's dark theme. */
    static boolean isDark(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }
}
