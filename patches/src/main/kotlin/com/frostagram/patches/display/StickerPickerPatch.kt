package com.frostagram.patches.display

import app.morphe.patcher.patch.resourcePatch
import app.morphe.util.asSequence
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import org.w3c.dom.Element

private const val ACTIVITY = "com.frostagram.extension.StickerPicker"

// Only an activity gets an answer from Android's picker, and Instagram's own would take one that
// is not theirs for a mistake.
@Suppress("unused")
val stickerPickerPatch = resourcePatch(
    name = "Cellar stickers",
    description = "Declares the activity that asks for pictures from the gallery, for the stickers in the cellar.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    execute {
        document("AndroidManifest.xml").use { document ->
            val application = document.documentElement.getElementsByTagName("application").item(0) as? Element ?: return@use
            val isThere = application.getElementsByTagName("activity").asSequence()
                .any { (it as Element).getAttribute("android:name") == ACTIVITY }
            if (isThere) return@use

            val activity = document.createElement("activity")
            activity.setAttribute("android:name", ACTIVITY)
            activity.setAttribute("android:exported", "false")
            // Turning the phone must not make it again while the picker is open.
            activity.setAttribute("android:configChanges", "orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden|uiMode")
            activity.setAttribute("android:theme", "@android:style/Theme.Translucent.NoTitleBar")
            application.appendChild(activity)
        }
    }
}
