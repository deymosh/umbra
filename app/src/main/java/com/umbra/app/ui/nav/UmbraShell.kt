package com.umbra.app.ui.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.umbra.app.domain.repository.UserRepository

/**
 * The root scaffold around the NavHost: the shared drawer, the bottom bar and the compose FAB.
 * The bar's height (navigation-bar inset included) is padded off the content and consumed as an
 * inset, so screens that pad for the system navigation bar don't add a second gap above the bar.
 */
@Composable
fun UmbraShell(
    shell: TabShellState,
    shellState: ShellState,
    userRepository: UserRepository,
    showBottomBar: Boolean,
    showComposeFab: Boolean,
    drawerEnabled: Boolean,
    onCompose: () -> Unit,
    onDrawerProfile: () -> Unit,
    onDrawerPeopleLists: () -> Unit,
    onDrawerHashtags: () -> Unit,
    onDrawerDrafts: () -> Unit,
    onDrawerReadLater: () -> Unit,
    onDrawerRelays: () -> Unit,
    onDrawerFilters: () -> Unit,
    onDrawerSettings: () -> Unit,
    onDrawerLogout: () -> Unit,
    content: @Composable () -> Unit
) {
    val tabs = shellState.tabs
    ModalNavigationDrawer(
        drawerState = shell.drawerState,
        // Only tab roots open it with a swipe; elsewhere the edge swipe belongs to the screen.
        gesturesEnabled = drawerEnabled || shell.drawerState.isOpen,
        drawerContent = {
            UmbraDrawerContent(
                currentProfile = shellState.profile,
                currentPubkey = shellState.signerPubkey,
                onProfile = onDrawerProfile,
                onRelays = onDrawerRelays,
                onFilters = onDrawerFilters,
                onSettings = onDrawerSettings,
                onLogout = onDrawerLogout,
                userRepository = userRepository,
                onReadLater = onDrawerReadLater,
                onPeopleLists = onDrawerPeopleLists.takeIf { shellState.canSign },
                onHashtags = onDrawerHashtags.takeIf { shellState.canSign },
                onDrafts = onDrawerDrafts.takeIf { shellState.canSign }
            )
        }
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            // A single tab (anonymous sessions) needs no bar.
            bottomBar = {
                if (showBottomBar && tabs.size > 1) {
                    UmbraBottomBar(
                        tabs = tabs,
                        selected = shell.selectedTab,
                        unreadNotifications = shellState.unreadNotificationCount,
                        onSelect = shell::selectTab
                    )
                }
            },
            floatingActionButton = {
                if (showComposeFab && shellState.canSign) ComposeFab(onClick = onCompose)
            },
            // Screens handle the status bar themselves; only the bar's own height is passed down.
            contentWindowInsets = WindowInsets(0)
        ) { innerPadding: PaddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) {
                content()
            }
        }
    }
}
