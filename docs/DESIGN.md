# FrostAgram design guidelines

Everything FrostAgram draws is part of one **cold cellar**: stone, old wood, glass and a
lantern, in **black with cyan as the only accent**. The settings are its wall.

Two hard rules:

1. **One hue.** Cyan, and nothing else: no purple, no brand yellow, no red. The greys lean
   slightly towards it. If something needs emphasis it gets the accent, more weight, or more
   space — not another colour.
2. **No bundled resources.** FrostAgram is merged into Instagram's APK by a patcher; it
   has no `res/` of its own. Every drawable is a `GradientDrawable` built at runtime, every
   layout is written in code. This is why the tokens below are Java constants rather than
   a theme. The two exceptions are assets a patch writes into the APK: the font and
   the screenshot of the Cold Cellar card.

The whole system lives in **`Settings.java`** — palette, type, shape, buttons, the page
scaffold and the window plumbing. `UpdateChecker` and `Onboarding` draw from it and add
nothing of their own. **If you need a new colour, size or shape, add it there** rather
than inventing one locally; that is what keeps the surfaces consistent.

---

## Colour

| Token | Value | Used for |
|---|---|---|
| `SURFACE` | `#000000` | Page background |
| `SURFACE_CONTAINER` | `#0C1518` | Cards, the notes panel |
| `SURFACE_CONTAINER_HIGH` | `#15252A` | Tonal buttons, a card raised over a page |
| `ON_SURFACE` | `#F0FAFC` | Primary text |
| `ON_SURFACE_VARIANT` | `#9CB3B9` | Supporting text |
| `UNLIT` | `#6F8990` | A lamp or an icon that is off |
| `OUTLINE` | `#5E7A82` | Lines in charts |
| `OUTLINE_VARIANT` | `#23383E` | Hairline borders |
| `PRIMARY` | `#00FFFF` | The accent: what is lit or on, the names of pages and sections, the chosen button, progress, the update dot |
| `ON_PRIMARY` | `#00171C` | Text on a filled accent |
| `ERROR` / `ON_ERROR` | same as `PRIMARY` / `ON_PRIMARY` | See below |
| `RIPPLE` | `#2600FFFF` | Every pressed state |

**Destructive actions are not red.** A one-accent scheme has no red to lean on, so they
carry the ordinary accent and are made clear by their *wording* and by a confirmation card
that spells out the consequence.

Emoji in release notes keep their own colours.
That is fine: they are content, not chrome.

---

## Shape

| Constant | Value | Used for |
|---|---|---|
| `CORNER_CARD` | 20dp | Cards, dialogs |
| `CORNER_BUTTON` | 12dp | Buttons, and the light under a pressed row |

What is part of the cellar has no straight edges: `CellarWall` and `CellarArt` draw stones and planks
a little uneven, from a chance that falls the same way every time. `Arch` holds the shape of a vault.

---

## Type

One family, **Grenze Gotisch**: a blackletter that can be read at any size
(`patches/src/main/resources/frostagram/cellar.ttf`, SIL Open Font License, its text next to it). It is a
variable font, copied into the APK's assets by the settings font patch. `Settings.typeface(context, weight)`
opens it once per weight and falls back to the system's sans if it cannot. Never name `sans-serif` yourself:
phones with a font the user picked, such as Samsung's, put that in its place.

It is narrow and its small letters are low, so it is set about 15 % larger than a sans would be.

| Helper | Size | Weight | Used for |
|---|---|---|---|
| "FrostAgram" | 38sp | 600 | Under the lantern, `PRIMARY` |
| `headline(v)` | 33sp | 600 | The name of a page, `PRIMARY` in the settings |
| `titleLarge(v)` | 25sp | 600 | Card titles |
| row label | 20sp | 500 | `ON_SURFACE` |
| section label | 19sp | 600 | `PRIMARY` |
| button label | 18sp | 600 | |
| `body(v)` | 17sp | 400 | Text on cards, `ON_SURFACE_VARIANT` |
| row support | 15.5sp | 400 | `ON_SURFACE_VARIANT` |

Never all-caps: blackletter capitals next to each other cannot be read. Copy is sentence case throughout,
including buttons. Prefer a verb that says what will happen over a generic "OK".

**Words.** A name alone, if it says enough. Otherwise one short line under it with what the name leaves
open ("Calls still ring"), never one that says the name again in more words. No full stop.

---

## Components

### Buttons

`Settings.makeButton(context, text, bg, fg, filled)`: 50dp minimum height, 20dp horizontal padding,
no elevation. `Press.on(view)` takes the place of Android's lift:

- **Pressed**, a button gives way: 9dp narrower within 90 ms, so between 88 % and 98 % of its size.
  Wide rows move as many pixels as small buttons, not as large a part of themselves.
- **Let go**, it springs back over 460 ms, a tenth past its size, and settles.
- **Clicked**, nine specks of dust rise off its upper half and fade within 700 ms. Only with the
  frost on, and only from FrostAgram's own buttons (`Press.onClick`, `makeButton`): a row with a
  switch has that to show already, and Instagram's buttons are used too often for it.
- What a click brings onto the page (`Press.pop`) grows from 88 % with the same spring.

Three levels, and only three:

- **Filled accent** — `PRIMARY` / `ON_PRIMARY`. The one action a screen is asking for.
  One per screen.
- **Tonal** — `SURFACE_CONTAINER_HIGH` / `ON_SURFACE`. Secondary actions.
- **Outlined** — `Settings.outlined(context, OUTLINE_VARIANT)`. Dismissals, cancels.

**On cards, buttons share the row equally.** End-aligned ones overflow on a narrow screen.
At the foot of the settings there are only words: *About* on the left of the front page and *Done* on the
right of every page, which says *Restart Instagram* once a change needs it.

### The front page

`CellarWall`: a **lantern** (`Lantern`) that burns while Cold Cellar is on, its switch, and nine **alcoves**
on three shelves, one for each page. An alcove has one of Instagram's outline icons, its name, and in two or
three words how it is set. It is **lit** while something in it is on and dark otherwise, so the wall
can be read at a glance. No cards, no list.

### Rows

54dp minimum, label and maybe a line under it on the left, control on the right, directly on the page.
Build them, then call `sealGroup(context, group)`, which puts a line between them that fades at both ends.
**The whole row is the touch target**, not just the control.

### Pages

Opening an alcove swaps the column inside the same window: a back arrow next to the name, the rows
below, *Done* at the foot. Back (key or gesture) returns to the wall rather than closing settings.

A page may open with a **preview** of what its switches change: *Bottom bar* has the bar's icons on a
shelf, in Instagram's live order. A switch whose target does not exist in this Instagram build is
shown disabled.

### Instagram's own screens

Instagram's screens keep their layout and greys. Only its accents change, all in `FrostPalette.kt`:

| Instagram | FrostAgram |
|---|---|
| Brand gradient, yellow → purple | `#B8FFFF` → `#00FFFF`, same order, so rings and loaders still move. Under white text (chat bubbles) `#6EF0FF` → `#006FA6` |
| Close friends, green | `#2456E8` → `#1A3FCB` |
| Links, switches, icons | `#00FFFF` on black. In the light theme a cyan as dark as the blue was, or it could not be read on white |
| Main buttons, count badges | `#0087A6`: their text is white, which cannot be read on `#00FFFF` |
| Dot next to an unread chat | `#00FFFF` |

Red stays where it means something (likes, deleting, errors), and so do verified ticks and the
colours to pick from while making a story: those end up in what people post.

### The frost, and what floats on it

What FrostAgram adds to Instagram's pages shares them with its own views, so it stays quiet:

- **Backdrop.** Behind every page, Instagram's and FrostAgram's: a radial glow, `#06141A` in the middle through `#050C10` to `#04080A`, with particles
  in `PRIMARY` over it. They always rise, also when animations are turned off, and never take a
  tap. They fill the whole screen, status bar included. Never pure black: OLED
  pixels that are off light up late, and text scrolling over them leaves a trail. Sheets and themed chats keep their own
  background and get only the particles.
- **Glass.** The day card, the caught-up note and *Hide stories* are `SURFACE_CONTAINER` at 70 %
  with a 1dp `#1C2E33` hairline, so the frost shows through. Two lines at most. Instagram's search
  bar is `#1C3036` at 55 %, no hairline.
- **Cellar.** No outlines: stone, wood and glass are pale, see-through shapes with uneven edges that
  show by the light they catch, and fade towards the ground. `PRIMARY` is only light: the lantern's,
  and what glows in the jars. The lantern sways by two degrees, the jars breathe at their own pace.
  No names, no faces. Only the button under it takes taps.
- **Corner buttons.** Notes and quiet chats are bare `PRIMARY` icons: no disc, no edge.
- **Bottom bar.** No shape at all: the page fades to near black under the icons, over the whole
  width, and a pill of the search bar's colour marks the chosen one.
- **Greys.** Dark greys keep their lightness and lose a third of their red, so `#25282D` is `#192931`.
- **The day.** `TodaySheet` and the notes share one card (`PageSheet`). Its chart has a single cyan:
  `PRIMARY` for today, the same at 40 % for the days before, 22dp bars, one number at a time.
- **No edges.** Nothing over the frost repeats the page's own colour, `#0C1014`: next to the frost
  it reads as a cut-out.
- **Corner buttons.** 56dp glass discs 16dp from the edge, 12dp over the tab bar and 12dp apart:
  a chat bubble in `PRIMARY` for the quiet chats and, over it, a sheet of paper for the notes. Their card opens from that corner over a 70 % black scrim;
  a tap outside, the cross and Back all close it.
- **Nothing is covered.** What does not fit next to the chats is not shown.

### App icon

`design/frostagram-icon.svg` is the source: Instagram's camera outline with a snowflake growing
out of its lens, in a cyan gradient on black. `AppIconPatch.kt` puts the images rendered from it
(`patches/src/main/resources/frostagram/icon/`) in place of Instagram's launcher layers, at
every density, along with a one-colour version for Android's themed icons. The logo on the launch
screen (`frostagram/launch/`) is the same drawing without its background.

### Icons

There is still no `res/`, but Instagram ships its own icon set, so FrostAgram borrows
it: `Settings.igIcon(context, tint, names...)` loads the first of the named drawables
(`instagram_eye_off_pano_outline_24`, ...) from the host app and tints it. The icons then
match the rest of Instagram, and a name that disappears in a later build only drops the
icon. In an alcove they are 30dp, `PRIMARY` or `UNLIT`; chevrons are 20dp, `ON_SURFACE_VARIANT`.

### Switches

`CellarSwitch`: a lamp of 16dp on a beam of 26dp. At the left end it is `UNLIT`, at the right end
`PRIMARY` with a glow of 18dp around it. It follows RTL layout and tells accessibility services that it is a
switch. Its view is 64 × 48dp, and the whole row can be tapped.

### Single choice

`Settings.addChoices(...)`: a few words next to each other as buttons of the same width, the chosen one
filled.

### Disabled state

`setAlpha(0.38f)` on the whole row plus `setEnabled(false)` on the control. Never grey the
text by swapping its colour.

---

## Layout: pages, cards, and fitting the screen

### Pages vs cards

- **A task gets a page.** Settings, "Update available", the download progress. Use
  `Settings.newPage(context)` + `Settings.newPageDialog(...)`. Full screen, never a popup.
- **A question or a notice gets a card.** Restart? Enable the permanent lock? What's new?
  Use `Settings.cardFrame(context)` + `Settings.addCard(...)`, centred, dimmed behind.

The page scaffold is always: headline block → scrolling middle that absorbs the leftover
space → action row pinned at the bottom.

### The screen is not a fixed size — this part is not optional

Instagram targets a recent SDK, so its windows are **edge-to-edge**: system bars and the
display cutout overlap our dialog and nothing is inset for us. Left alone, the action
buttons end up under a three-button navigation bar.

`Settings.applyPageInsets(view, sideDp, verticalDp, maxWidthDp)` handles all of it: it pads
for `systemBars() | displayCutout()` and caps the content column (620dp for pages, 520dp
for cards) so rows don't stretch edge to edge on a tablet or an unfolded foldable. Every
root goes through it.

Two traps worth knowing before you write a layout that measures itself:

1. **`requestApplyInsets()` is asynchronous.** The first layout pass runs with *zero*
   insets. Anything that sizes itself from the available space must re-check on a
   `ViewTreeObserver.OnGlobalLayoutListener` — `addOnLayoutChangeListener` on a
   match-parent view never fires again, because its own bounds never change.
2. **A full-screen `Dialog` needs `window.setDecorFitsSystemWindows(false)`** or it may
   receive no insets at all. `Settings.styleWindow(...)` does this, plus clears
   `APPEARANCE_LIGHT_STATUS_BARS` / `..._NAVIGATION_BARS` so the bar icons stay light over
   our dark surface.

**Nothing has a fixed height.** Content that can grow — a settings list, a release-notes
block — goes in a scroller, and `Settings.boundToFrame(frame, card, growable)` shrinks the
nominated child when a card would otherwise be taller than the space available. That is
what keeps the buttons on screen on a short device.

### Checklist before shipping a screen

- [ ] Action buttons visible above a **three-button** navigation bar, not just the gesture
      pill (`adb shell cmd overlay enable com.android.internal.systemui.navbar.threebutton`,
      restore with `…navbar.gestural`).
- [ ] Nothing under the status bar or a cutout.
- [ ] Content that can be long actually scrolls, and shrinks rather than pushing the
      actions off screen (`adb shell wm size 2340x1080`, restore with `wm size reset` —
      Instagram is portrait-locked, so this stands in for landscape).
- [ ] No fixed heights, no fixed widths, no end-aligned action rows.
- [ ] Bar icons still light; the surface behind them is ours and dark.

---

## What not to do

- Don't introduce a second hue. If you think you need one, you need weight, size or space.
- Don't put rows on cards. They lie on the page, with a fading line between them.
- Don't explain what a name already says. No slogans, no line under the name of a page.
- Don't use ALL-CAPS labels anywhere.
- Don't put more than one filled accent button on a screen.
- Don't compute a height from `getDisplayMetrics().heightPixels`; it ignores insets,
  multi-window and foldables. Measure against the parent instead.
- Don't add a resource file. There is nowhere for it to go.
