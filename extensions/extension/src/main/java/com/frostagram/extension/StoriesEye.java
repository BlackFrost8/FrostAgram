package com.frostagram.extension;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/**
 * An eye for the stories {@link QuietStories} left out: one shows them ({@link ShowStoriesButton}), the other
 * hides them again ({@link HideStoriesButton}). Only the icon, with nothing behind it and no words.
 */
abstract class StoriesEye extends ImageView {

    private static final int ICON_DP = 26;

    StoriesEye(Context context, int widthDp, int heightDp, boolean peek) {
        super(context);
        int color = Tint.of(Tone.PEEK, Shade.CYAN);
        Drawable eye = Settings.igIcon(context, color, "instagram_eye_pano_outline_24", "instagram_eye_outline_24");
        if (eye == null) {
            // There is no word that could stand in for it: Android's own then.
            eye = context.getDrawable(android.R.drawable.ic_menu_view).mutate();
            eye.setTint(color);
        }
        setImageDrawable(eye);
        setScaleType(ScaleType.FIT_CENTER);
        int across = Settings.dp(context, (widthDp - ICON_DP) / 2f), down = Settings.dp(context, (heightDp - ICON_DP) / 2f);
        setPadding(across, down, across, down);
        setBackground(Settings.ripple(Settings.RIPPLE, null));
        Press.onClick(this, v -> QuietStories.setPeeking(peek));
    }
}
