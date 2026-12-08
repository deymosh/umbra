# Umbra UX Roadmap

Umbra should read and move like a Twitter-style client: one tap to the main destinations, a
following-first home feed, threads that open where you tapped. This roadmap sequences the UI/UX
work towards that, measured against [Amethyst](https://github.com/vitorpamplona/amethyst) as the
reference Android client. Protocol work is sequenced separately in
[nip-priority-roadmap.md](nip-priority-roadmap.md).

Every item keeps Umbra's constraints: all traffic over Tor, signing only through a NIP-55 signer,
no Google services, and moderation that is the user's own editable state
([AUDIT.md](../AUDIT.md)). Amethyst features that conflict (push services, on-device keys, in-app
wallets, server-side trending) are out of scope.

## Phase 1: feed and thread basics — shipped

- Threads open on the tapped note; any other note in the conversation opens focused.
- Pull to refresh on the home feed, notifications and threads.
- New notes slide in when you rest at the top of the feed; scrolled down, a pill counts them.
- Long notes preview at about one tweet, and an expanded note stays expanded while scrolling.
- Note action chips meet the 40dp touch-target rule.

Not yet: pull to refresh on profiles, whose collapsing header needs its own indicator placement.

## Before Phase 2: structural prerequisites

- **Session-scoped event ingestion — shipped.** Incoming events are verified and stored for the
  whole Nostr session, started and stopped with it, so the feed can leave the screen (a tab, a
  process-death restore, a deep link) without events being lost. The feed only watches the stream
  to clear its loading banner.
- **Navigation by intent — shipped.** Screens navigate through an `AppNavigator` ("open this
  thread", "open settings") instead of holding the navigation controller, so the tab shell only
  changes the navigation layer.

## Phase 2: navigation shell

- **Bottom bar — shipped.** Home, Search, Notifications, Bookmarks (until messages exist) and
  Profile, each a tab with its own back stack. Re-tapping a tab pops to its root, then scrolls it
  to the top; Notifications carries an unread count. Anonymous sessions get Home and Search, the tabs that need no signer.
- **Compose button and shared drawer — shipped.** Compose is a floating button on every tab root.
  People lists, read later, relays, feed filters and settings live in a drawer that opens from any
  tab root (avatar or edge swipe).
- **Search tab — shipped.** People (cached profiles plus a NIP-50 kind-0 search), Notes (cached
  notes plus NIP-50 note search) and Hashtags (the query, followed hashtags, tags on matching
  notes). Pasted npub/nprofile/note/nevent identifiers open directly. Recent searches stay on the
  device, encrypted, and are wiped on logout. Relay searches run only while the tab is on screen;
  re-tapping the tab scrolls to the top and focuses the field. The home feed's inline search is
  gone. Left out: NIP-05 lookup (`name@domain` resolved over Tor) as a direct target.
- **Notifications tab — shipped.** The tab's badge counts the rows that changed since the user
  last looked (a grouped row counts once, "99+" past 99). Chips narrow the list to Mentions
  (replies and mentions), Zaps or Reactions. Rows stay highlighted for the rest of a visit until
  "Mark all read" clears them; viewing the tab is what moves the read watermark.

## Phase 3: feeds

- **Following filter and feed switcher — shipped.** Following (follows plus followed hashtags) is
  seeded beside Global as an ordinary, editable and deletable feed filter, active for signed-in
  sessions. Home's title opens a switcher listing saved filters, follow sets and followed hashtags;
  picking a filter makes it the only active one, picking a set or hashtag keeps the active filters'
  hiding rules and changes only whose notes fill the feed. The choice survives restarts (encrypted,
  wiped on logout). Existing installs get Following once, switched off, through a seeded-defaults
  version, so deleting it sticks without a database migration.
- **Notes and Conversations tabs — shipped.** Tabs under Home's title split the selected feed into
  Notes (posts and reposts) and Conversations (replies with a "Replying to" line naming the
  replied-to author, taken from the parent's author hint or a lone `p` tag when the parent isn't
  loaded). The tab is a parameter of the one feed query, applied before its limit, and both tabs
  read the feed's existing relay REQ (replies written by the feed's authors, not replies to them
  from anyone). The choice survives navigation and process death but not a cold launch. A feed
  whose first day is empty now pages back in doubling windows, up to about two years.
- **Hashtag page fix — shipped.** A visit to #tag shows its notes even when the home feed excludes
  that tag: the ingest gate lifts, for notes an open hashtag page's REQ asked for, only the
  exclusions matching the visited tag (prefix matches included), and the page re-applies every
  other exclusion and mute at render time. While the feed hides NSFW, `#nsfw` notes on the page
  sit behind the content-warning reveal card instead of being dropped. The page's menu mutes or
  unmutes the tag (NIP-51 mute list), with a "You muted #tag" state. A Followed hashtags screen in
  the drawer lists the interests list (kind 10015) with Unfollow and an add field. The page pages
  back in contiguous doubling windows (90, 180, 360 days) from its oldest note.
- **Relay feeds and favourite relays — shipped.** Relay details opens a relay page: one relay's
  top-level notes over a channel pinned to that relay (its history pages included), read back from
  the cache by delivering relay. A relay outside the connected set is dialed over Tor for the
  page only, carries no other channel and no publishes, never joins the relay list, and closes when
  the page goes; the header says so. Mutes and every feed exclusion, NSFW hiding included, still
  apply (no ingest bypass, unlike a hashtag page). Known gaps: the user's own notes don't show
  (own events skip the in-memory cache that records delivering relays).
  Paging back runs in contiguous doubling windows from one day (about four months in seven pages).
  A star on the page and on Relay details edits the NIP-51 favourite relays list (kind 10012,
  public `relay` tags); Home's switcher lists the favourites as shortcuts that open their pages
  rather than replacing Home's feed.
- **Blocked relays — shipped.** A block action on the relay page's top bar and a Blocking group on
  Relay details edit the NIP-51 blocked relays list (kind 10006); blocking asks first, unblocking
  doesn't. New blocks are private (NIP-44 to self); public and private entries from other clients
  are honored. A blocked relay is never contacted on any path (relay list, relay page, hints,
  outbox routing, others' relay lists, NIP-11/NIP-86, relay-hosted images). One of the user's own
  relays stays in their list marked "Blocked"; the block wins. The page shows a blocked state with
  Unblock instead of loading. Known gap: on a fresh login, private entries apply only after the
  signer decrypts them once (later launches use the encrypted on-device copy).
- **Relay list redesign — shipped.** Each own list (Outbox, Inbox, DM, Search, Index and a new
  Private section for NIP-37 kind 10013) has an "Add relay" chip opening an inline URL field; the
  add/edit dialog is gone, and Relay details has a "Your lists" group with a switch per list. An
  edit is stored on the relay's row as pending (persisted, so it survives restarts), applies to
  Umbra's traffic at once, and shows as "Added" or "Removed" (with Undo) until published; a
  floating "N changes · Discard · Publish" bar signs one event per touched list. A list arriving
  from another client becomes the published state, with pending edits kept on top. Own relays
  have no on/off switch and are never auto-disabled; discovered relays keep both. Private relays
  are dialed for drafts only (see Drafts in Phase 5).

## Phase 4: interactions and moderation

- ✅ A complete note menu, opened from ⋯ or by long-pressing the note (links, media and buttons
  inside it keep their own gestures): follow/unfollow the author, copy link, note id and the
  author's npub, mute the author, mute the thread (the thread root's id as an `e` tag on the NIP-51
  mute list) and report. A profile menu with share, mute/unmute, report and block. Reports
  (NIP-56) offer all seven types plus an optional reason and go to the reporter's own write relays
  only. Block is the mute list's `p` tag plus an unfollow, after a confirm saying Nostr can't stop
  the person from reading public notes; the header's mute button moved into this menu.
- ✅ Who reacted, reposted or zapped: a note's reaction, repost or zap count is its own tap
  target, opening one sheet with Reactions (each person's emoji), Reposts and Zaps tabs. While
  the sheet is open it keeps its own REQ for every reaction, repost and receipt on the note, so
  the lists aren't limited to what the feed fetched; muted people are left out. Zaps show the
  payer, amount and comment when the receipt is signed by the recipient's wallet key; any other
  receipt is listed set back as "Unverified", without an amount. One tap on Like sends "+" and
  long-press opens the emoji picker. The zap sheet's preset amounts are editable in Settings and
  zap on tap. Like, repost and zap chips fill from the user's own stored events and counted
  receipts, so they stay filled across sessions.
- ✅ Profile: a Followers tab (kind-3 `#p` lookups, one page of 100 when the tab first opens and
  more as it scrolls, each REQ closed on EOSE, muted people left out; the count stays NIP-45), the
  newest three NIP-51 pins on top of every profile's Notes tab under a "Pinned" line (the own-only
  Pinned tab is gone), and a Media grid replacing Pictures: NIP-68 pictures, NIP-71 videos and
  notes linking an image or video, three to a row, content warnings veiled. NIP-71 posts got a
  video body so a grid cell opens to something playable.
- ✅ Sensitive content veiled on every surface: one rule (`sensitiveContentWarning`) gives the
  reveal card to a note with a NIP-36 warning, and to an `#nsfw` note while the Home filter's Hide
  NSFW is on, wherever it renders (hashtag and relay pages, search, threads, profiles, quotes, the
  Media grid, the composer's reply preview), the user's own notes included. Notifications show the warning in place of the text.

## Phase 5: larger features

- Direct messages (NIP-17 only) with a Messages tab.
- Several signer accounts with an account switcher.
- Share-to-Umbra and web note links opening in the app; polls (NIP-88); hashtag autocomplete.
- ✅ Drafts (NIP-37): any number per account in the encrypted database; every compose is its own
  draft and Reply resumes the note's unfinished reply. The composer's Drafts button opens a sheet
  to switch, start new or delete; the drawer has a Drafts screen. Drafts sync as kind-31234 wraps
  encrypted to self, on the private relays only (dialed for drafts alone), when the composer is
  left and only through the signer's silent path; "Sync now" may ask. A conflict between devices
  keeps both texts. With no private relay, drafts stay on the device and the screen says so.
  Known gap: attachment metadata (alt text, dimensions) isn't kept in a draft, only the URL.

## Network transport

Not UX phases, but they change what the user sets up before the first note loads. Neither may add
a plaintext path: if the chosen anonymity network is down, Umbra stays offline.

- ✅ **Built-in Tor, Orbot as an option.** Guardian Project's tor-android (C Tor, BSD,
  reproducible, no Google services) runs in Umbra's process and is the default; Settings → Tor
  and the Tor screen switch to Orbot. The Tor screen shows bootstrap progress; a built-in Tor that
  makes no progress for a minute offers Retry or Orbot. Chosen over kmp-tor (older Tor, legacy
  native packaging) and Arti (no production Android build; Amethyst builds its own). One universal
  APK.
- ✅ **Bridges for the built-in client.** IPtProxy (Lyrebird + Snowflake, as in Orbot) runs the
  pluggable transports: Snowflake, Tor's built-in obfs4 and meek bridges, or pasted obfs4 /
  WebTunnel / Snowflake / meek lines. The Tor settings screen (reachable from the Tor gate) also
  carries country rules (avoid, exit, strict), ports 80/443 only, IPv6, reduced padding and
  per-server circuit isolation, plus a live circuit view and New identity. Releases add per-ABI
  APKs next to the universal one. Not done: requesting bridges in-app (Moat), which would contact
  the Tor Project outside Tor.
- **I2P relays.** I2P is a separate anonymity network with its own hidden services (`.i2p`
  addresses). Clearnet relays reached through I2P depend on a few volunteer outproxies, so the
  realistic first step is reaching relays hosted *on* I2P through a local I2P router's proxy (for
  example the i2pd app), while every other relay stays on Tor. The relay list would mark `.i2p`
  relays, and those would stay disconnected when no I2P router is running.
