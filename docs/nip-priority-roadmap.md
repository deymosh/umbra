# Umbra NIP Priority Roadmap

This roadmap sequences **unimplemented or partial** NIPs only — a fully-shipped NIP is removed
from here once it's `YES` in [docs/nip-social-coverage.md](docs/nip-social-coverage.md), which
remains the source of truth for full status (including what's already done). Don't re-add a NIP
here just because it once appeared — check coverage status first.

## Priority 1 (core social interoperability)

*(NIP-01, 02, 05, 10, 11, 18, 19, 22, 25, 65 shipped — nothing left in this tier.)*

## Priority 2 (network efficiency and relay correctness)

1. NIP-66 Relay discovery/liveness — no event flow yet

*(NIP-42, 45, 50, 67, 77 shipped — removed from this tier.)*

## Priority 3 (direct messaging and private social)

1. NIP-17 Private direct messages
2. NIP-44 Versioned encrypted payloads
3. NIP-59 Gift wrap
4. NIP-62 Request to vanish

## Priority 4 (rich social features)

1. NIP-7D Forum threads — pending: domain builder/parser only, no subscription or UI
2. NIP-A4 Public messages — pending: domain builder/parser only, no subscription or UI
3. NIP-C7 Chats — pending: domain builder/parser only, no chat UI
4. NIP-A3 Payment targets — editing/publishing your own list (reading and paying is done)
5. NIP-51 Lists — communities, plus editing interest sets (`30015`); interests (`10015`), follow
   sets, bookmark sets, blocked relays (`10006`) and search relays (`10007`) are done
6. NIP-58 Badges — kind constants only, no badge UX
7. NIP-71 Video events end-to-end — profiles' Media grid and the post view are done; home feed,
   addressable videos and composing remain
8. NIP-84 Highlights
9. NIP-88 Polls
10. NIP-89 Recommended app handlers
11. NIP-A0 Voice messages
12. NIP-B0 Web bookmarks
13. ~~NIP-37 Draft wraps~~ — done: private relay list (`10013`) and drafts (`31234`); checkpoints (`1234`) left out

*(NIP-27, 30, 36, 56, 57, 68 and 92 shipped — removed from this tier.)*

## Deferred (large features, explicitly on hold)

- NIP-29 Relay-based Groups — group membership, admin events, and moderation are a large feature;
  kind constants exist but the group UX/controls are deliberately untouched. Not sequenced into a
  priority tier above until a decision is made to pick it up.

## Platform and distribution roadmap

Non-NIP product/platform items, tracked separately from protocol-sequencing priorities above
(UI/UX work towards a Twitter-style client is sequenced in [ux-roadmap.md](ux-roadmap.md)):

- Push notifications (via relay subscription hints)
- F-Droid packaging and distribution
- Google Play Store release (requires legal privacy policy)
- Light theme
- Internationalization (i18n)
- Hardware key support (YubiKey, NFC)
- Biometric signing
- Desktop client (TBD)

## Notes

- Out-of-scope NIPs for Umbra social client are tracked as `NO` in [docs/nip-social-coverage.md](docs/nip-social-coverage.md).
- Any new NIP work must preserve TOR-only transport and Amber-only signing constraints from [AUDIT.md](AUDIT.md).
