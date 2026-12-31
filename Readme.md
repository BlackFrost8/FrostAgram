<div align="center">
  <img src="design/frostagram-icon.svg" alt="FrostAgram" width="128" height="128">
  <h1>FrostAgram</h1>
  <p><strong>Instagram as a quiet place for the people you know.</strong></p>
  <p>
    A set of open-source patches for the official Android app. Your messages and stories are the
    main page, everything made to keep you scrolling is gone, and focus really is quiet.
  </p>
</div>

<p align="center">
  <a href="docs/INSTALL.md">Install</a>
  ·
  <a href="docs/BUILD_FROM_SOURCE.md">Build from source</a>
  ·
  <a href="docs/FAQ.md">FAQ</a>
  ·
  <a href="docs/HOW_IT_WORKS.md">How it works</a>
  ·
  <a href="docs/PRIVACY.md">Privacy</a>
  ·
  <a href="CHANGELOG.md">Changelog</a>
</p>

## What it does

**Cold Cellar.** Messages is the main page, with the stories on top of it. Home, Reels and Explore
are out of the way.

**Focus.** *Quiet everyone* keeps every chat off the page until something new comes in, by hand, for
a while, or by itself at the hours you set. Notifications arrive without a sound meanwhile; calls
still ring. *Quiet chats* does the same for single people, all the time, without blocking them.

**A tidy story row.** People whose stories you muted, or already watched, leave it until there is
something new.

**A Messages page with something of its own.** A cold cellar where hidden chats would leave a black
page, notes and quiet chats behind two buttons, an eye that shows the hidden stories, and your day in
Instagram with a goal.

**Nothing to scroll.** The Home feed, Reels, Explore, ads, suggestions and comments can each
be blocked, with an unlock timer for exceptions and a permanent lock against them.

**Privacy.** Instagram's usage reports are blocked, links you share do not say who shared them, and
read receipts, the typing indicator and story views can be hidden.

**Black and cyan**, or black and any colour you like, down to Instagram's own buttons and story rings,
with frost rising slowly behind every page.

Messages, profiles, search, notifications and links from other apps work as before.

## Install

There are no ready-made downloads yet: FrostAgram is built from a copy of Instagram that you supply.
[Build from source](docs/BUILD_FROM_SOURCE.md) has the steps, and the
[installation guide](docs/INSTALL.md) what to know before and after.

## Settings

Tap the FrostAgram icon at the top of your own profile, next to the menu, or hold the first icon of
the bottom bar.

| Page | What is in it |
|------|---------------|
| **Theme** | The colour of everything, from a few to pick from, two sliders or a code. *Vibrancy* makes all of it stronger. Under *Advanced*, a colour of its own for each of 46 things. Needs Android 11 |
| **Cold Cellar** | Messages as the main page, with the stories on top. The *i* next to it says what it changes |
| **Focus** | Quiet everyone now or at set hours, silent notifications |
| **Hidden** | Home feed and Reels, Explore, Stories, suggestions, ads, comments, Instants, notes, the notifications and Threads buttons; the permanent lock |
| **Quiet chats** | Everyone, or single people |
| **Messages** | Notes button, quiet chats button, day card, hidden stories; the cellar scene of Cold Cellar with its jars and barrels, and how it moves with the phone; your own stickers, in it or without it; Instagram's own search bar and headings |
| **Timer** | A daily or weekly time during which hidden things work again |
| **Bottom bar** | Which icons it has, and the one Instagram opens on |
| **Feed** | Only people you follow, in the order they posted; no stories of muted people, none you have watched |
| **Privacy** | Block telemetry, clean links, and the three switches under *Ghost* |
| **Look** | Rising frost, see-through bars and windows, no HDR, grayscale, popups |
| **About** | Version, licence and the projects this is built on |

What can change at once does. For the rest, *Done* turns into *Restart Instagram*, which clears its cache as
well, so that nothing loaded before stays.

**Permanent lock** only lets the restrictions get stricter for as long as the app is installed.
Whatever was blocked when you opened the settings stays blocked. Something you block by mistake can
be undone until you tap *Done*.

## Is it safe?

FrostAgram does not collect, store or send your password, your messages or anything else, and has no
server. Everything it does happens on the phone and can be read in this repository.

It is an unofficial, modified version of Instagram, not affiliated with Instagram or Meta. Using one
may be against Instagram's terms of service. Use it at your own risk.

## Where it comes from

FrostAgram began in December 2026 as a modified version of
[FeurStagram](https://github.com/jean-voila/FeurStagram) and has been a project of its own since. Its
blocking of feed, Reels, Explore and ads, the unlock timer, Ghost mode and the settings go back to
FeurStagram's contributors. If those are all you need, FeurStagram is the place to go.

It is built with the [Morphe](https://morphe.software) patcher, and some patches follow ideas of
[Piko](https://github.com/crimera/piko). FrostAgram is not affiliated with or endorsed by any of
them. See [NOTICE](NOTICE).

## License

[GNU General Public License v3.0](LICENSE), as the projects it is built on. You may use, change and
share it; if you share a changed version, its source has to be available under the same licence.
