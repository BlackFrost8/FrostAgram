# How FrostAgram works

This page is for contributors and for anyone who wants to check what the patches change.
For installing and using the app, see the [README](../Readme.md) and the [installation guide](INSTALL.md).
To build the APK yourself, see [Build from source](BUILD_FROM_SOURCE.md).

Patches locate their injection points by **fingerprint** (matching code by
stable traits like class names, strings and method shapes) rather than by
obfuscated names, so they keep applying across Instagram updates. The runtime
logic lives in compiled extension classes that are merged into the app.

## Settings hook
A fingerprint matches the main tab-bar binder and injects a watcher on it. The
watcher adds a FrostAgram button to the header of the user's own profile (the
one with the "Create" button on its left), just before the menu button, and puts
it back on any layout pass where Instagram rebuilt the header; it carries the red
update dot. It also resolves the
tab ids via `Resources.getIdentifier(...)`, grabs the Home tab (or the first
visible tab when Home is hidden) once laid out, and installs a long-press
listener. Either one
opens the settings, full screen: a cellar wall with an alcove for each page
(`CellarWall`), all backed by `SharedPreferences` (`feurstagram_prefs`). The same
hook installs the navigation-tab/Notes/Instants hiders, the hidden-tab swipe
skipper and the cold-start landing-page redirect.

## A new installation
`FirstRun.java` holds what a new installation starts with where that is not the default in `Config`: Cold Cellar with
*Quiet everyone*, its colours, and a few switches. It is written into the preferences once, as if it had been chosen there,
before the first setting is read (by `Tint`, which comes before there is an application, or by `Config`). Only empty
preferences are new: every version so far wrote something down at its first start, so an update changes nothing. To change
the setup, change that file, not the defaults, which count for everybody who never touched a switch.
`tests/test_first_run.py` covers it.

## Cold Cellar
When Cold Cellar is enabled, or Notes are blocked or behind their button, the Direct inbox uses Instagram's
view-based list renderer, including on accounts assigned the fully Compose inbox.
The renderer choice is applied both to view setup and data delivery.
Instagram 458 also has a second Home page ("feed switcher", with "Following" and "For you" side by
side), which its server gives to some accounts. Its stories tray is not the one described below, so
while Cold Cellar is on, the method that makes the Home page returns the plain feed
(`Quoicouview.keepsPlainHome`).
The list uses an `IgRecyclerViewAdapter`: a list of models, each drawn by
the row type registered for its class. The patch registers one more row type,
`StoriesTrayRow`, in every such adapter (it is made a subclass of Instagram's
obfuscated row and holder base classes at patch time), and hooks the adapter's
list updates so the inbox's list gets the stories row right after its search
bar (the search bar's obfuscated list models are found at patch time). The row holds the
feed's own stories tray: Instagram keeps every tab's page alive, so the feed
keeps the tray up to date while it is drawn in the inbox. A tap opens the story
exactly as on Home, growing out of the avatar and shrinking back into it on
close: the feed tray controller's "is the feed visible" checks accept the tray
in the inbox, and the controller, a lifecycle listener of the feed fragment,
follows the inbox's resume and pause instead, together with its data controller.
Returning to Messages runs Instagram's client-side story sort, and pulling to
refresh also requests new stories. The viewer is added over the
inbox rather than replacing it, so closing it does not wait for the inbox to be
rebuilt. The feed header's notifications
button is moved to the inbox header the same way. The story camera is the swipe
navigation's panel left of the tab pages, which Instagram only turns on, and only
lets a swipe from the main page reach, while Home is the current tab: both "is
Home current" checks of the tab controller accept Messages, and the tab pager
tells the swipe navigation it cannot scroll onto the hidden pages left of
Messages, so the tray's "Your story" (+) and a swipe to the right open the camera. A third patch keeps the hidden
Home out of the tab Back history. Instagram has several main layouts, picked per
account and sometimes per launch: the mode answers the override they all read
first, so it always gets the one with a tab pager and a Messages tab. The pager's
pages load when first shown, so the feed's page is told to load right away, for
launches that do not start on Home.

## Quiet chats

*Quiet chats* (`QuietChats.java`, `QuietChatsPatch.kt`) keeps chosen
people off the Messages tab until they send something new. Nobody is blocked and nothing
is sent to Instagram: messages arrive and notify as usual, only the list is shorter.

- **State.** The patch hooks the method that builds one inbox row from its thread, and
  reports the thread's key, title, Instagram's own unread check and its last-activity time.
- **Filtering.** The patch also hooks the method that publishes the finished inbox list
  (its `InboxViewModelGenerator.calculateAndApplyDiffUpdate` trace name survives). Rows
  of quiet chats with nothing unread are taken out there, before the list is compared
  with the one on screen, and upstream of both the view inbox and the Compose one.
- **Search.** The same list carries the inbox's inline search results. While a search is
  in progress it is left alone, which is how a quiet chat's history is found again; the
  person's profile (*Message*) works too.
- **Identity.** A one-to-one chat is stored by the other person's account id, a group by
  its thread id, in the app's own preferences (`quiet_chats`). The chats offered on the
  settings page are the ones the inbox has listed since the app started.
- **Ghost mode.** With *Hide read receipts* on, Instagram marks an opened chat as read on the phone, but
  the request that would tell its servers is not sent: `GhostModePatch.kt` has the one method that sends it
  report success instead. The servers therefore go on calling the chat unread. `QuietChats.isUnread` sits in
  Instagram's own check for that and answers "read" for everything up to the message the chat was opened at, also
  after a restart. A newer message, or marking the chat as unread by hand, makes it unread again. Instagram sets the
  time of a new message a moment before the message itself, so what comes in while a chat is open only
  counts as read once Instagram still says so two seconds later. This is kept per thread: the same
  person's chat with another account of yours is not touched.
- **Failure.** A chat whose state is unknown is shown. A signature that no longer matches
  fails the build rather than hiding messages at run time.

- **Quiet everyone.** One preference (`quiet_everyone`) applies the same rules to every
  chat. The list of chosen chats is not touched. A second one (`quiet_everyone_until`) holds
  the time it ends at, if it was started from the *Today* panel; whoever asks after that ends it.
- **Set hours.** `FocusTimes.java` keeps the hours of *Settings → Focus* (`focus_times`) and tells
  `isEveryone` whether it is one of them. Nothing runs in the background: that is read off the clock,
  and the page looks again at the next change while the app is open. Ending focus by hand during set
  hours lasts until these are over (`focus_skip_until`). `FocusSettings.java` is the page.
- **Silence.** `AndroidCallsPatch.kt` sends every notification Instagram posts through `FocusSound.java`.
  While everyone is quiet it is posted as part of a group that leaves the sound to its summary, as
  Android's own library does for a silent one. Calls, uploads and services stay as they are.
- **Stories.** `QuietStories.java` and `QuietStoriesPatch.kt` take the same people out of the
  list the story tray is given, once everything they posted was watched. A picture stays until
  the story viewer has closed into it, then the tray is refreshed. Quiet people whose stories
  you also muted in Instagram stay out, since it never marks those as new. Your own entry is
  never taken out, and a person's profile still shows their stories. Instagram also puts
  people's highlights in the tray; those follow *Quiet everyone* and the two switches below.

- **Everyone else's stories.** Two switches under *Feed → Stories* use the same
  hooks for people who are not quiet: `hide_muted_stories` (on by default) leaves out those
  Instagram marks as muted, `hide_watched_stories` those whose stories were all watched. Nothing
  is muted or unmuted, and nothing is sent. Muted people are never shown, not with a new story,
  not in a peek, and are not counted among the hidden. Muting someone only sets their mark, so
  the list the tray was last given is looked over on every layout pass and asked for anew when
  someone in it was muted since. Instagram's story viewer passes muted people over by itself.

- **New stories.** Whether someone has a new story is only known from Instagram's answer to the
  tray's request, which it sends when the feed comes back on screen. In Cold Cellar mode it never
  does, so `FreshStories.java` sends it through the same way as pulling the page down: on
  coming back to Messages when the last answer is over two minutes old, and every five minutes on it.
  `Block.onRequest` tells it of each request for the tray, so Instagram's own (it sends one as the
  app starts) counts too and is not repeated.

- **More people.** Instagram gets the tray's people in groups, the next one when the tray is
  scrolled. While fewer than four others are left, `QuietStories` asks for the next group itself,
  with the call the scrolling makes, which does nothing when there is none or it is at it already.

`tests/test_quiet_chats.py` covers these rules on a plain JVM.

## Messages page
*Messages* in the settings has five extras, all on by default and applied at once.
`MessagesPage.java` looks the page up by Instagram's view ids on every layout pass and lays them
in it; what follows Instagram's own views is moved just before each frame. A page without those
ids stays as Instagram made it.

- **Notes button** (`NotesButton.java`, `NotesButtonPatch.kt`). The inbox's list is a list of
  models, each drawn by the row type registered for its class. `Hiders.onListUpdate` takes the
  model of the notes out of the list and keeps it. The patch shows the extension the row types of
  every list being set up, and it remembers the one for notes. The button has that row type create
  and fill its own view in a card, so the notes, their updates and replying are Instagram's. If the
  row type was never seen, the row stays in the list. It is in the lower left corner. Blocking *Notes* removes the button as well.
- **Quiet chats button** (`QuietChatsButton.java`, `Pictures.java`). In the lower right corner, over Instants if they
  are not blocked, while there is anyone quiet or message requests have no other way in. Its card has a row for those, then lists the chosen chats, and with *Quiet everyone* the other hidden ones,
  latest first. A dot on the button says there are requests. A tap sends Instagram's own link for a chat, `instagram://direct-thread`, to the
  screen it is on, with the thread's id, or the person's when the inbox has not loaded their chat
  yet. Pictures come from the address Instagram got for them. One that does not arrive is asked for up to four
  more times. Small copies are kept in the app's cache (`frostagram_faces`, at most 400), so the list is complete at once.
  Instagram only loads older chats as the inbox is scrolled, and with most of them quiet there is nothing to scroll. So
  while a chosen chat is still unknown, `QuietChats.askForMore` calls Instagram's own "load more", one page after the
  other and at most 15 times after a start.
- **Day card** (`DayCard.java`, `UsageClock.java`). Only shown when all chats fit on the screen
  with room left. The time is counted from when an Instagram screen is resumed until it is
  paused, and seven days of it are kept in the app's preferences (`usage_day`, `usage_ms`,
  `usage_past`). A tap opens `TodaySheet.java`: the week as bars (`WeekChart.java`), a daily goal
  (`daily_goal`, in minutes), which draws a line on the card, and the focus timer.
- **Cellar** (`CellarScene.java`, `CellarArt.java`). Takes the room between the last row (or the day card) and the tab
  bar while any chat is off the page (`QuietChats.awayCount`), if there is enough of it. The more
  room, the larger it is, and the more of its floor is in sight. There is one drawing for all sizes, 384 by 516 dp with eighteen jars,
  and `CellarArt.scale` says how big it is in a frame of some height. What stands still is painted once into a bitmap; the lights, the lantern and the
  mist are added with every third frame of the frost, or on their own twenty times a second without
  it, or not at all when animations are turned off or another page is on the screen. It has no words. A tap on a jar has its chat
  come out, one anywhere else opens the *Today* panel, and
  every other touch is passed on to the list under the drawing, so that can be pulled to refresh. When it gets another place,
  `CellarGlide` draws it on the way there, at every size in between. If that changes again before it is there, it goes on from where it
  is and as fast as it is by then. Only other contents, such as a new sticker, are faded in. While everyone is quiet, Instagram's round "+" for older chats after the last
  row is transparent. *Cellar scene* (`quiet_cellar`) turns the drawing off, and so does turning off
  Cold Cellar (`Config.isCellarShown`). `CellarArt` then paints nothing but the stickers, evenly lit and in the same
  places; one that is in a barrel stays where that would be. Only a tap on a sticker opens *Today* then.
- **On the way there** (`QuietFlight.java`). `QuietChats` compares every list of the inbox with the one before: a chat that was in
  it and rests now goes down, one that rested and is back with something new comes up. The rows are taken as they are on the screen, right
  before the page gets its new list. Which one belongs to a chat is known by its place in the list the adapter got
  (`QuietFlight.onUpdate`), since the rows of some accounts are Compose and have neither ids nor text to go by. What goes is a
  recording of the row on a view over the page, what comes up is the row itself. The cellar gets the room of a row that goes, and
  `CellarGlide` does not start before that row does: both take as long and go by the time of the same frame. A chat is another
  activity, so on the way back from it the recording is there from the first frame the list is without the row. It decides nothing:
  without a cellar, a row or animations the list changes at once.
- **Who is in which jar** (`Jars.java`). Every jar has a number of its own (`Thing.id`; those that follow the chats are numbered by
  shelf), and `cellar_jars` keeps the chat for each. Only quiet chats with a message of the last 24 hours get one (`isRecent`); the
  jar of a chat is empty again after that, which is seen to with every new list and every tap. Only jars with a chat have light in them (`CellarArt.lightUp`); the pictures
  on the pages for colours have it in all of them. `spot` has the others go to the middle of the
  vault. One that goes in with all jars taken gets that of the chat whose last message is the oldest. A tap (`QuietChats.tap`) only has the
  list built again with that chat in it, until the jar is tapped again or the page is left (`onLeft`): for another tab, or
  for another activity of the app. That is not kept after a restart. Nothing is opened and nothing is sent.
- **Stickers** (`Stickers.java`, `CellarSettings.java`). `StickerPicker` is a small activity of FrostAgram's
  own, declared by `StickerPickerPatch.kt`, that opens the gallery (or the photo picker, where there is none) or Android's file picker, and gets only
  what was picked. It asks for no permission. Pictures inside other apps' private folders cannot be reached by any app.
  `StickerFilter` takes a plain background out from the edges inwards, gives the outermost points the tone of what is farther
  in (they are mixed with what was behind them), and keeps how light and how solid each
  point is, not its colour. It spreads the tones out, brings up small differences next to each other, so that a
  black cloak still has its folds, and moves the whole towards the darkness of the cellar. A very dark picture that is
  black along a whole side was cut from a black background: what is left of that fades out. `CellarArt` puts the
  colours in while painting, so stickers follow the theme, and lights them from where the lantern hangs: they get
  darker with the distance, and only edges that face it catch light. The filtered copy is at most 640 pixels wide or high. Next to
  it is one with its own colours, at most 1280, which `StickerCrop` cuts from, so a crop can be undone. Both are in the app's
  `frostagram_stickers` folder, where the cache cleaner does not go; place, size, angle, mirroring, crop and layer are in
  `cellar_stickers`. With stickers in it, the
  cellar also shows while nobody is quiet, if there is room. *Soft edge* (`StickerBrush.java`) is a page with a
  brush. What it takes away is a third file, `.gone`, for the whole of the unfiltered copy, so that it stays in place when the
  sticker is cropped anew; the filtered one has it taken out already. Wherever the brush was, the outline itself goes three
  times as fast (`Stickers.Brushed.cut`): at half strength it would still be there as a line. The lantern's light only
  catches on edges that are sharp (`StickerFilter.sharp`). *All edges* (`StickerFilter.edges`) fades a shape by
  how far each point is from its outline, and thin parts from their own middle, so that they do not vanish.
- **Jars and barrels** (`Cellar.java`, `Thing.java`, drawn by `Wares.java`). At first they are arranged by `CellarArt`: eighteen
  jars and two barrels. The first change on *Jars and barrels* turns each into a thing of its own
  (`cellar_things`), up to 40, and that is how it stays until *Reset*. A jar that is let go of
  comes down on the shelf, barrel or ground under it.
  With nothing but stickers in it the cellar has no shelves. `cellar_dark` takes its lantern away: stone and stickers then have
  the same dim light everywhere, and only jars with a chat glow.
- **Movement** (`PhoneMotion.java`, `Sway.java`, `Liquid.java`). While a cellar is being drawn, the accelerometer and the
  gyroscope are read fifty times a second; a second after its last frame they are let go of. Neither needs a permission, and nothing of
  it is kept. `Sway` has a few things that swing: gravity, pushes and turns pull them somewhere, and they go past that
  before they rest. The lantern is turned by one of them. Jars are painted without their contents then, and `Liquid`
  fills them in every frame, level with the ground and always as much of it, cut to what a mask says can be seen of the
  jar. As long as something swings every frame is drawn, afterwards it is as before. Held on its side, as in bed, everything hangs
  straight again. *Messages → Movement* turns it off (`cellar_motion`) or sets its strength (`cellar_motion_strength`, 0 to 19,
  9 for as it would be). A stronger one makes pushes count for more, but never tilts a surface past level.
- **Layers** (`Cellar.order`, `LayerSettings.java`). Stickers, jars and barrels are one list from the back to the front, and
  `CellarArt` paints it in that order. A barrel takes out what is behind it, glass some of that. *Forward* and
  *Backward* go past the next thing that touches the chosen one. While something is dragged, what is behind and what is in
  front of it are two pictures, so it stays in its layer. As long as jars follow the chats, all of them are one layer.
- **In a barrel.** A sticker or jar with the number of a barrel (`in`) has its place from that barrel's mouth, and moves and
  turns with it. The barrel is painted in two parts with its contents between them, cut off at the front of the rim.
  `CellarArt.move` puts it in when its foot is dragged into the mouth, makes it smaller if it is too wide for that, and has at
  least a third of it stick out. It comes out, as big as before, once it is lifted off or pulled past a side or the bottom.
- **The stories row's balance** (`StoriesTrayRow.Host.balance`). While the tray holds nobody but you, your own story is moved
  to the middle of the row; with somebody else's story, or while the hidden ones are shown, it is where Instagram has it.
  Only a translation of the tray's frame, worked out before every frame and undone when the tray leaves the row. The words
  under your own picture are out of sight. The same way the pictures are 10dp higher than Instagram has them. The row
  itself is lower by that (`high`), and ends right under the picture while there is no name. It changes its height along with the slide, and
  `MessagesPage` tells the cellar the final one at once (`yetToGrow`), so that it changes only once.
- **The top** (`InboxTop.java`). In Cold Cellar mode the button for a new message is on the left: Instagram's whole group of end
  buttons is moved there, as it is, unless something is there already. The eye lies in its place, on the page.
  A tap has `QuietStories` let those through whom it leaves out, the next one ends that. With nobody left out it is
  faint. Your name loses its arrow, and still opens the list of accounts. That, and the colours of the name, the buttons and the + on
  your story, are seen to before every frame, since Instagram
  sets its bar up again whenever it likes. Without Cold Cellar, or with *Hidden stories* off, everything stays in its place. People
  muted in Instagram are neither counted nor let through; everybody left out because their story
  was watched is, also those chosen in *Quiet chats*.

- **The line under the stories.** `StoriesTrayRow.Host` draws it, fading out at both ends.
- **What Instagram puts above the chats** (`InboxHeader.java`, `InboxHeaderPatch.kt`). The search bar
  and the words "Messages" and "Requests" are rows of the same list, and left out of it like a quiet
  chat's. Two switches under *Instagram's own* bring them back (`inbox_search`, `inbox_heading`). The
  patch finds the heading's model through the one section Instagram names `INBOX_HEADER`, and the
  call its "Requests" makes, which the row in the quiet chats card uses.

Chats, pictures and times the extension keeps in memory belong to one account. `QuietChats.onSession`
drops them once a row is built for another one.

`tests/test_messages_page.py` covers the time counter, `tests/test_quiet_chats.py` the peek and
what the page is told about the list.

## Rising frost
*Look → Frost* has two switches, both on by default: the frost rising behind every
page, and see-through bars. The glow it rises over is always there; the first switch only
governs what moves.

- **One frost** (`Frost.java`, `FrostParticles.java`). One particle per 9000 square dp of the
  window, at most 90, always moving up, at the same speed on a 60 and a 120 Hz screen.
- **Tiles.** Instagram paints the same colour (`#0C1014`) behind its pages, their lists and their
  headers. On every layout pass, and as lists scroll, each plain background of exactly that colour
  becomes a tile, also as the state or layer of another drawable. Shapes and drawings of Instagram's
  own classes are drawn once into a 16-pixel bitmap to see whether they come down to it. A tile
  paints the piece of the frost that belongs where its view is in the window. A tile is as solid as
  the colour was, so a header still covers what scrolls under it, and the pieces meet without an
  edge. It extends Android's `ColorDrawable`, since Instagram reads and sets colours on its own
  backgrounds. Views that moved are drawn again before the frame, so the frost stands still while
  pages slide over it.
- **Compose screens** (`FrostBackdropPatch.kt`) paint backgrounds with one function. The patch finds
  it through the chats of the inbox and has it leave the page's colour out; the view such a screen is
  in is a tile. Circles are drawn past that function, so the greys of those are changed where Compose draws them, as
  for the tails of the notes' bubbles. The light theme is not touched.
- **Notes' bubbles** keep their grey for the background, the tail and the dots in one register. The patch finds the function by the
  `NoteCustomTheme` it takes and passes that grey through `Frost.noteColor`; the older bubble, a view, through
  `Glass.bubble`. Both give `Tint.bubble`, which is remembered so that it is not taken for another grey and changed again. A note
  whose author gave it a look takes another way and keeps it.
- **Windows over a page** are Instagram's sheets, dialogs and menus. A sheet comes after `background_dimmer` in the
  same parent, a dialog or menu is a window of its own. Their `#191C1F` becomes the colour of the page
  (`Tint.window`), 80 % solid. A round shape keeps its class, since Instagram changes its corners as it is dragged,
  and gets a colour filter: a tint would lose against Instagram's own filter. What has the same colour again within a
  sheet paints only the dust, unless something lies under it, as the end of a list does: then it is solid.
  A sheet over a reel has other colours, and keeps them.
- **Themed chats** keep the picture or gradient behind them, with only the dust over it.
- **Only the front one.** Instagram keeps several full-size layers on top of each other, and whole
  pages behind the one that shows. `Frost.findFront` finds the view that fills the window in front of
  everything, and what is behind it paints nothing. While a page slides or fades, all of them do.
- **Rest.** Nothing moves while no tile can be seen, which includes anything else that fills the
  window: a video, or a plain background of another colour, as behind a story.
- **Glass bars** (`Glass.java`, `GlassBarsPatch.kt`). The pill behind the bottom bar is a drawing
  class of Instagram's; the patch has it ask `Glass.drawBar` first, which darkens the page towards the
  bottom instead. The colour of the search bar over the chats passes through `Glass.fieldColor`, and
  changes with the next start. A bar Instagram makes see-through itself, as over a reel, is left alone.
- **Dialogs** are windows of their own. When an activity loses the focus, the windows there are now are
  looked through as well.

`tests/test_messages_page.py` covers the frost's movement and which colours give way.

## Watched stories
Instagram keeps a record on the phone of how far each person's story was watched, and
reports it to its server in batches. Two things could light a watched story's ring again:

- **The clean-up on *Done*.** It wiped `pending_reel_seen_states_*` from the cache folder, the
  reports not sent yet. `CacheCleaner` now leaves every `pending_*` file alone
  (`tests/test_cache_cleaner.py`).
- **Going back to the server's answer.** With each new tray, Instagram compares its record
  with the server's, and gives up its own when the server stays behind for too long, as it
  does when a report was lost or when Ghost mode holds it back. `QuietStoriesPatch.kt` removes
  that step, so the record only moves forward.

Instagram only knows whether an entry of the tray has something new once its stories are
loaded, which after a start they are not. `QuietStories.onWatchedCheck` corrects two wrong
answers, inside Instagram's own check, so the ring and the row always agree:

- **Highlights** come without a time and count as new until opened. They are watched if the
  record reaches their last picture, whose id holds when it was posted.
- **Stories that never come.** The tray can announce a story its server then does not send. With
  all the others watched, the time announced is kept in `stories_nothing_more` (account id and
  time, for two days), and the person stays out until something newer is announced, or that
  story does load.

## "Set up on new device" pages
These pages, which ask for the contacts and the location, are not Android's permission
prompts. They are promotions chosen by Instagram's server (`ndx`, "new device experience"),
sent again at each launch until the server hears that they were shown. That report most likely
travels with the telemetry that *Block telemetry* stops. The popup patch hooks the methods that
open a page sent by the server and skips those named `com.bloks.….ndx.…`, while *Instagram
popups* are hidden. Access can still be given in Android's settings.

## FrostAgram colours
Instagram's look comes from four places, and `patches/display/` changes each at its source, so
no screen has to be patched by itself. `FrostPalette.kt` decides what a colour becomes.

- **Theme values** (`FrostResourcesPatch.kt`): named entries such as `igds_color_gradient_pink`
  or `igds_color_link` in Instagram's styles, its few shared blues, and the drawings that hold
  the gradient. The launch screen's logo is replaced here as well.
- **Compose screens** (`FrostColorsPatch.kt`): newer screens do not read the styles. Their light
  and dark themes are classes that pick from three palettes; the patch finds them by that and
  changes what they pick, not the palettes, which the story tools use too.
- **Gradients in code**: lists of colours made only of the brand's, from its purple or pink to
  its red or yellow. Longer lists are palettes to pick from and stay.
- **Story rings**: Instagram's server can send a ring's colours, so they are only known while the
  app runs. `FrostColors.ringColor` takes the place of `Color.parseColor` where rings read them.

- **Pages laid out by the server**, such as most of Instagram's settings, bring their colours along as
  text. One function reads them all; `FrostColors.screenColor` has the last word on what it returns.
- **Chats**: a chat's theme (`DirectThreadThemeInfo`) has its colours as text too. `FrostColors.chatColor` exchanges the three of the
  theme every chat starts with, for your messages and the buttons that share their colours, and leaves all other themes alone.
- **Single colours in code**: links, ticks and labels whose colour is written into a method. The patch takes methods with one of a few
  known blues or pairs of the brand's, and leaves those with a green in them (rainbows), with many colours (palettes to
  pick from), and all that have to do with stickers and posts.
- **Illustrations** (`Illustrations.java`): the pictures over pages like *Take a break* are only names in the app and come from
  Instagram's servers. The patch marks their files; once one is loaded, its purple, pink, yellow and blue become shades of the theme.

`tests/test_frost_colors.py` covers the rings, those pages, chats and illustrations, and that the extension and the patches use the
same ramp.

- **Greys.** `FrostPalette.grey` tints the dark greys of the palette, except those that end up in what
  you post; `Glass.grey` does the same for the backgrounds of Compose screens.
- **Illustrations** (`FrostArt.java`) are not in the app: Instagram downloads them into a drawing class
  of its own as they are shown. Each is sampled once it has arrived, and recoloured with a colour
  matrix if the brand's gradient is all the colour it has.

### A theme of another colour
All of the above is written down in cyan. With another colour picked under *Theme*, each shade is
exchanged for the same shade of that colour as it is used:

- **Vibrancy** (`theme_vivid`) passes the result on to `Shade.vivid`: a greyish shade gets more of its hue and a dark one
  a little lighter, greys without any hue, white and the accent stay as they are, and fills under white text stay dark
  enough for it. The cellar and the frost are drawn a third more solid. It works with cyan too.
- **What a shade becomes** is `Shade.of`: every one is some black, some cyan and some white, and only the
  cyan is exchanged. The accent becomes exactly the colour. Fills under white text and dark greys never get
  lighter than they were, since yellow is much lighter than cyan, for example. Close friends stay
  blue, or get Instagram's green back in a blue theme. A colour too dark to be read on black is brightened.
- **FrostAgram's own pages** ask `Tint.of` for each colour as they are drawn, so they change at once.
- **Colours in Instagram's code** go through `Tint.themed` right after they are loaded; the colours patch
  puts the calls there.
- **Colours among Instagram's resources** cannot be changed in the app, but Android 11 and later lets an
  app lay a second resource table over its own. `TintTable` writes one with only the colours
  the patches touched, by their names, and `Tint.load` hands it to Android for each screen, right before
  Instagram makes its own copy of that screen's resources (`ThemePatch.kt`).

The last two take effect with a restart, which *Done* offers. On Android 9 and 10 there is no *Theme*
button. With cyan and no Vibrancy none of this runs. Should Instagram fail to start twice in a row with another
colour, or be closed within its first three seconds both times, FrostAgram goes back to plain cyan by itself, as
the settings could not be reached otherwise.
The app's icon and Android's own launch screen are drawn before the app runs, and stay cyan.

**Elements with a colour of their own** are the entries of `Tone.java`. Each has a place in the list, the
shade it has without a choice, and how light or dark it may be, so that text on it or in it stays readable.
`theme_tones` holds the chosen ones. Only the twelve colours at the top of *Theme* clear it (`Tint.show`).

A **preset** (`Preset.java`, `theme_presets`) is all of it at once: the theme's colour, the elements' own ones and Vibrancy.
Up to twelve can be kept under *Theme*. The one that matches the colours of now has a ring, and can be removed.
- FrostAgram's pages and the cellar ask `Tint.of(Tone, shade)`. Within an element its shades keep their distance:
  a picked colour replaces the main one and the rest move with it.
- The patches give every colour they touch the element it belongs to (`FrostTone.kt`, in the same order as
  the first entries of `Tone.java`): in the code as a number passed to `Tint.themed`, among the resources as part
  of the name, `frostagram_<element>_<shade>`.
- Windows and sheets have the colour picked for *Background* until they get their own (`Tint.window`).
- Text, icons and lines are not cyan and stay Instagram's until one is picked. Only the dark theme's
  values are replaced (`values-night`); the light theme keeps its own.
- The fallback to cyan after two failed starts clears Instagram's elements as well.
- Picking a colour for the theme clears all of them.

`tests/test_theme.py` covers the shades, that text stays readable in them, the elements and the table,
`tests/test_frost_colors.py` that `Tone.java` and `FrostTone.kt` agree, and `tests/test_stickers.py` the filter.

## Content response filtering
Instagram sends requests through its own Tigon transport, with its own authentication,
parameters, scheduling and retries. FrostAgram no longer throws a network error to
hide a surface. After a successful response arrives, an incremental JSON filter
empties the root content lists for surfaces the user blocked, retaining metadata and
security messages. Pagination flags for an emptied surface are disabled locally to
avoid repeated automatic load-more requests. The full response still crosses the
network; it is not displayed, and media URLs removed from the response are not fetched
just to imitate a view.

The filter handles UTF-8, nested objects, escaped strings and arbitrary transport
chunk boundaries without buffering a full response. Non-success HTTP responses pass
through unchanged. Parse hooks also suppress home feed units and story-tray entries.

## Telemetry blocking
With **Block telemetry** on (the default, *Privacy* in the settings), the
requests that upload Instagram's usage analytics are cancelled as they start, the
way a network failure would: the Pigeon/Falco event batches (`/pigeon_nest`,
`/logging_client_events` on graph.instagram.com and graph.facebook.com), the
experiment-exposure log (`/launcher/mobileconfiglogging/`), activity-feed impression
logs (`/news/log/`) and Meta's ad-measurement pixel loaded into the in-app browser
(`/fbevents.js`). Nothing else is cancelled: sign-in, two-factor, integrity and
security checks, configuration, uploads, messages and every content request keep
Instagram's native behaviour, and read receipts and story views are left to the
ghost-mode options. The toggle is independent of **Ads** and is not frozen by the
permanent lock. Turning it off restores Instagram's own telemetry.

FrostAgram adds no synthetic views, interactions, heartbeat requests or background
polling. This does not establish why an account was restricted, and does not
guarantee protection from restrictions.

## Feed item filtering
Endpoint selection alone cannot separate ads and "suggested" units that Instagram injects
**inline** into the Home Feed payload — they arrive inside the normal
`/feed/timeline/` response, not on a separate URL. A second fingerprint matches
the feed-item JSON deserialiser (by the stable wire-format type tokens like
`clips_netego` and the `parseFromJson` method name) and rewrites a blocked
unit's type token to an invalid one. Instagram's own parser then routes it to
its "unknown FeedItem type" branch and drops it — no crash. Ad/promo units are
gated on the **Ads** toggle, suggested/netego units on the **Suggested
accounts** toggle.

Reels in the feed are ordinary posts (`media_or_ad`) or suggested ones (`explore_story`); only the
media says what it is. The media parser hands every `product_type` it reads to `Block`, and a unit
whose media said `clips` ends up empty when the Home feed is blocked, the way a sponsored one does for
**Ads**. Not while the Home page itself is hidden, as in Cold Cellar mode: its page is kept alive, and with too few
posts its loading circle would never stop. The parser tells its fields apart by the hash of their names, so the patch finds the branch
by the hash of `product_type`.

## Reels and Home
Reels have no setting of their own. `Config.isReelsBlocked` is true while the Home feed is blocked or the Home
icon is not in the bottom bar, as in Cold Cellar, and all rules about reels ask that. An installation with the
permanent lock that had blocked Reels before keeps them blocked. `tests/test_reels_rule.py` covers it.

## Stored reels
Instagram keeps the last reels it got for the Reels tab in the account's preferences, among settings
that have to stay. `ReelsCachePatch.kt` makes that one read return nothing while Reels are blocked.

## Following feed only
A fingerprint matches the main-feed request class (by its debug-string shape)
and rewrites the request's `pagination_source` header from the recommended feed
to `following`, so the Home Feed returns only accounts you follow. The header
field is obfuscated, so it is resolved dynamically each build rather than
hardcoded. Gated on the **Following feed only** toggle.

## Clean links

Instagram's server ends every link in a code of the account it is made for (`igsh`, `cnvx`
and the like: a few letters and digits in Base64, which is how it is recognised under a new name).
`LinkFilter.java` takes it out of the answers that hold a link to share, and `CleanLinks.java` out
of what Instagram copies or hands to another app: `AndroidCallsPatch.kt` replaces those calls of
Android's all over Instagram. Only links to Instagram and Threads are touched, and only the parts
known to track. `tests/test_response_filter.py` covers them.

## Deep-link signature bypass
Instagram checks that the running APK is signed by Meta before it follows a deep
link into its own content. A re-signed FrostAgram build fails that check, so
shared links (posts, reels, profiles) silently dropped to the home feed. A patch
adds FrostAgram's own signing key to Instagram's two signing-certificate trust
checks, so it treats the build as genuine and deep links resolve normally. Every
other app keeps Instagram's answer: trusting every key made the Android share
sheet look like a Meta app, which Instagram's "share externally" scope removes
(#182). It matches on a stable
error string rather than obfuscated names, so it needs no per-version
maintenance. Fixes #36 and #106.

## Grayscale
Each window of the app (activities, dialogs, sheets, popups) is drawn into a
hardware layer whose paint holds a zero-saturation colour matrix; new windows are
caught as Android's window manager records them. Instagram's video player normally
renders on a `SurfaceView`, whose pixels never pass through the window, so while
Grayscale is on the player is sent down its own "enforce texture view" path
(`getEnforceTextureView`, an unobfuscated name), which the filter covers. The camera
preview and live video stay on a `SurfaceView` and keep their colours. Measured on a
Pixel over six Reels swipes: frame time p50 5 → 7 ms, p90 10 → 15 ms, janky frames
3.8 % → 4.1 %.

## Force SDR display
Instagram switches its window into HDR mode at runtime (server-gated per
account), which lifts the black floor on HDR OLED panels and leaves the flat dark
UI looking washed out for no benefit. A patch reroutes every window colour-mode
change through an extension helper that pins the window to SDR when the **Force
dark** toggle is on (default), keeping blacks deep; turning it off passes
Instagram's original colour mode through untouched. It hooks the framework
`Window.setColorMode` call, so it too needs no per-version maintenance.

## Suggested accounts in the story tray

Suggested accounts mixed into the story tray are not a separate request: they arrive as
`reel_type: "suggested_user"` entries of the tray response itself. A parse-layer hook drops
them when *Suggestions* is hidden, the same way feed ads are filtered.
`/discover/surface_with_su/` is deliberately left alone: the same response carries a
profile's mutual followers, and the "Mutual" tab of its follower lists never loads once
the suggestions in it are emptied.

## Accounts to follow back

When few chats are listed, Instagram fills the Messages page with people: "Accounts to follow
back" (`people_who_follow_you`), `suggested_accounts_to_follow` and `message_suggestions`. They
come by GraphQL, so there is no path to filter. `InboxSuggestionsPatch.kt` finds the method that
gets them by its two log events, and from it the two that hand the answer to the page. Those take
null for "nobody", which `Block.filterInboxPeople` returns while *Suggestions* is hidden,
except for `pending_follow_requests`: people who asked to follow you.

The notifications page gets its accounts to follow within its own answer, `/news/inbox/`. There
only the fields `aymf` and `text_post_app_aysf` are replaced, with `null`, which its parser reads
as a page without them. Notifications and paging stay as sent. `tests/test_response_filter.py`
covers both.

## Button press

`Press.java` gives a view a `StateListAnimator`, so Android itself starts and ends the movement
with the pressed state, scrolling and long presses included. `ButtonPressPatch.kt` calls it from
`setPressed()` of Instagram's standard button (`IgdsButton`); the bottom bar's icons get it on a
layout pass. Buttons Instagram draws with Compose are not views and keep their own. The frost of a
click is drawn in the window's overlay and takes no part in layout or touches.
`tests/test_messages_page.py` covers the spring.

## Content response paths

These requests remain enabled; their responses are filtered.

| Path / pattern | Purpose | Toggleable |
|----------------|---------|------------|
| `/feed/timeline/` | Home feed posts | Yes |
| `/feed/reels_tray` | Stories tray | Yes |
| `/discover/topical_explore` | Explore tab content | Yes |
| `/news/inbox/` | Accounts to follow on the notifications page (nothing else in it) | Yes |
| `/clips/home/`, `/clips/homecoming`, `/clips/discover`, `/clips/connected/`, `/clips/media_notes/`, `/clips/get_blend_medias/`, `/clips/clips_from_suggested_users/`, `/clips/breaking_creators_clips/` | Reels tab ("For you", "Following", "Friends"), what follows a reel opened elsewhere, Blend reels | Yes |
| `/discover/ayml/`, `/discover/sectioned_ayml/`, `/discover/chaining/`, `/discover/recommended_accounts_for_category/`, `/discover/suggested_businesses/`, `/discover/recs_from_friends_suggestions/`, `/discover/recs_from_friends_user_info/`, `/discover/fetch_suggestion_details/`, `/discover/account_discovery/`, `/discover/reshare_suggestions/`, `/fbsearch/accounts_recs/`, `/friendships/feed_favorites_suggestions/`, `/friendships/share_to_friends_story_suggested_users/`, `/direct_v2/search_friending_suggestions/`, `/business/discovery/suggest_business/` | Suggested-account recommendations (profile "Suggested for you", stories-tray injected accounts, search null-state recs, post-follow chaining, friend/business suggestions) | Yes |
| `/api/v1/ads/` (all `ads/*`, including `async_ads`, the ads injected between Reels and Stories), `/feed/injected_reels_media*` (story ads), `/feed/async_ads_ranking/`, `/feed/shop_everything_feed_of_ads*`, `/feed/user_interests_contextual_feed_of_ads/`, `/discover/chaining_experience_contextual_ads/`, `/discover/chaining_experience_notification_ads/`, `/direct_v2/ads_for_ctd_ads_thread_view/`, `/direct_v2/should_show_ad_responses_tab/`, `/profile_ads/get_profile_ads/`, `/stories/stories_high_intent_discovery_ads/`, `/stories/stories_intent_aware_ads/`, `/commerce/product_collections/ads_collection_page/` | Sponsored ads injected into the feed, stories, profile, DMs, Explore chaining and commerce | Yes |
Note: despite the name, `/feed/reels_tray` is the stories tray endpoint in Instagram internals.

Content selection is restricted to Instagram hosts and uses `String.contains()` on the URI path. Instagram changes URL shapes over time; adjust the rules in `extensions/.../Block.java` if a block stops matching.

## Updates

`UpdateChecker` asks GitHub for the latest release of `Project.REPO` once a day and compares its tag with
`Project.VERSION`. Instagram's own version number stays as it is and plays no part. A new release is shown
once, on a card; after that it is the dot on the settings button and a row in the settings. The release's
APK can only update an app with the package `Project.PACKAGE`: any other build gets a link to the release.

## Launcher icon

`AppIconPatch` gives twelve of Instagram's spare launcher entries (`MainTabActivity.neon` and so on) our icons
and tells `AppIcon` which is which. `AppIcon` switches them when the last screen has stopped. Instagram
switches entries itself, when it starts and after an update, so `AndroidCallsPatch` sends its calls to
`setComponentEnabledSetting` through `AppIcon`, which leaves out those of the launcher.

## Project structure

```
FrostAgram/
├── build.sh                      # Build the bundle and apply it to an APK
├── patches/                      # Patches (Kotlin): where to inject, by fingerprint
│   └── src/main/kotlin/com/frostagram/patches/
│       ├── network/              # Response filtering + feed-item filter + following-feed
│       ├── settings/             # Settings entry points (tab bar) + Back history
│       ├── quoicouview/          # Stories tray as a row of the Direct inbox
│       ├── signature/            # Signing-cert trust bypass (deep links)
│       ├── display/              # Force SDR, grayscale, FrostAgram colours, theme
│       ├── system/               # Notifications and links on their way to Android
│       ├── debug/                # ADB settings bridge (dev only, --debug)
│       └── clone/                # Side-by-side package/label rename
└── extensions/                   # Runtime code (Java), compiled and merged in
    └── .../com/frostagram/extension/
        ├── AppIcon.java          # The launcher icon and the launch screen in the theme's colour
        ├── Block.java            # URI blocking rules + feed-item type filter
        ├── LimitFeed.java        # Following-feed header rewrite
        ├── Config.java           # SharedPreferences toggles + permanent lock
        ├── Settings.java         # Settings: pages, rows, buttons, type
        ├── CellarWall.java       # The front page of the settings: alcoves on shelves
        ├── Lantern.java          # The lantern over it
        ├── CellarSwitch.java     # The switch
        ├── Display.java          # Window colour-mode control (No HDR)
        ├── FrostColors.java      # Colours of story rings, chats and pages from the server
        ├── Illustrations.java    # Instagram's illustrations in the theme's colour
        ├── Tint.java             # The theme's colour, in FrostAgram's pages and in Instagram
        ├── Shade.java            # What a shade of cyan is in another colour
        ├── TintTable.java        # Writes those colours the way Android reads them
        ├── ThemeSettings.java    # The page that picks it
        ├── Tone.java             # The elements that can have a colour of their own
        ├── ToneSettings.java     # The Advanced page, and the one of each element
        ├── Preset.java           # All colours at once, to come back to
        ├── Frost.java            # The frost behind every page
        ├── MessagesPage.java     # Extras of the Messages page (card, note, button)
        ├── InboxTop.java         # The top of Messages: the eye for hidden stories, and its colours
        ├── CellarGlide.java      # Moves the cellar from one place to the next
        ├── QuietFlight.java      # Chats on their way into it and out again
        ├── Jars.java             # Which chat is in which jar
        ├── CellarScene.java      # The cellar in place of quiet chats, painted by CellarArt
        ├── PhoneMotion.java      # How the phone is moved, for Sway: what swings, and Liquid: what is in the jars
        ├── MotionSettings.java   # The page for that
        ├── Cellar.java           # What is in it, and in front of what
        ├── Item.java             # Anything in it: a Sticker or a Thing
        ├── Thing.java            # A jar, bottle or barrel, drawn by Wares
        ├── CellarSettings.java   # The pages that change it, each with a Vault
        ├── LayerSettings.java    # The page with its layers
        ├── StickerBrush.java     # The page that softens a sticker's edge
        ├── Stickers.java         # The pictures in it, with StickerFilter
        ├── StickerPicker.java    # Opens the gallery or the file picker for them
        ├── StickerCrop.java      # The page that crops one
        ├── NotesButton.java      # Notes in a card opened from a button
        ├── QuietChatsButton.java # The list of quiet chats, opened from a button
        ├── FocusTimes.java       # Set hours of focus
        ├── FocusSound.java       # Silent notifications during focus
        ├── CleanLinks.java       # Links without the code of who shared them
        ├── Project.java          # Name, version, repository and credits
        ├── Hiders.java           # Nav-tab / Notes / Instants hiders + landing redirect
        ├── HiddenTabSwipeSkipper.java  # Keeps swipes off hidden tabs' pages
        ├── Quoicouview.java      # Cold Cellar mode: inbox row hooks + story launch
        ├── StoriesTrayRow.java   # The inbox row type that holds the stories tray
        ├── FirstRun.java         # How a new installation is set up
        ├── Tutorial.java         # The pages somebody new sees first
        ├── TutorialStage.java    # The cellar on them
        ├── QuoicouviewIntro.java # One-time card presenting Cold Cellar mode
        ├── DebugBridge.java      # Dev-only ADB bridge over the settings (--debug builds)
        └── UpdateChecker.java    # Newer releases on GitHub: look, tell, install
```

## Design

FrostAgram's own screens are part of one cold cellar, in black with a single accent, cyan
unless another is picked, and everything is drawn in code because the mod has no resources of its own
but its font. The tokens, shapes, type scale, component rules and the
window-inset requirements are written down in [DESIGN.md](DESIGN.md); read it
before changing or adding any UI.

## Debugging

Blocked requests surface as `java.io.IOException: Blocked by FrostAgram` in
logcat:
```bash
adb logcat | grep "Blocked by FrostAgram"
```

## Updating for new Instagram versions

Because patches are fingerprint-based, a new Instagram version usually just
needs a rebuild (`./build.sh <new-instagram.apk>`). If Instagram restructures a
targeted area, only the affected fingerprint needs adjusting.
