package com.umbra.app.ui.moderation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.umbra.app.domain.feed.sensitiveContentWarning
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip36.ContentWarning

/**
 * Whether #nsfw notes show behind a reveal card: the Home filter's user-owned Hide NSFW switch,
 * provided app-wide. True when nothing provides it, so an unwired surface errs toward veiling.
 */
val LocalVeilNsfw = staticCompositionLocalOf { true }

/** [event]'s reveal-card warning on any surface ([sensitiveContentWarning]), or null to show it. */
@Composable
fun rememberSensitiveContentWarning(event: Event): ContentWarning? {
    val veilNsfw = LocalVeilNsfw.current
    return remember(event.id, event.tags, veilNsfw) { sensitiveContentWarning(event, veilNsfw) }
}
