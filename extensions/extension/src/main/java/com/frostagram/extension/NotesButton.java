package com.frostagram.extension;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Everyone's notes behind a button ({@link CornerButton}) in the lower left corner of the Messages page,
 * instead of in a row over the chats.
 *
 * The row is taken out of the inbox's list as it comes by ({@link Hiders#onListUpdate})
 * and kept. A tap on the button has Instagram's own row type draw it in a card that
 * opens from the button: the notes look and work as they do in the list, down to
 * replying to one. If the row type was not seen, the row stays in the list.
 *
 * The obfuscated types are only known to the Notes button patch, which rewrites the
 * stubs at the end of this class.
 */
public final class NotesButton {

    /** The inbox's row type for notes; its list keeps it alive. */
    private static volatile WeakReference<Object> sRowType = new WeakReference<>(null);
    /** The latest notes. */
    private static volatile Object sNotes;

    private static WeakReference<CornerButton> sButton = new WeakReference<>(null);
    private static Notes sSheet;

    private NotesButton() {}

    // --- Called by the patched app --------------------------------------------------

    /** A list is being set up, with these row types. */
    public static void onRowTypes(List<?> types) {
        try {
            if (types == null) return;
            Class<?> notes = notesModel();
            if (notes == null) return;
            for (Object type : types) {
                if (type != null && rowModel(type) == notes) sRowType = new WeakReference<>(type);
            }
        } catch (Throwable ignored) {
            // the notes stay in the list
        }
    }

    // --- The notes ------------------------------------------------------------------

    static boolean isOn() {
        return Config.isNotesButtonEnabled() && !Config.isNotesBlocked();
    }

    /** The inbox's list holds this notes row: whether the button takes it over. */
    static boolean take(final Object notes) {
        if (!isOn() || sRowType.get() == null) return false;
        sNotes = notes;
        new Handler(Looper.getMainLooper()).post(() -> {
            Notes sheet = sSheet;
            if (sheet != null) sheet.fill(notes);
        });
        return true;
    }

    /** The inbox's list came without a notes row, as for an account that has none. */
    static void forget() {
        sNotes = null;
    }

    // --- The button -----------------------------------------------------------------

    /** Put the button on the page, or take it off. */
    static void update(ViewGroup page) {
        CornerButton button = sButton.get();
        boolean wanted = isOn() && sNotes != null && sRowType.get() != null && !MessagesPage.isSearching();
        if (!wanted) {
            remove();
            if (sSheet != null) PageSheet.closeNow();
            return;
        }
        if (button != null && button.getParent() == page) return;
        if (button != null) button.remove();
        button = new CornerButton(page.getContext(), "Notes", false, NotesButton::open);
        button.addTo(page);
        sButton = new WeakReference<>(button);
    }

    static void remove() {
        CornerButton button = sButton.get();
        if (button != null) button.remove();
        sButton = new WeakReference<>(null);
    }

    static int place(ViewGroup page, int bottom) {
        return CornerButton.place(sButton.get(), page, true, bottom);
    }

    // --- The card with the notes --------------------------------------------------------

    private static void open() {
        CornerButton button = sButton.get();
        Object type = sRowType.get(), notes = sNotes;
        if (button == null || type == null || notes == null || PageSheet.isOpen()) return;
        ViewGroup page = (ViewGroup) button.getParent();
        try {
            Notes sheet = new Notes(page.getContext(), type, notes);
            sheet.open(page, 0f);
            sSheet = sheet;
        } catch (Throwable t) {
            // Instagram could not draw them here: nothing opens
            Log.w("FrostAgram", "Notes did not open", t);
            PageSheet.closeNow();
        }
    }

    /** The notes as Instagram's own row type draws them, in a card. */
    private static final class Notes extends PageSheet {
        private final Object type, holder;
        private Object filled;

        Notes(Context context, Object type, Object notes) {
            super(context, "Notes", false);
            this.type = type;
            holder = createRow(type, LayoutInflater.from(context), body);
            body.addView(rowView(holder), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            fill(notes);
        }

        void fill(Object notes) {
            if (notes == null || notes == filled) return;
            try {
                bindRow(type, holder, notes);
                filled = notes;
            } catch (Throwable ignored) {
                // the notes shown so far stay
            }
        }

        @Override
        void onGone() {
            if (sSheet == this) sSheet = null;
        }
    }

    // --- Rewritten by the Notes button patch ----------------------------------------------

    /** The class of the notes row in the inbox's list. */
    static Class<?> notesModel() {
        return null;
    }

    /** The class of the rows a row type draws. */
    static Class<?> rowModel(Object type) {
        return null;
    }

    /** A row type's empty view, in its holder. */
    static Object createRow(Object type, LayoutInflater inflater, ViewGroup parent) {
        return null;
    }

    static View rowView(Object holder) {
        return null;
    }

    /** Show a row in a holder. */
    static void bindRow(Object type, Object holder, Object row) {
    }
}
