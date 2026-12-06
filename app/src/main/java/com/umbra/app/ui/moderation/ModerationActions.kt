package com.umbra.app.ui.moderation

import androidx.compose.runtime.staticCompositionLocalOf
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip56.ReportTarget

/**
 * Follow, mute-thread and report from any note's or profile's menu; null when the session can't
 * sign (read-only), so those rows don't show at all.
 */
class ModerationActions(
    val isFollowing: (String) -> Boolean,
    val toggleFollow: (String) -> Unit,
    val muteThread: (Event) -> Unit,
    val report: (ReportTarget) -> Unit
)

val LocalModeration = staticCompositionLocalOf<ModerationActions?> { null }
