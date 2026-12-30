package com.frostagram.extension;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** The "Quiet chats" page: who is kept off the Messages tab. See {@link QuietChats}. */
final class QuietChatsSettings {

    private QuietChatsSettings() {}

    /** What being quiet means. */
    static final String HOW = "A chat comes back with its next message";

    static String summary() {
        if (QuietChats.isEveryone()) return "Everyone";
        int count = QuietChats.count();
        return count == 0 ? "None" : count == 1 ? "1 chat" : count + " chats";
    }

    static void build(Context context, LinearLayout column) {
        LinearLayout focus = Settings.addGroup(context, column);
        Settings.addSwitch(context, focus, "Quiet everyone", HOW,
                "Quiet everyone", QuietChats.isEveryone(), QuietChats::setEveryone);
        Settings.sealGroup(context, focus);

        List<QuietChats.Chat> quiet = QuietChats.quietChats();
        if (!quiet.isEmpty()) addChats(context, column, "Quiet", quiet, true);

        List<QuietChats.Chat> recent = QuietChats.recentChats();
        if (!recent.isEmpty()) {
            addChats(context, column, "Your chats", recent, false);
        } else {
            Settings.addSectionLabel(context, column, "Your chats");
            addNote(context, column, "Open Messages once to see them here");
        }
    }

    private static void addChats(Context context, LinearLayout column, String title,
                                 List<QuietChats.Chat> chats, boolean quiet) {
        LinearLayout group = Settings.addSection(context, column, title);
        for (QuietChats.Chat chat : chats) {
            Settings.addSwitch(context, group, chat.name,
                    chat.detail == null || chat.detail.isEmpty() ? null : chat.detail,
                    "Quiet chat with " + chat.name, quiet, on -> QuietChats.setQuiet(chat, on));
        }
        Settings.sealGroup(context, group);
    }


    private static void addNote(Context context, LinearLayout column, String text) {
        TextView note = new TextView(context);
        note.setText(text);
        Settings.body(note);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Settings.dp(context, 12), Settings.dp(context, 4), Settings.dp(context, 12), 0);
        column.addView(note, lp);
    }
}
