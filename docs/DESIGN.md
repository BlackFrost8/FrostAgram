# FrostAgram design guidelines

Everything FrostAgram draws is part of one **cold cellar**: stone, old wood, glass and a
lantern, in **black with cyan as the only accent**. The settings are its wall.

Two hard rules:

1. **One hue.** Cyan, or the one colour picked under *Theme*, and nothing else: no purple, no brand
   yellow, no red. Other hues are only the user's to add, under *Advanced*. The greys lean slightly towards it. If something needs emphasis it gets the accent, more weight, or more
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

All values are for cyan, and that is how they are written in the code. In another theme each is the same
shade of that colour (`Shade.of`). So these are fields, not constants: read them while drawing, never copy one
into a constant, and wrap any other colour in `Tint.of`. With *Vibrancy* that shade is stronger
(`Shade.vivid`), so never judge a colour by its lightness on a page. Whatever is drawn belongs to one of the elements in
`Tone`, which can have a colour of its own: pass it along, `Tint.of(Tone.GLASS, 0xC8EBF0)`.

| Token | Value | Used for |
|---|---|---|
| `SURFACE` | `#000000` | Page background |
| `SURFACE_CONTAINER` | the page's | Blocks of text on a page. Cards are the same colour, see-through: `Glass.panel` |
| `SURFACE_CONTAINER_HIGH` | `#15252A` | Tonal buttons, a card raised over a page |
| `ON_SURFACE` | `#F0FAFC` | Primary text |
| `ON_SURFACE_VARIANT` | `#9CB3B9` | Supporting text |
| `UNLIT` | `#6F8990` | A lamp or an icon that is off |
| `OUTLINE` | `#5E7A82` | Lines in charts |
| `OUTLINE_VARIANT` | `#23383E` | Hairline borders |
| `PRIMARY` | `#00FFFF` | The accent: the chosen button, progress, the update dot |
| `TITLE` | `#00FFFF` | The names of pages and sections |
| `LAMP` | `#00FFFF` | Switches and icons that are lit |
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
right of every page, which says *Restart Instagram* once a change needs it. On a page about one thing out of several,
like the colour of one element, *Done* goes back to the others (`Pages.part`).

### The front page

`CellarWall`: a **lantern** (`Lantern`) that burns while Cold Cellar is on, its switch, and nine **alcoves**
on three shelves, one for each page. An alcove has one of Instagram's outline icons, its name, and in two or
three words how it is set. It is **lit** while something in it is on and dark otherwise, so the wall
can be read at a glance. No cards, no list.

### Rows

54dp minimum, label and maybe a line under it on the left, control on the right, directly on the page.
Build them, then call `sealGroup(context, group)`, which puts a line between them that fades at both ends.
**The whole row is the touch target**, not just the control.

### The tutorial

`Tutorial`: four pages for somebody new, one picture for all of them (`TutorialStage`) and a line or two under it. No more: it shows
what there is and explains nothing. What is on it works. The big lantern of the first page gives way to the cellar's own.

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

Red stays where it means something (likes, deleting, errors), and so do the colours to pick from while
making a story: those end up in what people post. Verified ticks follow the accent.

### The frost, and what floats on it

What FrostAgram adds to Instagram's pages shares them with its own views, so it stays quiet:

- **Backdrop.** Behind every page, Instagram's and FrostAgram's: a radial glow, `#06141A` in the middle through `#050C10` to `#04080A`, with particles
  in `PRIMARY` over it. They always rise, also when animations are turned off, and never take a
  tap. They fill the whole screen, status bar included. Never pure black: OLED
  pixels that are off light up late, and text scrolling over them leaves a trail. Themed chats keep their own
  background and get only the particles.
- **Windows.** Everything that opens over a page has the page's colour and no line around it. FrostAgram's cards
  (`Glass.panel`) are 72 % solid over a 60 % scrim (76 % behind a question), Instagram's sheets 80 %, since they lie over photos and
  captions. Nothing with an icon of its own may shine through one: the corner buttons fade while a card is open.
- **Notes.** Written on smoke, `#1A1C1C`: a hint of the theme and no more, so that it goes with any colour and any picture
  under it. Solid, since the tail overlaps the bubble.
- **No discs.** An icon or a letter where a picture would be has `LAMP` light behind it, 30 % in the middle and gone at 24dp,
  as in the arches of the settings.
- **An empty stories row.** Your own story stands in the middle, in line with your name, the arch and its lantern, with no words
  under it. As soon as there is a story to watch it slides to the left in 340 ms, and the row reads from the left as usual.
- **Room around the pictures.** 15dp from the bar at the top to a picture, as much from there to the line when it has no name.
- **The top.** New message on the left, your name in the middle without an arrow, the eye for the hidden stories on the right, 26dp, all in
  `PRIMARY`. No words and no shape behind it. It is at 35 % while nothing is hidden. Screen readers get its name.
- **A cellar that moves.** It is the same one at any size, down to the last stone. It slides and grows to its new place in 780 ms,
  starts and ends gently, and nothing in it is drawn twice or blended. Gone altogether, it fades in 260 ms.
- **A chat that goes quiet.** Its own row shrinks to 14 % on the way down, slowly at first, and is gone right before the end. It is one
  movement with the cellar that takes its place: both start in the same frame and take 780 ms.
  Where it ends there is light for a moment: that of the jars, or a wide shimmer of the lantern's on the wall of an empty vault, and none
  without a lantern. Several go 90 ms apart, the lowest first, six at most. One that is back comes up in the same time. While something is in
  front of the page they wait.
- **Your messages.** `#00596E` over `#006B82` to `#00778E`, from the top of the screen to its bottom: white on it has a contrast of 4.2 and
  more. The camera and the send button of a chat are the same.
- **Glass.** The day card is the same, without a scrim. Two lines at most. Instagram's search
  bar is `#1C3036` at 55 %.
- **Cellar.** No outlines: stone, wood and glass are pale, see-through shapes with uneven edges that
  show by the light they catch, and fade towards the ground. `PRIMARY` is only light: the lantern's,
  and what glows in the jars. The lantern sways by two degrees, the lights in the jars breathe at their own pace.
  Moved with the phone, the lantern hangs up to 42 degrees to a side and needs a few seconds to rest; liquid is quicker, has a thin
  pale surface, and no two jars next to each other are in step.
  No names, no faces. A tap on a jar lets its chat out. Only one with a chat in it has light: a dot, a dim
  glow that never goes out, and a trace of it around the glass. An empty one is glass and liquid, without a dot. The light comes and goes in 600 ms.
- **Stickers.** Things standing in the cellar: one colour, solid, with all the texture of the picture. They stand
  behind the mist, in the layer they were given, and never glow. The lantern lights them, more on the side that faces it and
  less further away. The one being moved has four corner marks, on its own page only.
  Without the lantern they have one dim light all over and no lit edges, and without the cellar a brighter one (90 %).
- **Barrels with something in them.** Open, with a dark inside and a thin pale rim. What is in one gets darker towards the
  rim and never shows through the wood. Glass lets a good half of what is behind it through.
- **Layers.** One row each, the one in front at the top, with a small picture and two short lines to drag it by. What is in a
  barrel is indented under that.
- **Corner buttons.** Bare `PRIMARY` icons, no disc and no edge, 16dp from the side and 12dp over the tab
  bar: a sheet of paper on the left for the notes, a chat bubble on the right for the quiet chats. Each
  card opens from its button's corner over a 60 % black scrim; a tap outside, the cross and Back all close it.
- **Bottom bar.** No shape at all: the page fades to near black under the icons, over the whole
  width, and a pill of the search bar's colour marks the chosen one.
- **Greys.** Dark greys keep their lightness and lose a third of their red, so `#25282D` is `#192931`.
- **The day.** `TodaySheet` and the notes share one card (`PageSheet`). Its chart has a single cyan:
  `PRIMARY` for today, the same at 40 % for the days before, 22dp bars, one number at a time.
- **No edges.** Nothing over the frost repeats the page's own colour, `#0C1014`: next to the frost
  it reads as a cut-out.
- **Nothing is covered.** What does not fit next to the chats is not shown.

### App icon

`design/frostagram-icon.svg` is the source: Instagram's camera outline with the cellar's
lantern hanging in it, in a cyan gradient on black. `AppIconPatch.kt` puts the images rendered from it
(`patches/src/main/resources/frostagram/icon/`) in place of Instagram's launcher layers, at
every density, along with a one-colour version for Android's themed icons. The logo on the launch
screen (`frostagram/launch/`) is the same drawing without its background.

Those are the cyan ones. For the other colours at the top of the *Theme* page `LanternIcon.kt` writes the
same drawing as vectors, so a change to the SVG has to be made there as well. A launcher icon cannot be
recoloured while the app runs: each colour has an entry of the launcher, all but one switched off, and
`AppIcon.java` switches them once the app is left. They are the entries Instagram brings for icons of its
own, so its code knows them, and one of them has Instagram's icon. A colour in between gets the closest.

### Icons

There is still no `res/`, but Instagram ships its own icon set, so FrostAgram borrows
it: `Settings.igIcon(context, tint, names...)` loads the first of the named drawables
(`instagram_eye_off_pano_outline_24`, ...) from the host app and tints it. The icons then
match the rest of Instagram, and a name that disappears in a later build only drops the
icon. In an alcove they are 30dp, `PRIMARY` or `UNLIT`; chevrons are 20dp, `ON_SURFACE_VARIANT`.

### Theme page

The lantern on top shows the colour, its code under it can be typed over. Then twelve colours, and
two sliders whose tracks show what they lead to: *Color* goes around the hues, *Shade* from the
deepest that can be read on black to nearly white. The page itself follows as the slider moves. Codes
are in small letters: capitals are hard to tell apart in this font.

*Vibrancy* is one row with a switch under the sliders. *Advanced* is plain text across from the page's name, no button, so that it is on the screen however many presets there are. Its list has one row per element with its colour at the
end, and a ring around the ones that were picked. A preset is a spot in the theme's colour on the left and up to three others on the right. The page of an element shows a piece of the cellar, a word, a
line or a disc in that colour, and has a third slider, *Strength*, from grey to full, next to *Shade*. Everything
fits without scrolling.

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

- **A task gets a page.** Settings, the download progress. Use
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
