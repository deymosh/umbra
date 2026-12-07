package com.umbra.app.ui.notifications

import android.app.Application
import com.umbra.app.domain.notifications.NotificationGroup
import com.umbra.app.domain.notifications.NotificationType
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = PHONE)
class NotificationsSnapshotTest {
    private val now = SnapshotFixtures.now
    private val myNote = SnapshotFixtures.note("mine", SnapshotFixtures.BOB, "Watching the partial phase from the rooftop. Clear skies all afternoon.", 3 * 3600)

    private val mySensitiveNote = SnapshotFixtures.note(
        "mine-cw", SnapshotFixtures.BOB, "Unfiltered sun through the eyepiece, don't try this.", 5 * 3600,
        tags = listOf(listOf("content-warning", "eye safety"))
    )

    // A mention and a liked note that are sensitive: the rows say so instead of printing the text.
    private val state = NotificationsState(
        groups = listOf(
            NotificationGroup("ZAP:x", NotificationType.ZAP, listOf(SnapshotFixtures.ALICE), now - 120, myNote.id, zapTotalSats = 5_000, zapComment = "for the rooftop shot"),
            NotificationGroup("REPLY:y", NotificationType.REPLY, listOf(SnapshotFixtures.CAROL), now - 900, myNote.id, event = SnapshotFixtures.reply),
            NotificationGroup("REACTION:z", NotificationType.REACTION, listOf(SnapshotFixtures.ALICE, SnapshotFixtures.CAROL, SnapshotFixtures.BOB), now - 3_600, myNote.id, reactions = listOf("🔥", "+")),
            NotificationGroup("MENTION:v", NotificationType.MENTION, listOf(SnapshotFixtures.ALICE), now - 5_400, null, event = SnapshotFixtures.nsfwNote),
            NotificationGroup("REACTION:u", NotificationType.REACTION, listOf(SnapshotFixtures.CAROL), now - 6_000, mySensitiveNote.id, reactions = listOf("+")),
            NotificationGroup("REPOST:w", NotificationType.REPOST, listOf(SnapshotFixtures.CAROL), now - 7_200, myNote.id)
        ),
        profiles = mapOf(
            SnapshotFixtures.ALICE to SnapshotFixtures.alice,
            SnapshotFixtures.BOB to SnapshotFixtures.bob,
            SnapshotFixtures.CAROL to SnapshotFixtures.carol
        ),
        targets = mapOf(myNote.id to myNote, mySensitiveNote.id to mySensitiveNote),
        seenAt = now - 1_000,
        isLoading = false
    )

    @Test
    fun notifications() = snapshot("Notifications") {
        NotificationsContent(state = state, onNavigateBack = {}, onFilter = {}, onOpenThread = {}, onOpenProfile = {})
    }

    /** The tab root at 360dp: no back button, Mentions selected, "Mark all read" in the top bar. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun mentionsNarrow() = snapshot("Notifications_mentionsNarrow") {
        NotificationsContent(
            state = state.copy(filter = NotificationFilter.MENTIONS),
            onNavigateBack = null, onFilter = {}, onOpenThread = {}, onOpenProfile = {}
        )
    }
}
