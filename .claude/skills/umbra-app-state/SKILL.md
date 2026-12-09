---
name: umbra-app-state
description: EventLruCache, the SQLCipher Room DB, UserPreferences, or deciding whether new state persists or stays in memory.
---

# App state in Umbra: Room (own user) + EventLruCache (everyone else)

AUDIT.md's rule in one line: **"Only the signed-in user's own events persist [to Room]. Everyone else's content lives only in an in-memory, access-order `EventLruCache` and is re-fetched from relays as needed."** This skill is where that rule actually lives in code — read it before adding any new kind of cached/persisted state.

## The two tiers

**L1 — `EventLruCache`** (`data/repository/EventLruCache.kt`): a plain `LinkedHashMap<String, Event>(16, 0.75f, accessOrder = true)` with `removeEldestEntry` calling `onEvicted(eldest.value)`. API: `get(id)`, `put(event)`, `remove(id)`, `snapshot(): List<Event>`, `clear()`, `size`. Deliberately not `android.util.LruCache` — needs to be testable in plain JVM unit tests without Robolectric. In `EventRepositoryImpl`, `cachedEvents = EventLruCache(maxSize = 50_000, onEvicted = { cachedEngagementIndex.remove(it.id) })`.

**L2 — Room, SQLCipher-encrypted**: `EncryptedUmbraDatabase` (`data/db/EncryptedUmbraDatabase.kt`), `@Database(entities = [EventEntity, UserProfileEntity, EventTagEntity, RelayEntity, FeedFilterEntity, ReactionEmojiEntity, LocalEmojiPackEntity, DraftEntity], version = 1)` (beta: schema changes stay on version 1 and need a reinstall, no migrations), one `…Dao()` accessor per entity. Every table is emptied by `EventRepositoryImpl.clearAllData()` (logout, panic wipe) — a new table must be added there. Anything stored outside the database (a `SecurePreferences` file, an in-memory cache of user data) implements `domain/repository/WipeableStore` and is bound `@IntoSet` in `di/WipeModule.kt`, so `LogoutUseCase` wipes it. Nothing survives a wipe that says anything about the user — settings, the chosen signer app, Tor's settings and files, media caches and temporary copies, the clipboard all go; the app is left as a fresh install. The database deletes with `secure_delete` and `clearAllData()` ends with `VACUUM` + `wal_checkpoint(TRUNCATE)`, so deleted rows don't linger in free pages. Per-session lookup maps in `EventRepositoryImpl` (who was looked up, which relays served them) are cleared in `clearAllData()` too: a new one must be added there. Per-account state the user owns (local emoji packs, drafts) keys its rows by `accountPubkey`. `EventRepositoryImpl.cachedEventsMutex: Mutex` guards writes into it.

## The persistence decision — two separate checks, don't conflate them

`EventRepositoryImpl.shouldPersistEvent(event)` decides Room vs not:

```kotlin
if (isCurrentUserPubkey(event.pubkey)) return true   // own events: always persist
// everyone else: only if kind ∈ USEFUL_PERSISTED_KINDS, or a reply/reaction/repost/zap,
// or explicitly pinned via pinnedProfileAuthors — subject to mute/NSFW/excluded-tag filtering
```

`isCurrentUserPubkey` compares against `currentUserArchivePubkey()` (`userPreferences.getPublicKey() ?: activeUserPubkey`).

Separately, `shouldStoreInMemoryCache(eventPubkey, currentUserPubkey)` decides `EventLruCache` vs not — `true` for **everyone except the current user** (the current user's own events skip the LRU entirely and go straight to Room; they don't need a second, evictable copy). So for a given event exactly one of "goes to Room" or "goes to the LRU" is the steady-state outcome, split on whether the author is the signed-in user — not "both tiers for everyone" the way a generic two-tier-cache description might suggest.

**When adding a new event kind or feature that caches something:** don't add a new ad-hoc cache. Route through `shouldPersistEvent`/`shouldStoreInMemoryCache`'s existing decision, or extend `USEFUL_PERSISTED_KINDS` if the new kind genuinely needs to survive app restart for other users' content (rare — most new kinds should rely on the LRU + re-fetch-from-relay model, matching the in-memory event graph philosophy documented in CLAUDE.md).

## Session / login state

`UserPreferences` (`domain/preferences/UserPreferences.kt`, backed by encrypted `SecurePreferences`) is the actual session store: `savePublicKey`, `getPublicKey(): String?`, `isLoggedIn()`, `isAnonymousSession()`, `canSignWithAmber()`, `logout()`, `clearAll()`, `getPublicKeyFlow(): StateFlow<String?>`. It also holds small per-user settings and on-device-only state (notifications watermark, private-list defaults, relay AUTH mode, the Search tab's recent queries); anything added there must be reset in `clearAll()`, which logout and panic wipe call. `getPublicKey()` is served from memory (the same value as `getPublicKeyFlow()`), and `SecurePreferences` keeps each decrypted value with its ciphertext, so a read only reaches the AndroidKeyStore (a binder call) when the stored value changed — keep it that way: hot paths (ingest checks the pubkey per relay event) must never decrypt per call. `LogoutUseCase` runs `NonCancellable`: a wipe always finishes even when the screen that started it goes away.

**Don't confuse this with `NostrSessionManager`** (`data/nostr/NostrSessionManager.kt`) — that's a different class, the app-level relay-connect/backfill orchestrator (owns its own `CoroutineScope`, reconciles the enabled relay set on a debounce — see [`umbra-relay-client`](../umbra-relay-client/SKILL.md) and [`umbra-coroutines`](../umbra-coroutines/SKILL.md)). `UserPreferences` is "who is logged in," `NostrSessionManager` is "what is the app doing about it."

## Where this differs from a mutable, always-persist design on purpose

A mutable, always-on object graph (`Note`/`User` singletons, LiveData/Flow per object) that persists everyone's events it has ever seen is a design other Nostr clients use. Umbra's design is stricter by choice, not by gap: immutable `@Immutable` UI state + Clean Architecture layering (CLAUDE.md), and only the signed-in user's own archive survives a restart — everyone else's content is treated as ephemeral, re-fetchable from relays, matching the in-memory event graph philosophy CLAUDE.md explicitly cites as the model for `EventLruCache`. Don't port a "persist everything, evict never" object graph here even if it looks like it would simplify a feature — it conflicts with the audit rule directly.

## Don't

- Don't add a second `LruCache`/in-memory event store for a new feature — extend `EventLruCache`'s existing eviction/lookup, or reuse `EventRepositoryImpl`'s existing hooks.
- Don't persist another user's content to Room without checking `shouldPersistEvent`'s existing allow-list logic first — that's the audit-relevant line, not a place to special-case around.
- Don't read `UserPreferences.getPublicKey()` synchronously somewhere reactive should be used instead — prefer `getPublicKeyFlow()` when the value needs to drive UI/repository reactivity (see how `FeedViewModel.notesFlow` folds it into its `combine(...)`, covered in [`umbra-feed-patterns`](../umbra-feed-patterns/SKILL.md)).
