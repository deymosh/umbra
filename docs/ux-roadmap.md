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

- A persistent bottom bar on every main screen: Home, Search, Notifications, Messages (Bookmarks
  until messages exist), Profile. Re-tapping a tab scrolls to the top; each tab keeps its own back
  stack; Notifications carries an unread count.
- Compose as its own floating button. Relays, feed filters and settings move into a drawer that is
  reachable from every main screen.
- A search screen (people, notes, hashtags, recent searches) on every main screen's top bar.

## Phase 3: feeds

- A follows-only Home filter seeded by default, as a normal, editable and deletable feed filter.
- A feed-source switcher on Home: Following, Global, follow sets, hashtags.
- Notes and Conversations (replies) tabs on Home.
- Hashtag pages show notes for that tag even when the home feed excludes it; `#nsfw` becomes a
  tap-to-reveal card under the same user setting instead of being dropped.
- Relay feeds (browse one relay's notes) and favourite relays as feed sources.

## Phase 4: interactions and moderation

- A complete note menu: report (NIP-56), follow/unfollow, copy link, copy npub, mute thread,
  long-press. A profile menu with share, report and block.
- Who reacted, reposted or zapped, from the counts. One-tap like and zap with presets.
- Profile: followers list, pinned notes at the top for every user, a media grid.

## Phase 5: larger features

- Direct messages (NIP-17 only) with a Messages tab.
- Several signer accounts with an account switcher.
- Share-to-Umbra and web note links opening in the app; polls (NIP-88); hashtag autocomplete;
  multiple drafts.
