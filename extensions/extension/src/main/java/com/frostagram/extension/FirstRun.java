package com.frostagram.extension;

import android.content.SharedPreferences;

/**
 * How FrostAgram is set up on a new installation: Cold Cellar, with every chat resting in it. Written down once, as if it
 * had been chosen in the settings, before anything else is. An installation that has settings already keeps them, and what
 * was never changed there stays at the defaults of {@link Config}.
 */
final class FirstRun {

    /** Its colours, as a {@link Preset} is written down. */
    private static final String LOOK = "00ffff|1|seen=00ffff,ice=040f11,mist=172c31,eye=17ffff,glow=000000";

    private static final String[] ON = {
            "quoicouview_mode", "quiet_everyone",
            "block_notifications", "hide_watched_stories",
            "ghost_typing", "ghost_story_views",
    };
    private static final String[] OFF = {"block_feed", "block_notes", "day_card"};

    private FirstRun() {}

    static Preset look() {
        return Preset.read(LOOK).get(0);
    }

    /** Whoever asks for a setting first has this done: the theme, before there is an application, or {@link Config}. */
    static synchronized void settle(SharedPreferences prefs) {
        try {
            if (!prefs.getAll().isEmpty()) return;
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : ON) edit.putBoolean(key, true);
            for (String key : OFF) edit.putBoolean(key, false);
            edit.putString("landing_page", "direct");
            // The lantern and the jars hardly move with the phone.
            edit.putString("cellar_motion_strength", "0");
            Preset look = look();
            edit.putLong("theme_color", look.color & 0xFFFFFFFFL);
            edit.putString("theme_tones", Tone.write(look.own()));
            edit.putBoolean("theme_vivid", look.vivid);
            edit.apply();
        } catch (Throwable ignored) {
            // the defaults, then
        }
    }
}
