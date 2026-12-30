package com.frostagram.extension;

import android.util.Log;

import java.lang.ref.WeakReference;

/**
 * The top of the inbox's list: Instagram's search bar, and the row that says "Messages" and
 * "Requests". Both are left out of the list ({@link QuietChats#onInboxList}) unless their
 * switches bring them back. The requests stay reachable from the card with the quiet chats
 * ({@link QuietChatsButton}), which opens them the way Instagram's own button does.
 *
 * The obfuscated types are only known to the Inbox header patch, which rewrites the stubs at
 * the end of this class.
 */
public final class InboxHeader {

    /** What Instagram's inbox does on a tap; its page keeps it alive. */
    private static volatile WeakReference<Object> sActions = new WeakReference<>(null);
    private static volatile int sRequests;

    private InboxHeader() {}

    /** Called by the patched app: the inbox's page is being set up. */
    public static void onActions(Object actions) {
        sActions = new WeakReference<>(actions);
    }

    /** Whether a row of the inbox's list is left out of it. */
    static boolean isHidden(Object row) {
        if (isHeading(row)) {
            // Instagram counts -1 while it does not know.
            sRequests = Math.max(0, requestsIn(row));
            return !Config.isInboxHeadingShown();
        }
        return !Config.isInboxSearchShown() && Quoicouview.isSearchRow(row);
    }

    // --- Requests ---------------------------------------------------------------------

    /** Whether the way to the requests is up to us, and there is one. */
    static boolean offersRequests() {
        return !Config.isInboxHeadingShown() && sActions.get() != null;
    }

    /** How many requests wait, as Instagram last counted them. */
    static int requests() {
        return sRequests;
    }

    /** They were another account's. */
    static void forgetRequests() {
        sRequests = 0;
    }

    static boolean openRequests() {
        Object actions = sActions.get();
        if (actions == null) return false;
        try {
            open(actions);
            return true;
        } catch (Throwable t) {
            Log.w("FrostAgram", "Requests did not open", t);
            return false;
        }
    }

    // --- Rewritten by the Inbox header patch ---------------------------------------------

    static boolean isHeading(Object row) {
        return false;
    }

    /** The number in the row that says "Requests". */
    static int requestsIn(Object row) {
        return 0;
    }

    static void open(Object actions) {
    }
}
