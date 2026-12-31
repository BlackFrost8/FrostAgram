# Repository settings checklist

These changes cannot be applied from the repository files alone. Apply them manually in GitHub after reviewing the local changes.

## About

- Description: `Medieval style client for Instagram that blocks all noise and focuses on what matters.`

## Topics

GitHub allows 20 topics. Recommended set:

```txt
android
android-app
apk
instagram
instagram-client
instagram-mod
instagram-patch
open-source
morphe
reels-blocker
no-reels
distraction-blocker
distraction-free
digital-minimalism
digital-wellbeing
dopamine-detox
doomscrolling
screen-time
focus
mental-health
```

## Update check

The app looks at the latest release of the repository in `Project.REPO`. For a new version:

1. Raise `VERSION` in `Project.java` and `version` in `gradle.properties`, and add it to the changelog.
2. Tag the release `v` and that version, such as `v1.1`. A newer tag is what the app goes by.
3. Attach the clone build as `FrostAgram.apk`, signed with the same key as before.
4. List what is new with `- ` at the start of each line: only those lines are shown in the app.

## Discussions

Enabling GitHub Discussions gives questions and feature ideas a place outside the
issue tracker. Suggested categories: Q&A, Ideas, Show and tell.

## Releases

Use `.github/RELEASE_TEMPLATE.md` when drafting releases.

Publish SHA256 hashes for every APK artifact in the release notes.
