# Changelog

All notable changes to Umbra are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.3.1] - 2026-12-09

Upgrading from 0.3.0: install over it, no uninstall needed.

### Security

- An event whose id and signature Umbra had already verified is no longer accepted again without checking its id: a relay could otherwise replay a known id and signature over other content or another author

### Fixed

- Switching from the built-in Tor to Orbot could close the app. A Tor client that fails to stop or start now shows as not connected instead, the other client still starts, and starting or retrying Tor no longer waits on the main thread
- Following now includes your own notes, and switching between Following and Global applies at once: the feed and its relay request no longer briefly run the new feed with the previous feed's people, and a relay reconnect no longer narrows Following back to only you
- Notes and conversations load faster: the signed-in account is no longer decrypted from the Android Keystore for every incoming event, the first relay connection no longer waits three extra seconds, and a newly opened thread, profile or page asks relays at once instead of after a pause
- Profiles scroll as one page: the notes move with the header as it collapses, and the tabs stay visible under the top bar instead of sliding beneath it
- Manage relay shows "Only this relay's admins can manage it" again for non-admins instead of loading forever, offers Try again when the relay can't be reached, and is no longer offered to sessions that can't sign
- Composer: a second tap on Upload no longer uploads the file twice, a cancelled upload no longer lands in the note, an unreadable picked file is skipped instead of closing the app, and a note the signer didn't sign says so
- Edit profile: an unreadable picture or banner shows an error instead of closing the app, and leaving mid-way no longer locks the pickers
- Search opens a pasted `naddr` (it did nothing)
- A hashtag page shows "No notes" only after relays answered, not while they are still being asked
- An empty Home feed can be pulled to refresh
- The feed filter editor keeps what you typed across a rotation
- Signing out and back in no longer asks the signer to decrypt your private relay lists twice
- Two quick follow or mute taps can no longer drop one of them
- Relay list sync (NIP-77) no longer loses a relay's reply that arrives between two rounds

## [0.3.0] - 2026-12-09

Upgrading from 0.2.0: install over it, no uninstall needed. Releases now come as one APK per CPU type plus a larger universal one; `umbra-v0.3.0-arm64-v8a.apk` fits nearly every current phone.

### Security

- Logout and panic wipe now leave nothing on the device that says anything about you, as if Umbra had just been installed. They also clear appearance, developer and sync settings, the chosen signer app, network usage counters, Tor's settings (bridges, country rules) together with the torrc, Tor's state (the guards and bridges it used) and the pluggable transports' state, the image and video caches with the video index (whose keys are the videos' URLs), temporary copies of shared images and of uploads being stripped of metadata, outgoing events still being sent, what this session looked up on which relay, and the clipboard. Deleted database rows are overwritten instead of left in free pages, and the database file is compacted after a wipe
- The keyboard is asked not to learn from anything typed in Umbra (composer, search, alt text, report details, bridge lines and every other text field)
- The recent-apps card no longer keeps a screenshot of Umbra on Android 13 and later

### Added

- Built-in Tor: Umbra now runs its own Tor client (Guardian Project's tor-android, the engine inside Orbot) and uses it by default, so a fresh install needs no second app. The Tor screen shows the bootstrap percentage on the eclipse as it connects. Orbot stays available: Settings → Tor switches between the two, and the Tor screen offers the other one when the chosen client can't connect. There is still no fallback outside Tor, and Umbra never switches clients on its own
- Settings → Tor, an install-wide choice
- Bridges for the built-in Tor, for networks that block Tor: Snowflake, Tor's built-in obfs4 and meek bridges, or your own obfs4, WebTunnel, Snowflake or meek lines (from bridges.torproject.org). The Tor screen offers "Use a bridge" when Tor makes no progress, and a link to the bridge settings while it connects, so they're reachable before sign-in. Bridges are never turned on or swapped on their own
- Tor settings for the built-in client: avoid relays in chosen countries, pick exit countries (optionally strict), only connect on ports 80 and 443, use IPv6, less cover traffic, and a separate circuit per server. Changes collect until you apply them, which restarts Tor once
- Circuits: every circuit the built-in Tor has open, hop by hop — guard or bridge, middle and exit, with each relay's nickname, country, address, fingerprint, flags and bandwidth, and the servers each circuit is carrying. "New identity" builds fresh circuits and moves open connections onto them. The Tor screen also shows the Tor version and traffic in and out

### Changed

- The APK carries Tor and the pluggable transports for arm64, armv7 and x86_64, plus Tor's GeoIP databases (for hop countries and country rules), with native libraries compressed. Releases now ship a universal APK (about 50 MB) and one per CPU type (about 23 MB; arm64-v8a fits nearly every current phone)

## [0.2.0] - 2026-12-08

Upgrading from 0.1.0: the encrypted database's layout changed without a migration, so uninstall 0.1.0 and install 0.2.0 fresh (your profile, lists and relay lists come back from your relays when you sign in again; on-device data such as read-later items does not).

### Added

- Redesigned UI across every screen, sheet and dialog, with Roborazzi snapshot coverage checked in CI
- NIP-22 comments: kind-1111 rendered in feeds and threads, and composed when replying to anything that isn't a kind-1 note
- NIP-57 zaps (Amber-signed zap requests, LNURL-pay over Tor, payment in the user's own wallet) and NIP-A3 payment targets offered in the zap sheet
- Notifications screen (replies, mentions, reactions, reposts, zaps grouped per note) with an unread marker
- NIP-68 picture posts in the feed and a Pictures tab on profiles
- NIP-51 bookmarks screen and bookmark action; own pin and bookmark lists fetched at login
- Hashtag feeds, a private on-device read-later queue, and composer drafts
- Per-relay network usage screen, and per-relay "stored for you" counts (NIP-45) on Relay details
- Tracking parameters stripped from opened links; optional panic wipe
- NIP-30 custom emoji in the composer: your kind-10030 list and referenced 30030 sets are suggested while typing `:`, and used emoji are tagged on publish
- Pull to refresh on the home feed, notifications and threads: each connected relay is asked again only for what it hasn't sent yet
- A bottom bar with Home, Notifications, Bookmarks and Profile tabs: each tab keeps its own back stack, re-tapping a tab returns to its root and then scrolls it to the top, and Notifications carries an unread count (rows changed since you last looked, capped at 99+)
- A Search tab between Home and Notifications, also available in read-only sessions: People (cached profiles plus a NIP-50 kind-0 search), Notes (cached notes plus NIP-50 note search, with your mute list applied) and Hashtags (the query, your followed hashtags, tags on matching notes). A pasted npub, nprofile, note or nevent opens directly. Recent searches are kept on-device, encrypted, removable one by one or all at once, and wiped on logout. Relay searches run only while the tab is on screen
- A feed switcher in Home's top bar: your saved filters (Following and Global to start), your follow sets and the hashtags you follow. Your feed filters' hiding rules (mutes, NSFW, excluded tags) apply to every choice, and the choice is remembered across launches, encrypted, until logout
- A Following filter (the people you follow plus posts carrying a hashtag you follow) is seeded next to Global and starts active for signed-in sessions; read-only sessions start on Global. Installs that already have filters get it once, switched off, and a deleted Following never comes back
- Notes and Conversations tabs on Home, for whichever feed is selected: Notes shows posts and reposts, Conversations shows replies, each with a "Replying to" line naming the author it answers. Both read the feed's existing relay subscription. Each tab keeps its scroll position; the app opens on Notes
- A hashtag page's menu mutes or unmutes the tag on your NIP-51 mute list; a muted tag's page says so and offers Unmute
- A Followed hashtags screen in the drawer: the tags your Following feed reads, each opening its page, with Unfollow and a field to follow a new one
- Relay pages: "Browse this relay" on Relay details opens that relay's latest notes, read from that relay only, paging back as you scroll. A relay you aren't connected to is opened over Tor just for the page, read-only (nothing is published there and no other request goes to it), says so in the page header, and is closed when you leave. Your mutes and feed filters, NSFW hiding included, still apply
- Favorite relays (NIP-51 kind 10012): star a relay on its page or on Relay details, and Home's feed switcher lists your favorites, each opening its relay page. Stars publish your favorites list as public `relay` tags, keeping anything other clients added to it
- A complete note menu, also opened by long-pressing a note: follow or unfollow the author, copy the note's link or the author's npub, mute the thread (its root goes on your NIP-51 mute list as an `e` tag, removable from the mute list like any mute), and report the note
- NIP-56 reports for notes and profiles: pick one of the seven report types (impersonation only for profiles) and optionally say why. Reports are public and signed with your key, and go to your own write relays only, never to the reported person's inbox
- A profile menu (⋯ in the profile's top bar): share the profile's link, mute or unmute, report, and block. Block asks first, then mutes the person and unfollows them; it says plainly that Nostr can't stop them from reading your public notes
- Who reacted, reposted or zapped: tap a note's reaction, repost or zap count to open a sheet with Reactions (each person's emoji), Reposts and Zaps tabs. The sheet asks your relays for every reaction, repost and zap receipt on that note while it is open, and leaves out people you muted. Zaps show the payer, amount and comment when the receipt is signed by the recipient's wallet; other receipts are listed as unverified, without an amount
- Zap amounts in Settings: up to six quick-pick amounts for the zap sheet, kept on-device, encrypted. Tapping one in the zap sheet zaps it right away
- A Followers tab on profiles: the people whose current follow list (NIP-02 kind 3) includes the profile, newest list first, people you muted left out. The relays are asked only when the tab is first opened, one page of 100 at a time as you scroll, and each page's request is closed as soon as the relays answer. Tapping the followers count opens the tab
- Pinned notes on every profile: the newest three of the profile's NIP-51 pins (kind 10001) open the Notes tab under a "Pinned" line, fetched with the profile and looked up by id when they aren't cached yet
- NIP-71 video posts (kinds 21 and 22) open with their title and a playable video when reached from a profile's Media grid or a link
- Blocked relays (NIP-51 kind 10006): Umbra never contacts a relay you blocked, whether it comes from your own relay lists, a relay page, a link's relay hint, outbox routing or someone else's relay list. No socket is opened, no info document or management request is sent, and its icon and banner aren't loaded. Block a relay from its page (top-bar action) or from Relay details, and unblock it there; blocking asks first and closes any open connection at once. New blocks go into the list's encrypted private part, so only you can read them; public and private blocks made in other clients are honored too. Your block list is kept on-device, encrypted, so it holds from the first connection after a restart. A blocked relay that's also one of your own stays in your relay list, marked "Blocked"
- Private relays (NIP-37 kind 10013): a Private section in the relay list for the relays that keep your drafts. The list is published NIP-44 encrypted to yourself and read back from your other clients
- Drafts (NIP-37): any number of drafts per account, kept on-device, encrypted. Every note you start is its own draft, saved as you type; Reply on a note resumes your unfinished reply to it, and posting removes the draft. The composer's Drafts button lists your other drafts to switch to, start a new one or delete one, and a Drafts screen in the drawer lists them all. With private relays set, drafts sync across your devices as kind-31234 events NIP-44 encrypted to yourself, sent to your private relays only and to no other relay: Umbra connects to those relays just for this, syncs when you leave the composer, and only when your signer approves without asking. "Sync now" on the Drafts screen asks the signer for anything left. When two devices change the same draft, both versions are kept. Without private relays, drafts stay on this device and the Drafts screen says so

### Changed

- The relay list is edited in place: each list (Outbox, Inbox, DM, Search, Index, Private) has its own "Add relay" field, the add/edit dialog is gone, and Relay details has a "Your lists" group with a switch per list. Edits apply in Umbra at once and are kept until you publish them: a bar shows "N changes" with Discard and Publish, a relay you add is marked "Added", and a relay you take off stays visible as "Removed" with Undo until the list is published. Unpublished edits survive leaving the screen and restarts, and an updated list arriving from another client keeps them on top
- Only discovered relays have an on/off switch and are switched off after failing to connect too often; your own relays keep retrying until you remove them
- One tap on Like now sends a like (❤); long-press it for the emoji picker
- A profile's Pictures tab is now a Media grid: picture posts (NIP-68), video posts (NIP-71) and notes linking an image or video, three to a row, newest first; videos carry a play badge, multi-image posts a gallery badge, and posts with a content warning stay veiled. Tapping a cell opens the post
- Your own profile no longer has a Pinned tab: your newest pins open the Notes tab instead, as on everyone else's profile
- Like, repost and zap chips stay filled across sessions: they read your own stored reactions and reposts, and zap receipts for zaps you sent
- The profile header's mute button moved into the profile menu

- The note menu no longer offers to mute yourself on your own notes

- NIP-45 COUNT is only asked of relays that advertise it, and multi-relay answers are merged by maximum, never summed
- Threads subscribe to their own replies, comments, reactions, reposts and zaps, and count from those events rather than relay COUNT
- NIP-92 `imeta` now also detects extensionless image/video URLs
- Threads open scrolled to the note you tapped, and tapping another note in a thread opens it focused
- New notes slide in when you're resting at the top of the feed instead of waiting behind a "new notes" pill
- Long notes preview at about one tweet (five lines, ~280 characters) before "Show more", and stay expanded while you scroll
- Note action buttons are 40dp tall, meeting the design system's touch-target size
- Screens navigate through one app navigator rather than each building routes
- Compose is a floating button on every tab root, replacing the feed's floating action pill; Relays, Feed filters, Settings, People lists and Read later live in a drawer that opens from any tab root (avatar or edge swipe)
- Notifications: the replies-and-mentions chip is now Mentions, and a "Mark all read" action clears the rows highlighted as new
- Notifications are marked seen only while the Notifications tab is on screen, and each visit highlights what arrived since the last one
- Search moved from the home feed's top bar into the Search tab
- Home's top bar shows the feed's name instead of the umbra wordmark; the optional panic wipe is now a long-press on that name
- The seeded unscoped filter is called Global (it was Default)
- While NSFW is hidden, `#nsfw` notes that reach any screen (hashtag and relay pages, search, threads, profiles, the Media grid, quoted notes, the composer's reply preview, your own notes too) show behind a tap-to-reveal card instead of in full, following the Home filter's Hide NSFW switch
- Notifications no longer print a sensitive note's text (a NIP-36 content warning, or `#nsfw` while NSFW is hidden): the row shows the warning, and opening it shows the note behind its reveal card
- A hashtag page that finds nothing older pages back in contiguous 90-, 180- and 360-day windows instead of re-searching overlapping ones

### Fixed

- Logout and panic wipe remove everything an account left on the device: read-later items, cached NIP-05 checks, every account's sync watermarks and picked reaction emoji are now wiped too (drafts and local emoji packs live in the wiped database). The wipe can no longer be cut short by leaving the screen. Display and developer settings and the chosen signer app are kept, and the wipe message says so
- A reply can't be posted before the note it answers has loaded; it used to go out as a top-level note
- Your DM, search or index relay list arriving from a relay no longer takes those relays off your Outbox and Inbox lists
- A relay's info document (NIP-11) arriving while you edit that relay no longer undoes the edit
- A flaky relay AUTH unit test now runs its signed-event publish on the test scheduler instead of racing it
- Incoming events are verified and stored for the whole session, whichever screen is open: after a process-death restore or a deep link that never showed the home feed, they were dropped
- Editing a follow, mute, pin or bookmark list no longer drops other clients' entries (private mutes, word/hashtag mutes, petnames)
- Kotlin compiler warnings are now errors, and the existing warnings were fixed
- Switching to another kind of feed (another filter's scope, a follow set, a hashtag) asks relays for its recent notes again, instead of only for what's newer than the previous feed had reached
- A follow-set feed no longer also asks relays for your followed hashtags, which only the Following feed shows
- Replies no longer take up room in Home's notes window before being hidden, so a reply-heavy follow list fills the feed with more posts
- A feed with nothing in its first day (a quiet hashtag or follow set, an empty Conversations tab) looks further back instead of staying empty, and says so when two years turn up nothing
- "Replying to" names the replied-to author even when the parent note isn't loaded, instead of showing part of an event id
- Opening a hashtag that your feed filters exclude (or that an exclusion matches by prefix, like "bit" for #bitcoin) shows its notes instead of an empty page; your mutes and other exclusions still apply there
- A muted thread also hides NIP-22 comments under it, and no longer hides notes that only quote it
- Other users' picture posts (NIP-68) show on Home's Notes tab: two checks that only accepted kind-1 notes dropped them on arrival and again before display

## [0.1.0] - 2026-09-05

### Added

- Feed display with chronological notes
- Profile view with recent notes and metadata
- Relay browser and configuration
- NIP-05 verification with badge display
- Anonymous (read-only) mode without Amber
- Amber signer integration for event publishing
- Thread view and reply composer
- NIP-17 DM relay list support (backend/data model only — messaging UI and NIP-44 encryption pipeline still planned)
- Hashtag and mention rendering
- Image and video preview in feed
- Full-text search with NIP-50 relay support
- Relay metadata caching (NIP-11)
- Dark theme (light theme future work)
- Mute list management UI (NIP-51 kind 10000) — mute/unmute from profile, dedicated "Mutes" tab with review/undo
- Profile editing UI (name, about, website, NIP-05, LUD-16) with Amber-signed kind 0 publish
- Profile picture upload via Blossom (BUD-01/02/03/04/06/11/12 — full client protocol support), with EXIF/metadata stripped before upload, uploading to the user's own kind:10063 server list (default: nostr.download), and a Settings > Media screen to manage that list
- BUD-03 client-retrieval fallback: a broken inline note image is retried against the author's own Blossom servers, then the app default, before giving up
- Composer media attachments: attach images/GIFs from the gallery (multi-select, up to 4) or insert a GIF directly from the soft keyboard (e.g. Gboard); a shared upload-configuration dialog (server picker, alt text, NIP-36 "mark as sensitive" toggle) now appears before every Blossom upload in the app, not just the composer
- Blurhash generation for uploaded images (`BlurHash.encode`, ported from Amethyst's real encoder) — attached alongside dimensions and alt text as outgoing NIP-92 `imeta` tags
- Follower count on profile (NIP-45 COUNT, best-effort across relays that support it)

### Changed

- Improved NIP-05 verification to auto-trigger on profile access
- Optimized event verification with BIP-340 Schnorr
- Enhanced logging scrubber to redact sensitive fields
- Improved Room query performance with proper indexing
- Non-owned events (everyone except the signed-in user) are no longer persisted to a local
  database at all — they live in a larger, smarter in-memory cache and are re-fetched from
  relays as needed, matching how other Nostr clients (e.g. Amethyst) handle this; only the
  signed-in user's own events continue to persist to the encrypted archive
- Removed the second, unencrypted local database — cached profiles, relay list, and feed filter
  settings now live only in the encrypted database alongside the user's own events, so nothing
  local is stored unencrypted on disk
- Default Blossom media server changed from blossom.primal.net to nostr.download; a user with
  their own kind:10063 server list configured now uploads there instead, regardless of default

### Fixed

- NIP-05 badge now appears in feed view (previously only in profile)
- Note content now strips leading/trailing whitespace
- Fixed relay reconnection logic for transient failures
- Corrected Room JOIN queries to include profile verification state
- Deletion requests (NIP-09, kind 5) from other users are now actually requested from relays —
  previously the feed/profile subscriptions never asked relays for kind 5 at all, so a deleted
  post could keep reappearing until the in-memory cache happened to be rebuilt
- A relay requiring NIP-42 AUTH now has its subscriptions replayed after a successful login,
  instead of silently ending up with zero live subscriptions on that relay
- Opening a note (via a link, mention, or notification) that had scrolled out of the recent feed
  cache no longer shows "Note not found" — it now falls back to a one-shot relay lookup
- Scrolling back through feed/thread history no longer risks evicting the very content you just
  scrolled to — the in-memory cache now evicts by recency of access, not insertion order
- Looking up a single cited/quoted event by relay hint no longer waits behind an unrelated burst
  of events from other relays — event verification and caching now run with bounded concurrency
  instead of one at a time on a single coroutine, so a hint relay's response is no longer
  head-of-line-blocked by whatever else happened to be streaming in at the same time
- Exceptions in publish, login/logout, cache-cleanup, and relay-transport code that were
  previously discarded silently, or logged without the underlying exception, now surface at
  error level with the exception attached and its content scrubbed, instead of vanishing without
  a trace
- Closed a set of concurrency and race-condition bugs across relay configuration, session
  management, and event ingestion, where unsynchronized shared state let a relay-role toggle,
  connection retry, or scheduled background job silently overwrite or duplicate another one's
  effect — the affected state now updates through atomic references and per-resource locks
  instead of unguarded read-modify-write sequences
- Fixed several state-correctness gaps: a deletion request for another author's cached
  addressable content (e.g. a long-form post or list) now actually removes it instead of leaving
  a retracted item visible; optimistic mute, pin, and delete actions in the UI now either reflect
  what was actually saved or are rolled back on failure, instead of silently disagreeing with
  what was actually published; and a background write that fails after signing now surfaces to
  the user instead of being discarded
- Retroactively added regression test coverage for a number of the relay-handling,
  event-caching, and session-cleanup fixes above that had previously shipped without a dedicated
  test of their own

### Security

- All network traffic enforced through TOR proxy
- Private keys never stored on device (Amber-only signing)
- Logging scrubber prevents accidental data leaks
- BIP-340 event signature verification before caching
- Relay subscription IDs are now random and content-free — they previously embedded Umbra's
  internal purpose taxonomy (e.g. `outbox-notes-a1b2c3`, or literally the search query typed
  into note search), which handed every relay a readable label for what a given subscription
  was for

## Roadmap

Forward-looking roadmap items live in [docs/nip-priority-roadmap.md](docs/nip-priority-roadmap.md) — this
file is a historical record of what shipped, not a second roadmap.

---

## Security notes

For information about security updates and vulnerability reporting, see [SECURITY.md](SECURITY.md).

All security-critical changes are documented and tested. See [AUDIT.md](AUDIT.md) for architecture guarantees.
