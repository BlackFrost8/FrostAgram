# Privacy

FrostAgram is designed to remove distracting and intrusive parts of Instagram.

## Data collection

FrostAgram itself does not collect analytics, credentials, personal data, or usage data.

## Credentials

FrostAgram does not collect, store, proxy, or transmit Instagram usernames, passwords, or session tokens.

Authentication is handled by Instagram inside the app.

## Network behavior

Content requests (feed, discovery, Reels, stories) keep Instagram's native
transport. The content switches filter successful delivery responses locally, after
reception, so blocked lists do not reach the interface. HTTP errors and security
notices retain Instagram's handling.

**Telemetry is blocked by default.** With *Block telemetry* on (Settings → Privacy),
the requests that upload Instagram's usage analytics are cancelled before they leave
the phone: client event batches (`/pigeon_nest`, `/logging_client_events`), the
experiment-exposure log, activity-feed impression logs and Meta's ad-measurement
pixel in the in-app browser. Sign-in, two-factor, integrity and security checks,
configuration, uploads and messages are never cancelled. Read receipts, the typing
indicator and story views are separate ghost-mode options (Settings → Privacy, all
off by default): when on, Instagram's "mark thread seen" mutation is not queued, the
composer no longer reports typing, and the request that reports watched stories is
cancelled on the phone. The switch can be turned
off at any time, including under the permanent lock, which restores Instagram's own
telemetry.

**Quiet chats** are decided on the phone. The names and account ids of the people you make
quiet are kept in the app's own preferences and are never sent anywhere; the other chats
offered on that page are held in memory only. The list behind the quiet chats button loads
profile pictures from Instagram's own image servers, as the inbox does. With *Hide DM read receipts* on, the ids of the
last 500 chats you opened, and how far you read them, are kept there too.

**The day card** on the Messages page counts how long the app was on screen. Only a number of
milliseconds for each of the last seven days is kept, on the phone.

**Removed stories.** For a few people whose stories were watched, their account id and a time are
kept on the phone for two days, so that they do not come back without a new story.

Hidden content still consumes API data; CDN assets for removed media are not fetched
just to simulate viewing them. No synthetic views or interactions are generated. In
Cold Cellar mode the story tray is refreshed while Messages is on screen, at most every
two minutes, in place of the refresh Instagram's feed would do. The optional Following-only feed still changes the pagination header
when the feed is visible.

FrostAgram's own code does not collect these data or route requests through a proxy.
See the README for the selected paths and filtering behavior. This behavior does not
guarantee that Instagram will accept a modified client or prevent account
restrictions.

## Third parties

FrostAgram is not affiliated with Instagram, Meta, Facebook, or any third party.

## Links you share

Instagram ends every link it hands out in a code that belongs to your account, which tells it who
sent the link to whom. With *Clean links* on (Settings → Privacy, on by default) that code is taken
out on the phone, before the link is copied or given to another app.

## Focus

The hours you set are kept in the app's own preferences. Notifications during focus are only made
silent; what is in them is neither read nor kept.

## Updates

This version has no update check, so FrostAgram connects to nothing but Instagram.

## Recommendation

Build FrostAgram yourself from source: that is the only way to know what is in it.
