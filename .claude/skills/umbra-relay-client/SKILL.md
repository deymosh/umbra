---
name: umbra-relay-client
description: Wiring a relay subscription (SubscriptionType, NostrChannels, subscribeChannel) or UmbraNostrClient reconnect logic.
---

# Relay subscriptions in Umbra

There's no compose-scoped subscription-manager layer between a ViewModel and the relay client — a new screen that needs events it doesn't already have calls `eventRepository.subscribeChannel(channelId, filters)` directly, typically from `init {}`, the same way `FeedViewModel`, `ThreadViewModel`, and `NostrSessionManager` already do. Don't build a `Subscribable`/`ComposeSubscriptionManager`-style indirection layer to match another client's abstraction — there isn't enough repetition yet (three call sites, all straightforward) to justify one.

## Channel ids: `NostrChannels`

`domain/model/NostrChannels.kt` — a plain `object` of `const val` channel-id strings (`OUTBOX_NOTES`, `FEED_NOTES`, etc.) plus prefix-builder functions for per-pubkey channels: `profileBackfillNotes(pubkey)`, `profileBackfillMetadata(pubkey)`, `profileFollowsMeta(pubkey)`, `referencedAuthorHydrationBatch(batchSuffix)`. A new subscription almost always means adding one `const val` (or reusing a prefix-builder) here, not inventing an ad-hoc string at the call site.

## Subscription semantics: `SubscriptionType`

`domain/relay/SubscriptionType.kt` — an enum resolved from a channel id via `fromChannelId(channelId)`, each variant carrying `(icon, family: SubscriptionFamily)`: `OUTBOX_PROFILE, OUTBOX_NOTES, INBOX_NOTES, FEED_NOTES, FEED_PROFILES_ONDEMAND, FEED_PROFILES, FEED_OUTBOX_SWEEP, SEARCH_NOTES, SEARCH_PROFILES, EVENT_LOOKUP, EVENT_INTERACTIONS, PROFILE_BACKFILL, PROFILE_LOOKUP, COUNT, DEFAULT, OTHER`. This is what drives the relay-diagnostics UI's grouping/iconography (`ui/relay/`) — if you add a new `NostrChannels` constant that should show up meaningfully there rather than falling into `OTHER`, add the matching `SubscriptionType` variant and wire `fromChannelId`.

## Subscribing: `EventRepository.subscribeChannel`

`domain/repository/EventRepository.kt`: `fun subscribeChannel(channelId: String, filters: List<EventFilter>)`, implemented in `EventRepositoryImpl.kt`. Call it once per logical subscription; re-calling with the same `channelId` and new filters is how existing channels are meant to be updated (see `NostrSessionManager`'s reconcile loop below), not a new `subscribeChannel` call per change.

## One relay only: `subscribeRelayChannel`

`EventRepository.subscribeRelayChannel(channelId, relayUrl, filters)` pins a channel to one normalized relay URL (`channelRelayPins`, shared with `EventChannelRouting`). `pinnedRelayFor(channelId)` also covers the `-page`/`-resync` channels `loadOlderEvents`/`resyncRecentHistory` derive from it, and `relaysForChannel` sends, refreshes and clears only there. A relay outside `connectedRelays` is dialed for the pin and reached only through `relayOpenedFlow`'s reapply; `canApplyChannel` keeps every unpinned channel off it (they need a `connectedRelays` entry) and skips read-role gating for the pinned one. `clearChannel` of the pinned channel unpins it and `forgetRelay`s a relay no other pin or the relay list needs; `connectToEnabledRelays` redials pinned relays after the session dropped every socket. Publishing never reaches such a relay (it targets `connectedRelays`). Use it for a screen about one relay; don't use it to add a relay to the session.

## Blocked relays (NIP-51 kind 10006)

`BlockedRelaysRepository` (domain; `BlockedRelaysRepositoryImpl` in data) holds the signed-in user's blocked relays, loaded from an encrypted `UserPreferences` snapshot at construction so it holds before any relay or the signer answers; `BlockedRelaysSync` (session-scoped, started by `NostrSessionManager`) refreshes it from the stored own 10006, decrypting private items once per ciphertext. Enforcement points: `UmbraNostrClient.connect()` refuses a blocked URL (`BlockedRelayException`) and closes any open socket the moment a relay is blocked; `NostrSessionManager` drops blocked relays from the reconcile set (so block/unblock reconciles like a relay-set change); `EventRepositoryImpl` keeps them out of `connectToEnabledRelays`, hint dials, pinned dials and `computeAuthorsPerRelay` (an author whose only outbox is blocked falls back to the general relays); NIP-11 (`RelayInfoRepositoryImpl`) and NIP-86 (`RelayManagementRepositoryImpl`) skip them. Any new code that contacts a relay host — a socket, an HTTP request, an image on the relay's info document — checks `isBlocked` first. A screen about one relay observes `blockedRelays` and must not subscribe while it's blocked (see `RelayFeedViewModel.openChannel/closeChannel`).

## The user's relay lists (`Relay` rows)

A `Relay` row's `is…Enabled` flags are what the user's **published** lists declare (`RelayRole` → `OwnRelayList`: 10002 outbox/inbox, 10050 DM, 10007 search, 10086 index, 10013 private); `pendingRoleEdits` holds unpublished edits (`true` add, `false` remove). Umbra uses the edited state (`isListed(role)`; `isReadActive`/`isWriteActive`/… and `isConnectable` derive from it), so an edit applies at once and publishing only tells other clients. Rules that keep this sound:

- Write rows only through `RelayRepository.editRelayByUrl`/`editRelay`/`applyPublishedLists`/`discardPendingEdits`: each is a read-modify-write under the repository's one lock, and every stored row goes through `Relay.normalized()` (drops edits matching the published flag, keeps own relays enabled, clears `isDiscovered` once published, deletes a row on no list that isn't discovered). Never write a whole row from a copy read earlier — a NIP-11 fetch uses the column-only `RelayDao.updateRelayInfo` for that reason.
- An own list arriving from a relay, and a list Umbra just published, both go through `applyPublishedLists(role → urls)`: it touches only those roles and leaves pending edits on top. Applying one list never clears another list's roles.
- Search, index and private lists are `RelayTagList`s, published NIP-44 encrypted to the user and decrypted on arrival by `RelayListDecryptionCoordinator`.
- Only discovered relays have an on/off switch and get auto-disabled (`NostrSessionManager.disableDeadRelay`); private-only relays aren't part of the session's relay set (`hasAnyActiveRole` leaves `PRIVATE` out).

## Private relays carry drafts only (NIP-37)

`DraftSyncService` (session-scoped, started by `NostrSessionManager`) pins one channel per private relay (`NostrChannels.drafts(url)`, blocked relays left out) reading the user's own kind-31234 wraps, and publishes changed drafts with `NostrClient.publishEvent(relayUrl, …)` to the private relays that are open — never through `EventRepository.publishEvent`, which targets the write relays. `EventChannelRouting.canApplyChannel` refuses an unpinned `drafts-` channel, like a relay page's, so a draft REQ never reaches another relay. Don't send anything else to a private relay, and don't publish a draft anywhere else.

## Where connect/reconnect/cooldown lives: `UmbraNostrClient`

`data/nostr/UmbraNostrClient.kt` (`@Singleton`, implements `NostrClient`), the class actually holding OkHttp WebSocket connections. Key constants: `RECONNECT_DELAYS_MS = [0, 5_000, 30_000, 60_000]`, `MAX_CONSECUTIVE_FAILURES_BEFORE_AUTO_DISABLE = 20`, plus SOCKS/Tor-specific throttles (`RATE_LIMIT_THROTTLE_MS`, `BLOCKED_THROTTLE_MS`, `ORBOT_WAIT_DELAYS_MS`) — this is also where Tor-proxy-specific connection failure handling lives, not a generic OkHttp retry. Key methods: `connect(relayUrl): Result<Unit>`, `disconnect(relayUrl)`, `disconnectAll()`, `recordFailureAndScheduleReconnect(relayUrl, reconnectAction)`. The WebSocket bridge is a plain `WebSocketListener` inner class (`WebSocketListenerImpl`) delegating into class-scoped `MutableSharedFlow`s (`_eventFlow`, `_relayIssueFlow`) — **not** `callbackFlow` (see [`umbra-coroutines`](../umbra-coroutines/SKILL.md) for why, and for the hand-rolled `scanEventFrame()` fast-path duplicate-EVENT-frame skip).

## Reconciling the relay set

`NostrSessionManager.start()` (`data/nostr/NostrSessionManager.kt`) `debounce(RELAY_SET_DEBOUNCE_MS)`s relay-set changes before reapplying every channel's REQ to every connected relay (the first snapshot, Tor readiness, network and account changes skip the wait, so the first dial is never held back) — necessary because precise per-relay author routing can shift for *existing* relays too, not just newly-added ones. This is the mechanism a new persistent subscription channel automatically benefits from once it's wired through the standard `subscribeChannel` path — don't build a separate reconcile loop for a new feature's channel.

## Wiring a new subscription — checklist

1. Add a `const val`/prefix-builder to `NostrChannels`.
2. Add a `SubscriptionType` variant if the channel should be distinguishable in relay diagnostics UI.
3. Call `eventRepository.subscribeChannel(NostrChannels.NEW_ID, filters)` from the owning ViewModel's `init {}` (or wherever its lifecycle naturally starts) — key any `LaunchedEffect`/flow collection around it by whatever the subscription actually depends on (pubkey, screen id), not `Unit` (see [`compose-side-effects`](../compose-side-effects/SKILL.md)).
4. If the new channel needs a second, narrower filter layered on top of an existing one rather than a fully separate subscription, check `EventRepositoryImpl` for `setChannelOverlay` before adding a parallel `subscribeChannel` call.
5. Don't forget to unsubscribe/let the channel go stale appropriately when the owning screen leaves — check how `FeedViewModel`/`ThreadViewModel` handle their own channel lifecycle rather than inventing a new teardown path.
6. Pull to refresh on a screen backed by the channel: `eventRepository.refreshChannel(channelId, PULL_REFRESH_TIMEOUT_MS)` through a `PullRefreshController` (`ui/common/`) in the ViewModel, and `UmbraPullToRefreshBox` around the list. It re-sends the open subscription in place (`NostrClient.forgetSentFilters` defeats the identical-REQ dedupe), so don't clear and re-subscribe the channel to "refresh" it.

## Don't

- Don't build a `ComposeSubscriptionManager`/`Subscribable` abstraction layer — three direct call sites (`FeedViewModel`, `ThreadViewModel`, `NostrSessionManager`) is the current shape and it isn't repetitive enough yet to warrant one.
- Don't open a second `WebSocketListener`/client — `UmbraNostrClient` is the single relay connection point, matching CLAUDE.md's single-`OkHttpClient`, TOR-only rule; there is intentionally no second connection path.
- Don't hand-roll a new reconnect/cooldown mechanism for a feature-specific need — `UmbraNostrClient`'s existing per-relay cooldown and `RECONNECT_DELAYS_MS` backoff already cover the general case (see [`nostr-performance-review`](../nostr-performance-review/SKILL.md) for the reconnect-storm-prevention rationale already documented there).

`subscribeChannel` applies on the leading edge: a channel that hasn't changed in the last `CHANNEL_RESUBSCRIBE_DEBOUNCE_MS` sends its REQ at once (a screen just opened); only a burst of changes to the same channel waits and sends its last version.
