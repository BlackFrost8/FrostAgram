package com.frostagram.extension;

/**
 * Who this app is and where it comes from. FrostAgram began as a modified FeurStagram and is a
 * project of its own since; that one's updates are not offered here, as they lack all of this.
 */
final class Project {

    static final String NAME = "FrostAgram", VERSION = "1.1";

    /**
     * The GitHub repository whose releases are updates of this app, "owner/name". While it is empty
     * there are none: nothing asks GitHub, and the settings have no page about updates.
     */
    static final String REPO = "BlackFrost8/FrostAgram";

    /** The package of the APK in those releases. It can only update an app with the same one. */
    static final String PACKAGE = "com.instagram.android.frostagram";

    /** What it is built on. */
    static final String FEURSTAGRAM = "https://github.com/jean-voila/FeurStagram",
            MORPHE = "https://morphe.software", PIKO = "https://github.com/crimera/piko",
            LETTERING = "https://github.com/Omnibus-Type/Grenze-Gotisch",
            LICENCE = "https://www.gnu.org/licenses/gpl-3.0.html";

    private Project() {}

    static boolean hasReleases() {
        return !REPO.isEmpty();
    }

    static String page() {
        return "https://github.com/" + REPO;
    }
}
