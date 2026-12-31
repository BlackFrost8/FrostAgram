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

## Can I have another colour than cyan?

Yes. Tap *Theme* at the top of the settings and pick one, move the sliders, or tap the code to type your own. *Done* then restarts Instagram, so that its own buttons, links and story rings follow. A colour too dark to be read on black is made a little brighter. The app icon stays cyan. The button needs Android 11.

*Advanced*, at the top of that page, gives single things a colour of their own, such as the lantern, Instagram's links or the lines between rows. Whatever you leave alone follows the theme. One of the twelve colours at the top of *Theme* brings everything back to it; the sliders do not.

If it all looks too dark or grey to you, turn on *Vibrancy* on the same page.

## Can I put my own pictures in the cellar?

Yes. *Settings → Messages → Stickers* takes up to twelve pictures, with *Add from gallery* or *Add from files*. Each keeps its texture, in the colour of the theme and the light of the cellar. Pictures with a see-through background work best; a plain one is taken out, and a photo gets round corners. Then drag it where you want it, or crop it. *Soft edge* is a brush that makes it blend in, and *Backward* puts it behind a jar or barrel. To have it stick out of a barrel, drag it down into that.

## Can I arrange the cellar myself?

Yes, with *Settings → Messages → Jars and barrels*. From your first change on, the number of jars no longer follows your quiet chats. *Reset* on the same page brings that back. *Lantern* takes the light away, and once the last jar and barrel is gone, so are the shelves.

## Why does the lantern swing?

It moves with your phone, and so does what is in the jars. *Settings → Messages → Movement* changes how strongly, or turns it off.

If a picture is in neither, it is in a private folder of another app. Save or share it from that app to the gallery first.

## Does the other person see that I read their message?

Not with *Settings → Privacy → Hide read receipts* on. For you the chat still counts as read, and a quiet one leaves the list again. Chats you read before turning it on were already reported. On another device or on instagram.com the chat stays unread, because Instagram's servers never hear of it.

## Can I turn the cellar off?

Yes. *Settings → Messages → Cellar scene* removes the drawing. Cold Cellar itself, with Messages as the main page, stays on. Without Cold Cellar there is no cellar either. Your stickers show in both cases, if your chats leave room for them.

## Where is the switch for Reels?

Reels go with the Home feed. If Home shows, so do Reels, and if Home is hidden, as in Cold Cellar, so are Reels. A reel someone sends you still opens.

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
