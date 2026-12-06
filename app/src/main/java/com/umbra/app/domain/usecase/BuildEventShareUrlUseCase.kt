package com.umbra.app.domain.usecase

import com.umbra.app.domain.nip19.Bech32Encoder

/**
 * Builds the njump.me share URL for an event — the single share action Umbra exposes (a link,
 * opened directly in the platform's native share sheet).
 */
class BuildEventShareUrlUseCase {
    operator fun invoke(eventId: String): String = noteShareUrl(eventId)
}

/** The njump.me link to a note, readable by anyone without a Nostr client. */
fun noteShareUrl(eventId: String): String = "https://njump.me/${Bech32Encoder.encodeNevent(eventId)}"

/** The njump.me link to a profile, readable by anyone without a Nostr client. */
fun profileShareUrl(pubkey: String): String = "https://njump.me/${Bech32Encoder.encodeNpub(pubkey)}"
