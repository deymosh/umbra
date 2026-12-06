package com.umbra.app.ui.moderation

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.umbra.app.domain.nip56.ReportTarget
import com.umbra.app.domain.nip56.ReportType
import com.umbra.app.ui.components.ActionsList
import com.umbra.app.ui.feed.eventActionItems
import com.umbra.app.ui.profile.profileMenuItems
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The note menu, the profile menu and the report sheet, at the narrowest phone width. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = NARROW_PHONE)
class ModerationSnapshotTest {

    private val moderation = ModerationActions(
        isFollowing = { false },
        toggleFollow = {},
        muteThread = {},
        report = {}
    )

    /** Draws [content] as the sheet's surface at the bottom of the screen. */
    @Composable
    private fun Sheet(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.extraLarge)
                    .padding(top = 20.dp)
            ) { content() }
        }
    }

    @Test
    fun noteMenu() = snapshot("Moderation_note_menu") {
        CompositionLocalProvider(LocalModeration provides moderation) {
            Sheet {
                ActionsList(
                    actions = eventActionItems(
                        target = SnapshotFixtures.textNote,
                        authorName = "Alice Moreau, writing from the far side of the moon",
                        isPinned = false,
                        isCurrentUserEvent = false,
                        onPin = {},
                        onMute = {},
                        onDeleteRequest = {},
                        getEventJson = { "{}" }
                    ),
                    onDismissRequest = {}
                )
            }
        }
    }

    @Test
    fun profileMenu() = snapshot("Moderation_profile_menu") {
        Sheet {
            ActionsList(
                actions = profileMenuItems(
                    isOwnProfile = false,
                    canSign = true,
                    isMuted = false,
                    onShare = {},
                    onToggleMute = {},
                    onReport = {},
                    onBlock = {}
                ),
                onDismissRequest = {}
            )
        }
    }

    @Test
    fun reportNote() = snapshot("Moderation_report_note") {
        Sheet {
            ReportContent(
                target = ReportTarget.Note(SnapshotFixtures.textNote.id, SnapshotFixtures.ALICE),
                onSend = { _, _ -> },
                onCancel = {},
                initialType = ReportType.SPAM
            )
        }
    }
}
