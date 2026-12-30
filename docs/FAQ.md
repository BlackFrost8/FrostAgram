# Frequently Asked Questions

## What is FrostAgram?

FrostAgram is an open-source Android patch for Instagram that removes distracting features such as feed, Reels, Explore and ads while keeping useful features like DMs, stories, profiles, search and notifications.

## How is it related to FeurStagram?

FrostAgram began as a modified version of [FeurStagram](https://github.com/jean-voila/FeurStagram)
and is a project of its own since: its own name, look and features, and no updates from there.
Both are free software under the GPL-3.0, which allows this as long as the credit, the licence and
the source stay available.

## Is FrostAgram affiliated with Instagram or Meta?

No. FrostAgram is an unofficial community project and is not affiliated with Instagram or Meta.

## Does FrostAgram collect my password?

No. FrostAgram does not collect, store, proxy, or transmit your credentials.

Instagram login still happens through the Instagram app itself.

## Can I build it myself?

Yes. Users are encouraged to build the APK themselves using the documented patching process.

## Why does Android warn me before installing the APK?

FrostAgram is distributed outside the Google Play Store, so Android may show warnings before installation. This is expected for APKs installed manually.

There are no ready-made downloads of FrostAgram yet. Build it yourself, or only take one from someone you trust.

## Classic APK or Clone APK?

The classic APK replaces the regular Instagram app because it keeps Instagram's original package ID.

The clone APK is designed to install alongside the regular Instagram app by using a different package ID.

Use the clone APK if you want to keep the official Instagram app installed at the same time.

## Are blocked contents still downloaded?

Instagram still sends its normal API requests. FrostAgram filters successful content
responses after reception so the selected lists stay hidden; this can use more data
than builds that cancelled those requests. The app does not generate fake views or
interactions.

## Does FrostAgram block Instagram's telemetry?

Yes, by default. *Settings → Privacy → Block telemetry* cancels the requests that
upload Instagram's usage analytics (event batches, experiment logs, the ad pixel of the
in-app browser). Sign-in, security checks, messages and content requests are not
touched, and read receipts and story views have their own ghost-mode options. The
switch is independent of the Ads block, is on after an update too, and can always be
turned off, even with the permanent lock on.

## Can my Instagram account be banned?

FrostAgram is unofficial and modifies the Instagram Android app. This may violate Instagram's terms of service. Use it at your own risk.

## Why are my notifications silent?

Because focus is on. While everyone is quiet, by hand or by the hours you set, Instagram's notifications arrive without a sound. Calls still ring. *Settings → Focus → Silent notifications* turns that off.

## How does the timer work?

Open **FrostAgram settings → Timer**. It is off by default. Turn it on, choose which hidden things it may unlock, and for how long. That time starts over every day at midnight, or every Monday at midnight.

Tap *Start* on that page. A countdown you can drag around shows the time left. Tap it to pause or resume: while it is paused, everything is hidden again and the time left is kept. *Stop* gives up what is left until it starts over. Starting, pausing, resuming, stopping or running out of time clears the cache and restarts Instagram.

With the permanent lock on, the timer can only get stricter: fewer things to unlock, less time, every Monday instead of every day, or off.

## Why not use a WebView wrapper?

FrostAgram patches the real Android Instagram app instead of wrapping the website in a WebView. This allows it to keep the native app experience while removing specific distracting features.

## Why not use an accessibility-service blocker?

Accessibility blockers usually react to the interface after it appears. FrostAgram aims to remove or block distracting parts more directly through patches.

## Does FrostAgram remove all distractions?

The goal is to remove the most addictive parts while keeping useful social features. Some features may change or break when Instagram updates its app.
