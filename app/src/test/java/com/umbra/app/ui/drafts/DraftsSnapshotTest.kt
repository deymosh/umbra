package com.umbra.app.ui.drafts

import android.app.Application
import com.umbra.app.domain.nip37.Draft
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Sample drafts edited mid-hour or mid-day before the test runs, so a few minutes between building
 * them and rendering never change their relative-time labels.
 */
internal object DraftFixtures {
    private const val MINUTE = 60_000L
    private val now = System.currentTimeMillis()

    val drafts = listOf(
        Draft(
            id = "d1",
            content = "Totality lasted four minutes and the temperature dropped so fast the birds went quiet. Writing it all down before I forget the details.",
            updatedAt = now - 90 * MINUTE,
            syncedAt = 1,
            dirty = true
        ),
        Draft(
            id = "d2",
            content = "Agreed, the corona looked twice as wide through the binoculars",
            replyToEventId = "e".repeat(64),
            updatedAt = now - 210 * MINUTE,
            syncedAt = 1,
            dirty = false
        ),
        Draft(
            id = "d3",
            content = "Packing list for Namibia:\n- tripod\n- solar filters\n- spare batteries",
            updatedAt = now - 60 * 60 * MINUTE,
            syncedAt = 1,
            dirty = false
        )
    )
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = PHONE)
class DraftsSnapshotTest {

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun localOnly() = snapshot("Drafts_local_only") {
        DraftsContent(
            state = DraftsState(drafts = DraftFixtures.drafts, isLoading = false, privateRelaysConfigured = false),
            onNavigateBack = {}, onOpenDraft = {}, onDeleteDraft = {}, onAddPrivateRelay = {}, onSyncNow = {}
        )
    }

    @Test
    fun waitingToSync() = snapshot("Drafts_waiting") {
        DraftsContent(
            state = DraftsState(
                drafts = DraftFixtures.drafts,
                isLoading = false,
                privateRelaysConfigured = true,
                waitingCount = 1
            ),
            onNavigateBack = {}, onOpenDraft = {}, onDeleteDraft = {}, onAddPrivateRelay = {}, onSyncNow = {}
        )
    }

    @Test
    fun empty() = snapshot("Drafts_empty") {
        DraftsContent(
            state = DraftsState(isLoading = false, privateRelaysConfigured = true),
            onNavigateBack = {}, onOpenDraft = {}, onDeleteDraft = {}, onAddPrivateRelay = {}, onSyncNow = {}
        )
    }
}
