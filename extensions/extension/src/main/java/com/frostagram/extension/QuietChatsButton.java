package com.frostagram.extension;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The way to a quiet chat without waiting for a message: a round button in the corner of the
 * Messages page that lists the chats kept off it ({@link QuietChats}). A tap on one opens it
 * through Instagram's own link for a chat, as its notifications do. The chat stays quiet.
 * Its card leads to the message requests too, while the row for them is off the page
 * ({@link InboxHeader}), and the button has a dot while some wait.
 */
final class QuietChatsButton {

    private static final int PICTURE_DP = 48;

    private static WeakReference<CornerButton> sButton = new WeakReference<>(null);

    private QuietChatsButton() {}

    /** Put the button on the page, or take it off. */
    static void update(ViewGroup page) {
        CornerButton button = sButton.get();
        boolean wanted = Config.isQuietChatsButtonEnabled() && !MessagesPage.isSearching()
                && (QuietChats.hasAway() || InboxHeader.offersRequests());
        if (button != null && (!wanted || button.getParent() != page)) {
            remove();
            button = null;
        }
        int waiting = InboxHeader.offersRequests() ? InboxHeader.requests() : 0;
        if (button != null) button.setWaiting(waiting);
        // Not over an open card; closing it brings this by again.
        if (!wanted || button != null || PageSheet.isOpen()) return;
        button = new CornerButton(page.getContext(), "Quiet chats", true, () -> open(page));
        button.setWaiting(waiting);
        button.addTo(page);
        sButton = new WeakReference<>(button);
    }

    static void remove() {
        CornerButton button = sButton.get();
        if (button != null) button.remove();
        sButton = new WeakReference<>(null);
    }

    static int place(ViewGroup page, int bottom) {
        return CornerButton.place(sButton.get(), page, false, bottom);
    }

    private static void open(ViewGroup page) {
        if (!PageSheet.isOpen()) new Sheet(page.getContext(), page.getHeight()).open(page, 1f);
    }

    /** Everyone who is quiet, whoever wrote last first. */
    private static final class Sheet extends PageSheet {
        Sheet(Context context, int height) {
            super(context, "Quiet chats", true);
            // The page stays in sight over a long list.
            leaveAbove(height / 5);
            if (InboxHeader.offersRequests()) body.addView(requests(context));
            List<QuietChats.Chat> chats = QuietChats.awayChats();
            for (QuietChats.Chat chat : chats) body.addView(chat(context, chat));
        }

        private View requests(Context context) {
            int waiting = InboxHeader.requests();
            ImageView icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.CENTER);
            icon.setImageDrawable(Settings.igIcon(context, Settings.LAMP,
                    "instagram_direct_pano_outline_24", "instagram_direct_outline_24"));
            return row(context, icon, "Message requests", waiting == 0 ? null : waiting + " waiting", true,
                    InboxHeader::openRequests);
        }

        private View chat(Context context, QuietChats.Chat chat) {
            FrameLayout face = new FrameLayout(context);
            TextView letter = text(context, initial(chat.name), 22f, Settings.LAMP);
            letter.setTypeface(Settings.titleTypeface(context));
            letter.setGravity(Gravity.CENTER);
            face.addView(letter);
            ImageView picture = new ImageView(context);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            face.addView(picture);
            Pictures.load(picture, chat.id, () -> QuietChats.pictureOf(chat.id), Settings.dp(context, PICTURE_DP));
            boolean fresh = QuietChats.isFresh(chat.id);
            return row(context, face, chat.name, fresh ? "New message" : chat.detail, fresh,
                    () -> show(context, chat.id));
        }

        /** A round picture beside a name, and a line under that if there is one. The card closes once a tap worked. */
        private View row(Context context, View face, String title, String detail, boolean fresh, BooleanSupplier action) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Settings.dp(context, 20), Settings.dp(context, 8), Settings.dp(context, 20), Settings.dp(context, 8));
            row.setBackground(Settings.ripple(Settings.RIPPLE, null));

            face.setBackground(glow(context));
            face.setClipToOutline(true);
            LinearLayout.LayoutParams faceLp = new LinearLayout.LayoutParams(
                    Settings.dp(context, PICTURE_DP), Settings.dp(context, PICTURE_DP));
            faceLp.rightMargin = Settings.dp(context, 14);
            row.addView(face, faceLp);

            LinearLayout words = new LinearLayout(context);
            words.setOrientation(LinearLayout.VERTICAL);
            words.addView(text(context, title, 19f, Settings.ON_SURFACE));
            if (detail != null && !detail.isEmpty()) {
                words.addView(text(context, detail, 15.5f, fresh ? Settings.PRIMARY : Settings.ON_SURFACE_VARIANT));
            }
            row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            row.setContentDescription(detail == null || detail.isEmpty() ? title : title + ", " + detail);
            Press.onClick(row, v -> {
                if (action.getAsBoolean()) close();
            });
            return row;
        }

        /** Only light behind what has no picture, as behind the icons of the settings. */
        private static Drawable glow(Context context) {
            int lamp = Settings.LAMP & 0xFFFFFF;
            GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{CellarArt.color(lamp, 0.3f), CellarArt.color(lamp, 0.1f), CellarArt.color(lamp, 0f)});
            glow.setShape(GradientDrawable.OVAL);
            glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            glow.setGradientRadius(Settings.dp(context, PICTURE_DP) / 2f);
            return glow;
        }

        private static TextView text(Context context, String text, float size, int color) {
            TextView view = new TextView(context);
            view.setText(text);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
            view.setTextColor(color);
            view.setTypeface(Settings.typeface(context, Settings.REGULAR));
            view.setSingleLine(true);
            view.setEllipsize(TextUtils.TruncateAt.END);
            return view;
        }
    }

    /** The first letter or digit of a name, whole even where it takes two chars. */
    static String initial(String name) {
        for (int i = 0; name != null && i < name.length(); i += Character.charCount(name.codePointAt(i))) {
            int c = name.codePointAt(i);
            if (Character.isLetterOrDigit(c)) return new String(Character.toChars(Character.toUpperCase(c)));
        }
        return "#";
    }

    /** Open a chat: by its thread, or by the person when their chat was not in the list yet. */
    private static boolean show(Context context, String id) {
        try {
            Activity activity = Activities.unwrap(context);
            if (activity == null) return false;
            String thread = QuietChats.threadOf(id);
            Uri uri = new Uri.Builder().scheme("instagram").authority("direct-thread")
                    .appendQueryParameter(thread != null ? "id" : "recipient_id", thread != null ? thread : id.substring(2))
                    .build();
            // To the screen this is on, which is what handles these links.
            activity.startActivity(new Intent(Intent.ACTION_VIEW, uri).setClass(activity, activity.getClass())
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
            return true;
        } catch (Throwable t) {
            Log.w("FrostAgram", "Chat did not open", t);
            return false;
        }
    }
}
