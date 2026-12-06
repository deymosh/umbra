package com.umbra.app.ui.engagement

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.umbra.app.domain.engagement.NoteEngagers
import com.umbra.app.domain.engagement.OwnEngagement
import com.umbra.app.domain.engagement.Reactor
import com.umbra.app.domain.engagement.Reposter
import com.umbra.app.domain.engagement.Zapper
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.ui.common.toImmutableSnapshot
import com.umbra.app.ui.feed.EventCard
import com.umbra.app.ui.settings.ZapAmountsFields
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.snapshot
import com.umbra.app.ui.zap.LocalZapLauncher
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = NARROW_PHONE)
class EngagementSnapshotTest {

    private val dave = "d4e5d4e5e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f93"

    private val engagers = NoteEngagers(
        reactions = listOf(
            Reactor(SnapshotFixtures.ALICE, "+", null, 30),
            Reactor(SnapshotFixtures.BOB, "🔥", null, 20),
            Reactor(SnapshotFixtures.CAROL, ":umbra:", CustomEmoji("umbra", "https://example.com/umbra.png"), 10),
            Reactor(dave, "+", null, 5)
        ),
        reposts = listOf(Reposter(SnapshotFixtures.BOB, 20)),
        zaps = listOf(
            Zapper("r1", SnapshotFixtures.ALICE, 21_000, "Incredible shot", verified = true, createdAt = 30),
            Zapper("r2", SnapshotFixtures.BOB, 500, null, verified = true, createdAt = 20),
            Zapper("r3", SnapshotFixtures.CAROL, 210, null, verified = true, createdAt = 15, anonymous = true),
            Zapper("r4", dave, null, "trust me", verified = false, createdAt = 10)
        )
    )

    private val profiles = mapOf(
        SnapshotFixtures.ALICE to SnapshotFixtures.alice,
        SnapshotFixtures.BOB to SnapshotFixtures.bob,
        SnapshotFixtures.CAROL to SnapshotFixtures.carol
    ).toImmutableSnapshot()

    private fun sheet(name: String, tab: EngagementTab, state: EngagersUiState? = null) = snapshot(name) {
        Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 16.dp)) {
            EngagersContent(
                state = state ?: EngagersUiState(noteId = "n", tab = tab, engagers = engagers, profiles = profiles, loading = false),
                onSelectTab = {},
                onOpenProfile = {}
            )
        }
    }

    @Test
    fun reactions() = sheet("Engagers_reactions", EngagementTab.REACTIONS)

    @Test
    fun zaps() = sheet("Engagers_zaps", EngagementTab.ZAPS)

    @Test
    fun empty() = sheet("Engagers_empty", EngagementTab.REPOSTS, EngagersUiState(noteId = "n", tab = EngagementTab.REPOSTS, loading = false))

    /** Liked and zapped by the signed-in user, with tappable counts: the chips a note shows after one-tap actions. */
    @Test
    fun engagedCard() = snapshot("Engagers_engagedCard") {
        val note = SnapshotFixtures.shortNote
        CompositionLocalProvider(
            LocalOwnEngagement provides OwnEngagement(reacted = setOf(note.id), zapped = setOf(note.id)),
            LocalZapLauncher provides {},
            LocalEngagersLauncher provides { _, _ -> }
        ) {
            Column {
                EventCard(
                    event = note,
                    userProfile = SnapshotFixtures.bob,
                    userRepository = SnapshotFixtures.userRepository,
                    torDataSourceFactory = SnapshotFixtures.tors,
                    animateAvatars = false,
                    currentUserPubkey = SnapshotFixtures.ALICE,
                    replyCount = 3,
                    reactionCount = 1_204,
                    repostCount = 18,
                    zapSats = 42_000
                )
            }
        }
    }

    // The dialog's body alone: a dialog window with text fields never settles under Robolectric.
    @Test
    fun zapAmounts() = snapshot("Engagers_zapAmounts") {
        Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(24.dp)) {
            ZapAmountsFields(fields = listOf("21", "210", "2100", "21000", "", ""), onChange = { _, _ -> })
        }
    }
}
