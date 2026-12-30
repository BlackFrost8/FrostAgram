# Installation guide

There are no ready-made downloads yet. [Build from source](BUILD_FROM_SOURCE.md) makes an app from a
copy of Instagram you supply.

## Which kind

**Clone** (`--clone`) is installed next to the official Instagram, under a name of its own. Pick this
one if you are not sure.

**Classic**, without that option, keeps Instagram's own package name and replaces it. Android only
allows that after the official app was uninstalled, because the two are signed by different people.

## Steps

1. Build the app, or get it from someone you trust.
2. Install it. Android asks you to allow apps from this source first.
3. Log in through Instagram as usual.
4. Tap the FrostAgram icon at the top of your profile, next to the menu, to open its settings. Holding
   the first icon of the bottom bar opens them too.

## If something goes wrong

**The app does not install.** An app with the same package name and another signature is already there:
the official Instagram, or a build signed with another key. Use the clone, or uninstall that one first.

**Your login and settings are gone after an update.** Android only keeps them for an update signed with
the same key. Keep your keystore and use it for every build.

**A feature stopped working.** Instagram moves things around between versions. Build with the version
the patches were made for, named in the [changelog](../CHANGELOG.md).
