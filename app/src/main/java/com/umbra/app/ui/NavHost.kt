package com.umbra.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavType
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.umbra.app.R
import com.umbra.app.domain.nip21.NostrUriEntity
import com.umbra.app.domain.nip21.resolveNostrUri
import com.umbra.app.ui.broadcast.BroadcastViewModel
import com.umbra.app.ui.components.AddToListSheet
import com.umbra.app.ui.components.BroadcastBanner
import com.umbra.app.ui.components.CustomEmojiCatalogViewModel
import com.umbra.app.ui.components.LocalCustomEmojiGroups
import com.umbra.app.ui.composer.ComposerScreen
import com.umbra.app.ui.composer.ComposerViewModel
import com.umbra.app.ui.drafts.DraftsScreen
import com.umbra.app.ui.drafts.DraftsViewModel
import com.umbra.app.ui.zap.ZapHost
import com.umbra.app.ui.engagement.EngagersHost
import com.umbra.app.ui.engagement.LocalOwnEngagement
import com.umbra.app.ui.engagement.OwnEngagementViewModel
import com.umbra.app.ui.readlater.LocalReadLater
import com.umbra.app.ui.bookmarks.BookmarkActions
import com.umbra.app.ui.bookmarks.BookmarksScreen
import com.umbra.app.ui.bookmarks.BookmarksViewModel
import com.umbra.app.ui.bookmarks.LocalBookmarks
import com.umbra.app.ui.lists.FollowSetsScreen
import com.umbra.app.ui.lists.FollowSetsViewModel
import com.umbra.app.ui.hashtag.FollowedHashtagsScreen
import com.umbra.app.ui.hashtag.FollowedHashtagsViewModel
import com.umbra.app.ui.lists.LocalPeopleLists
import com.umbra.app.ui.moderation.LocalModeration
import com.umbra.app.ui.moderation.LocalVeilNsfw
import com.umbra.app.ui.moderation.ModerationActions
import com.umbra.app.ui.moderation.ModerationViewModel
import com.umbra.app.ui.moderation.ReportSheet
import com.umbra.app.ui.mutes.MuteListScreen
import com.umbra.app.ui.mutes.MuteListViewModel
import com.umbra.app.ui.emoji.EmojiPacksScreen
import com.umbra.app.ui.emoji.EmojiPacksViewModel
import com.umbra.app.ui.readlater.ReadLaterActions
import com.umbra.app.ui.readlater.ReadLaterScreen
import com.umbra.app.ui.readlater.ReadLaterViewModel
import androidx.compose.runtime.CompositionLocalProvider
import com.umbra.app.ui.hashtag.HashtagScreen
import com.umbra.app.ui.hashtag.HashtagViewModel
import com.umbra.app.ui.hashtag.LocalHashtagNavigator
import com.umbra.app.ui.nav.LocalTabReselections
import com.umbra.app.ui.nav.ShellViewModel
import com.umbra.app.ui.nav.UmbraShell
import com.umbra.app.ui.nav.UmbraTab
import com.umbra.app.ui.search.SearchScreen
import com.umbra.app.ui.search.SearchViewModel
import com.umbra.app.ui.nav.rememberAppNavigator
import com.umbra.app.ui.nav.rememberTabShellState
import com.umbra.app.ui.auth.rememberPrivacyLogout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.umbra.app.ui.nav.TabShellState
import com.umbra.app.ui.networkusage.NetworkUsageScreen
import com.umbra.app.ui.networkusage.NetworkUsageViewModel
import com.umbra.app.ui.notifications.NotificationsScreen
import com.umbra.app.ui.notifications.NotificationsViewModel
import com.umbra.app.ui.auth.LoginScreen
import com.umbra.app.ui.feed.FeedScreen
import com.umbra.app.ui.feed.ThreadScreen
import com.umbra.app.ui.blossom.BlossomServersScreen
import com.umbra.app.ui.devoptions.DeveloperOptionsScreen
import com.umbra.app.ui.devoptions.DeveloperOptionsViewModel
import com.umbra.app.ui.devoptions.dbinspector.DbInspectorScreen
import com.umbra.app.ui.devoptions.dbinspector.DbInspectorViewModel
import com.umbra.app.ui.resourceusage.AppResourceUsageScreen
import com.umbra.app.ui.resourceusage.AppResourceUsageViewModel
import com.umbra.app.ui.feedconfig.FeedConfigScreen
import com.umbra.app.ui.feedconfig.FeedFilterEditScreen
import com.umbra.app.ui.profile.ProfileScreen
import com.umbra.app.ui.profile.EditProfileScreen
import com.umbra.app.ui.relay.ActiveSubscriptionsScreen
import com.umbra.app.ui.relay.RelayConfigScreen
import com.umbra.app.ui.relay.FavoriteRelaysViewModel
import com.umbra.app.ui.relay.BlockedRelaysViewModel
import com.umbra.app.ui.relay.RelayDetailsScreen
import com.umbra.app.ui.relay.RelayFeedScreen
import com.umbra.app.ui.relay.RelayFeedViewModel
import com.umbra.app.ui.relay.RelayManagementScreen
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.ui.settings.SettingsScreen
import com.umbra.app.ui.settings.AppearanceScreen
import com.umbra.app.ui.settings.AppearanceViewModel
import com.umbra.app.ui.tor.TorGateScreen
import com.umbra.app.ui.tor.TorState
import com.umbra.app.ui.auth.LoginViewModel
import com.umbra.app.ui.tor.TorGateViewModel
import com.umbra.app.ui.tor.TorCircuitsScreen
import com.umbra.app.ui.tor.TorCircuitsViewModel
import com.umbra.app.ui.tor.TorSettingsScreen
import com.umbra.app.ui.tor.TorSettingsViewModel
import com.umbra.app.ui.feed.FeedViewModel
import com.umbra.app.ui.feed.ThreadViewModel
import com.umbra.app.ui.relay.RelayConfigViewModel
import com.umbra.app.ui.blossom.BlossomServersViewModel
import com.umbra.app.ui.feedconfig.FeedConfigViewModel
import com.umbra.app.ui.profile.ProfileViewModel
import com.umbra.app.ui.profile.EditProfileViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class Screen(val route: String) {
    object Login         : Screen("login")
    object TorGate       : Screen("tor_gate")
    // Tor's own settings and circuits sit outside the signed-in shell: on a network that blocks
    // Tor they are reached from the gate, before anything else can load.
    object TorSettings   : Screen("tor_settings")
    object TorCircuits   : Screen("tor_circuits")
    // The signed-in shell under the bottom bar: one nested graph per tab (UmbraTab) plus every
    // detail screen, declared once and pushed onto whichever tab is selected. Signing out pops it.
    object Main          : Screen("main")
    object HomeTab       : Screen("tab_home")
    object SearchTab     : Screen("tab_search")
    object NotificationsTab : Screen("tab_notifications")
    object BookmarksTab  : Screen("tab_bookmarks")
    object ProfileTab    : Screen("tab_profile")
    object Feed          : Screen("feed")
    object Search        : Screen("search")
    /** The Profile tab's root: the signed-in user's own profile (no pubkey argument). */
    object OwnProfile    : Screen("me")
    object Thread        : Screen("thread/{eventId}") {
        fun forEvent(eventId: String) = "thread/${Uri.encode(eventId)}"
    }
    object Settings      : Screen("settings")
    object Notifications : Screen("notifications")
    object NetworkUsage  : Screen("network_usage")
    object ReadLater     : Screen("read_later")
    object Bookmarks     : Screen("bookmarks")
    object FollowSets    : Screen("follow-sets")
    object FollowedHashtags : Screen("followed-hashtags")
    object Drafts : Screen("drafts")
    object MuteList      : Screen("mute-list")
    object EmojiPacks    : Screen("emoji_packs")
    object Hashtag       : Screen("tag/{tag}") {
        fun forTag(tag: String) = "tag/${Uri.encode(tag.removePrefix("#").lowercase())}"
    }
    object RelayFeed     : Screen("relay_feed/{url}") {
        fun forRelay(relayUrl: String) = "relay_feed/${Uri.encode(normalizeRelayUrl(relayUrl))}"
    }
    // Wraps RelayConfig/RelayDetails/ActiveSubscriptions (see the nested navigation() graph
    // below) so the three share one RelayConfigViewModel instance instead of each getting its
    // own screen-scoped one. Never navigated to directly — entered via RelayConfig, its start
    // destination.
    object RelayGraph    : Screen("relay_graph")
    object RelayConfig   : Screen("relay_config")
    object RelayDetails  : Screen("relay_details/{relayId}") {
        fun forRelay(relayId: String) = "relay_details/$relayId"
    }
    object RelayManagement : Screen("relay_management/{relayId}") {
        fun forRelay(relayId: String) = "relay_management/$relayId"
    }
    object ActiveSubscriptions : Screen("active_subscriptions")
    // Wraps FeedConfig/FeedFilterEdit (see the nested navigation() graph below) so both share one
    // FeedConfigViewModel instance instead of each getting its own screen-scoped one — same
    // reasoning as RelayGraph above. Never navigated to directly — entered via FeedConfig, its
    // start destination.
    object FeedConfigGraph : Screen("feed_config_graph")
    object FeedConfig    : Screen("feed_config")
    object FeedFilterEdit : Screen("feed_filter_edit")
    object BlossomServers : Screen("blossom_servers")
    object DeveloperOptions : Screen("developer_options")
    object AppResourceUsage : Screen("app_resource_usage")
    object DbInspector : Screen("db_inspector")
    object Appearance : Screen("appearance")
    object Profile       : Screen("profile/{pubkey}") {
        fun forPubkey(pubkey: String) = "profile/$pubkey"
    }
    object EditProfile   : Screen("edit_profile")
    object Composer      : Screen("composer?replyTo={replyTo}&quote={quote}&draft={draft}") {
        fun new() = "composer"
        fun reply(eventId: String) = "composer?replyTo=${Uri.encode(eventId)}"
        fun quote(eventId: String) = "composer?quote=${Uri.encode(eventId)}"
        fun draft(draftId: String) = "composer?draft=${Uri.encode(draftId)}"
    }
}

// Was 560/500 — well past Material's ~300ms guidance for a screen-to-screen slide, and long
// enough to read as sluggish on its own (independent of any actual jank during the transition).
private const val FORWARD_NAV_TRANSITION_DURATION_MS = 300
private const val BACK_NAV_TRANSITION_DURATION_MS = 300

private const val TAB_SWITCH_FADE_MS = 150

/** True when the screen coming in is where a tab switch landed (see TabShellState.tabSwitchEntryId). */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(shell: TabShellState): Boolean =
    targetState.id == shell.tabSwitchEntryId

private fun shouldSkipNavAnimation(fromRoute: String?, toRoute: String?): Boolean {
    if (fromRoute == null || toRoute == null) return false

    val enteringFeedFromBootstrap =
        (fromRoute == Screen.TorGate.route || fromRoute == Screen.Login.route) &&
            toRoute == Screen.Feed.route

    val leavingFeedToBootstrap =
        fromRoute == Screen.Feed.route &&
            (toRoute == Screen.TorGate.route || toRoute == Screen.Login.route)

    return enteringFeedFromBootstrap || leavingFeedToBootstrap
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.forwardEnterTransition(shell: TabShellState): EnterTransition {
    if (shouldSkipNavAnimation(initialState.destination.route, targetState.destination.route)) {
        return EnterTransition.None
    }
    if (isTabSwitch(shell)) return fadeIn(tween(TAB_SWITCH_FADE_MS))

    return slideInHorizontally(
        initialOffsetX = { fullWidth -> fullWidth },
        animationSpec = tween(durationMillis = FORWARD_NAV_TRANSITION_DURATION_MS)
    )
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.forwardExitTransition(shell: TabShellState): ExitTransition {
    if (shouldSkipNavAnimation(initialState.destination.route, targetState.destination.route)) {
        return ExitTransition.None
    }
    if (isTabSwitch(shell)) return fadeOut(tween(TAB_SWITCH_FADE_MS))

    return slideOutHorizontally(
        targetOffsetX = { fullWidth -> -fullWidth / 4 },
        animationSpec = tween(durationMillis = FORWARD_NAV_TRANSITION_DURATION_MS)
    )
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.backEnterTransition(): EnterTransition {
    if (shouldSkipNavAnimation(initialState.destination.route, targetState.destination.route)) {
        return EnterTransition.None
    }

    return slideInHorizontally(
        initialOffsetX = { fullWidth -> -fullWidth / 4 },
        animationSpec = tween(durationMillis = BACK_NAV_TRANSITION_DURATION_MS)
    )
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.backExitTransition(): ExitTransition {
    if (shouldSkipNavAnimation(initialState.destination.route, targetState.destination.route)) {
        return ExitTransition.None
    }

    return slideOutHorizontally(
        targetOffsetX = { fullWidth -> fullWidth },
        animationSpec = tween(durationMillis = BACK_NAV_TRANSITION_DURATION_MS)
    )
}

@Composable
fun UmbraNavHost(deepLinkUri: String? = null) {
    val viewModel: AppLaunchViewModel = hiltViewModel()
    val startDestination by viewModel.startDestination.collectAsStateWithLifecycle()
    // Scoped to this composable (not a nav destination) so it's created once and survives
    // navigation between whichever screen triggered a publish and wherever the user goes next —
    // see BroadcastViewModel's doc comment.
    val broadcastViewModel: BroadcastViewModel = hiltViewModel()
    val activeBroadcasts by broadcastViewModel.activeBroadcasts.collectAsStateWithLifecycle()
    val torGateViewModel: TorGateViewModel = hiltViewModel()
    val torState by torGateViewModel.state.collectAsStateWithLifecycle()
    // Same "created once, survives navigation" scoping as broadcastViewModel/torGateViewModel
    // above — hosts the Amber launchers for search/index relay-list decryption so that keeps
    // working regardless of which screen/tab is currently showing, not just while Relay Settings
    // happens to be open. See AppSessionEffects' own doc comment.
    AppSessionEffects()
    val navController = rememberNavController()
    val shell = rememberTabShellState(navController)
    val navigator = rememberAppNavigator(navController, shell)
    val shellViewModel: ShellViewModel = hiltViewModel()
    val shellState by shellViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    var backPressedOnce by remember { mutableStateOf(false) }
    var appInForeground by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentDestination = backStackEntry?.destination
    val currentRoute = currentDestination?.route
    val inShell = currentDestination?.hierarchy?.any { it.route == Screen.Main.route } == true
    val atTabRoot = inShell && UmbraTab.entries.any { it.root.route == currentRoute }
    LaunchedEffect(currentDestination) {
        currentDestination?.let(shell::onDestinationChanged)
    }

    val atRoot = backStackEntry?.destination
        ?.hierarchy
        ?.any {
            it.route == Screen.Feed.route ||
                it.route == Screen.Login.route ||
                it.route == Screen.TorGate.route
        }
        ?: false

    LaunchedEffect(currentRoute, atRoot) {
        if (!atRoot) {
            backPressedOnce = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> appInForeground = true
                Lifecycle.Event.ON_STOP -> appInForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Once the user has reached the feed at least once this process, a later Tor/Orbot blip
    // (a missed liveness probe, Orbot rebuilding circuits, a momentary network drop) must not
    // yank them back through the TorGate splash and blow away their nav stack — the Tor runtime
    // already keeps retrying on its own (see requestOrbotStart's maintenance loop /
    // LIVENESS_CHECK_INTERVAL_MS probe), and FeedViewModel.observeTorRuntimeState already reflects
    // live Tor state in the feed's status dot independent of navigation. This flag scopes the
    // force-navigate-to-TorGate behavior below to the initial bootstrap only.
    // rememberSaveable, not remember: when the OS destroys the Activity while it's backgrounded,
    // returning must not forget we reached the feed — a plain remember would bounce the user
    // through TorGate, which pops the whole back stack and recreates the feed.
    var hasReachedFeedOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(inShell) {
        if (inShell) hasReachedFeedOnce = true
    }

    // Keyed on whether Tor is connected, not on the state itself: the built-in client publishes a
    // new state for every bootstrap percent, and a retry per state change would restart Tor before
    // it could ever finish bootstrapping. Retrying on foreground/route changes is enough.
    val torReady = torState is TorState.Connected
    LaunchedEffect(appInForeground, torReady, currentRoute, startDestination, hasReachedFeedOnce) {
        if (!appInForeground) return@LaunchedEffect
        if (startDestination != Screen.TorGate.route) return@LaunchedEffect
        if (currentRoute == Screen.Login.route) return@LaunchedEffect
        if (hasReachedFeedOnce) return@LaunchedEffect
        // Configuring bridges from the gate: restarting Tor or bouncing back would undo the visit.
        if (currentRoute == Screen.TorSettings.route || currentRoute == Screen.TorCircuits.route) return@LaunchedEffect

        if (torReady) return@LaunchedEffect

        torGateViewModel.retry()

        if (currentRoute != Screen.TorGate.route) {
            navController.navigate(Screen.TorGate.route) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    // NIP-21: consume a pending nostr: deep link (see MainActivity) once bootstrap has landed
    // on the feed — navigating any earlier would race the Tor/login flow's own navigation.
    // Guarded so it only fires once even though currentRoute keeps changing after that.
    // Saveable: the Activity re-reads the link from its intent when recreated (e.g. rotation),
    // and the restored back stack already holds where it led.
    var deepLinkConsumed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(deepLinkUri, currentRoute) {
        if (deepLinkConsumed || deepLinkUri == null) return@LaunchedEffect
        if (currentRoute != Screen.Feed.route) return@LaunchedEffect

        when (val entity = resolveNostrUri(deepLinkUri)) {
            is NostrUriEntity.Profile -> navigator.openProfile(entity.pubkey)
            // deepLinkUri itself, not entity.eventId: a nevent1 deep link's relay hints (NIP-19
            // TLV type 1) are exactly what makes an externally-shared link resolvable at all when
            // the event isn't on any relay we're already connected to — Screen.Thread.forEvent's
            // argument is a generic reference ThreadViewModel.resolveAnchorFromReference parses
            // the same way regardless of form, so passing the bare id here would silently drop
            // them right before the one lookup that could use them.
            is NostrUriEntity.Note -> navigator.openThread(deepLinkUri)
            // The thread screen resolves an naddr reference itself (cache, then relays), so an
            // article or other addressable event opens there instead of the link doing nothing.
            is NostrUriEntity.Address -> navigator.openThread(deepLinkUri)
            null -> Unit
        }
        deepLinkConsumed = true
    }

    BackHandler {
        if (!atRoot) {
            val popped = navController.popBackStack()
            if (popped) return@BackHandler

            val fallbackRoute = when (startDestination) {
                Screen.Login.route,
                Screen.TorGate.route -> startDestination
                else -> Screen.Main.route
            }

            navController.navigate(fallbackRoute) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
            return@BackHandler
        }

        if (backPressedOnce) {
            (context as? android.app.Activity)?.moveTaskToBack(true)
        } else {
            backPressedOnce = true
            Toast.makeText(context, context.getString(R.string.press_back_again_to_exit), Toast.LENGTH_SHORT).show()
            scope.launch {
                delay(2000)
                backPressedOnce = false
            }
        }
    }
    // Declared after the handler above so it wins while the drawer is open.
    BackHandler(enabled = shell.drawerState.isOpen) { shell.closeDrawer() }
    val shellLoginViewModel: LoginViewModel = hiltViewModel()
    val drawerLogout = rememberPrivacyLogout(navigator, shellLoginViewModel, onFinished = shell::closeDrawer)

    // One app-wide instance: the note menu's "Read later" state and the Read later screen share it.
    val readLaterViewModel: ReadLaterViewModel = hiltViewModel()
    val savedReadLaterIds by readLaterViewModel.savedIds.collectAsStateWithLifecycle()
    val readLaterActions = remember(savedReadLaterIds) {
        ReadLaterActions(isSaved = { it in savedReadLaterIds }, toggle = readLaterViewModel::toggle)
    }
    val bookmarksViewModel: BookmarksViewModel = hiltViewModel()
    val bookmarkList by bookmarksViewModel.bookmarks.collectAsStateWithLifecycle()
    val bookmarkActions = remember(bookmarkList) {
        if (bookmarksViewModel.canBookmark) {
            BookmarkActions(
                isBookmarked = bookmarksViewModel::isBookmarked,
                toggle = bookmarksViewModel::toggle,
                addToList = bookmarksViewModel::openPicker
            )
        } else {
            null
        }
    }
    val bookmarkPickerTarget by bookmarksViewModel.pickerTarget.collectAsStateWithLifecycle()
    bookmarkPickerTarget?.let { target ->
        val choices by bookmarksViewModel.pickerChoices.collectAsStateWithLifecycle()
        AddToListSheet(
            choices = choices,
            emptyMessage = stringResource(R.string.bookmark_sets_none),
            onToggle = { identifier -> bookmarksViewModel.toggleInSet(target, identifier) },
            onCreate = { title -> bookmarksViewModel.createSet(title, initial = target) },
            onDismiss = bookmarksViewModel::closePicker
        )
    }
    // One app-wide instance too: the profile's "Add to list" and the People lists screen share it.
    val followSetsViewModel: FollowSetsViewModel = hiltViewModel()
    val peopleListTarget by followSetsViewModel.pickerTarget.collectAsStateWithLifecycle()
    peopleListTarget?.let { target ->
        val choices by followSetsViewModel.pickerChoices.collectAsStateWithLifecycle()
        AddToListSheet(
            choices = choices,
            emptyMessage = stringResource(R.string.follow_sets_none_picker),
            onToggle = { identifier -> followSetsViewModel.togglePerson(target, identifier) },
            onCreate = { title -> followSetsViewModel.createSet(title, initial = target) },
            onDismiss = followSetsViewModel::closePicker
        )
    }
    // One app-wide instance: every note menu's follow, mute-thread and report, and the profile's report.
    val moderationViewModel: ModerationViewModel = hiltViewModel()
    val followedPubkeys by moderationViewModel.followedPubkeys.collectAsStateWithLifecycle()
    val canModerate by moderationViewModel.canModerate.collectAsStateWithLifecycle()
    val veilNsfw by moderationViewModel.veilNsfw.collectAsStateWithLifecycle()
    val moderationActions = remember(followedPubkeys, canModerate) {
        if (canModerate) {
            ModerationActions(
                isFollowing = { it.lowercase() in followedPubkeys },
                toggleFollow = moderationViewModel::toggleFollow,
                muteThread = moderationViewModel::muteThread,
                report = moderationViewModel::openReport
            )
        } else {
            null
        }
    }
    val reportTarget by moderationViewModel.reportTarget.collectAsStateWithLifecycle()
    reportTarget?.let { target ->
        ReportSheet(target = target, onSend = moderationViewModel::submitReport, onDismiss = moderationViewModel::closeReport)
    }
    val moderationContext = LocalContext.current
    LaunchedEffect(moderationViewModel) {
        moderationViewModel.messages.collect { message ->
            Toast.makeText(moderationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
    // The single collector of the user's NIP-30 emoji catalog (see LocalCustomEmojiGroups): one
    // ViewModel instance feeds the composer and the reaction picker through the local.
    val customEmojiCatalogViewModel: CustomEmojiCatalogViewModel = hiltViewModel()
    val customEmojiGroups by customEmojiCatalogViewModel.groups.collectAsStateWithLifecycle()
    // One app-wide instance: what the user already liked, reposted or zapped fills every note's chips.
    val ownEngagementViewModel: OwnEngagementViewModel = hiltViewModel()
    val ownEngagement by ownEngagementViewModel.ownEngagement.collectAsStateWithLifecycle()
    ZapHost {
    EngagersHost(onOpenProfile = navigator::openProfile) {
    CompositionLocalProvider(
        LocalOwnEngagement provides ownEngagement,
        LocalCustomEmojiGroups provides customEmojiGroups,
        LocalBookmarks provides bookmarkActions,
        LocalPeopleLists provides if (followSetsViewModel.canEdit) followSetsViewModel::openPicker else null,
        LocalHashtagNavigator provides navigator::openHashtag,
        LocalReadLater provides readLaterActions,
        LocalModeration provides moderationActions,
        LocalVeilNsfw provides veilNsfw,
        LocalTabReselections provides shell.reselections
    ) {
    UmbraShell(
        shell = shell,
        shellState = shellState,
        userRepository = shellViewModel.userRepository,
        showBottomBar = inShell && currentRoute != Screen.Composer.route && currentRoute != Screen.EditProfile.route,
        showComposeFab = atTabRoot,
        drawerEnabled = atTabRoot,
        onCompose = navigator::compose,
        onDrawerProfile = { navigator.openTab(UmbraTab.Profile); shell.closeDrawer() },
        onDrawerPeopleLists = { navigator.openFollowSets(); shell.closeDrawer() },
        onDrawerHashtags = { navigator.openFollowedHashtags(); shell.closeDrawer() },
        onDrawerDrafts = { navigator.openDrafts(); shell.closeDrawer() },
        onDrawerReadLater = { navigator.openReadLater(); shell.closeDrawer() },
        onDrawerRelays = { navigator.openRelays(); shell.closeDrawer() },
        onDrawerFilters = { navigator.openFeedFilters(); shell.closeDrawer() },
        onDrawerSettings = { navigator.openSettings(); shell.closeDrawer() },
        onDrawerLogout = drawerLogout
    ) {
    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = { forwardEnterTransition(shell) },
        exitTransition = { forwardExitTransition(shell) },
        popEnterTransition = { backEnterTransition() },
        popExitTransition = { backExitTransition() }
    ) {
        composable(Screen.Login.route) {
            val loginViewModel: LoginViewModel = hiltViewModel()
            LoginScreen(navigator = navigator, viewModel = loginViewModel)
        }
        composable(Screen.TorGate.route) {
            val torGateViewModel: TorGateViewModel = hiltViewModel()
            TorGateScreen(
                onTorReady = {
                    navController.navigate(Screen.Main.route) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onOpenSettings = { navController.navigate(Screen.TorSettings.route) },
                viewModel = torGateViewModel
            )
        }
        composable(Screen.TorSettings.route) {
            val torSettingsViewModel: TorSettingsViewModel = hiltViewModel()
            TorSettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenCircuits = { navController.navigate(Screen.TorCircuits.route) },
                viewModel = torSettingsViewModel
            )
        }
        composable(Screen.TorCircuits.route) {
            val torCircuitsViewModel: TorCircuitsViewModel = hiltViewModel()
            TorCircuitsScreen(onBack = { navController.popBackStack() }, viewModel = torCircuitsViewModel)
        }
        navigation(startDestination = Screen.HomeTab.route, route = Screen.Main.route) {
        navigation(startDestination = Screen.Feed.route, route = Screen.HomeTab.route) {
            composable(Screen.Feed.route) {
                val feedViewModel: FeedViewModel = hiltViewModel()
                val loginViewModel: LoginViewModel = hiltViewModel()
                FeedScreen(navigator = navigator, viewModel = feedViewModel, loginViewModel = loginViewModel)
            }
        }
        navigation(startDestination = Screen.Search.route, route = Screen.SearchTab.route) {
            composable(Screen.Search.route) {
                val searchViewModel: SearchViewModel = hiltViewModel()
                SearchScreen(navigator = navigator, viewModel = searchViewModel)
            }
        }
        navigation(startDestination = Screen.Notifications.route, route = Screen.NotificationsTab.route) {
            composable(Screen.Notifications.route) {
                val notificationsViewModel: NotificationsViewModel = hiltViewModel()
                NotificationsScreen(
                    viewModel = notificationsViewModel,
                    onNavigateBack = null,
                    onOpenThread = { navigator.openThread(it) },
                    onOpenProfile = { navigator.openProfile(it) }
                )
            }
        }
        navigation(startDestination = Screen.Bookmarks.route, route = Screen.BookmarksTab.route) {
            composable(Screen.Bookmarks.route) {
                BookmarksScreen(
                    viewModel = bookmarksViewModel,
                    onNavigateBack = null,
                    onOpenThread = { navigator.openThread(it) },
                    onOpenProfile = { navigator.openProfile(it) }
                )
            }
        }
        navigation(startDestination = Screen.OwnProfile.route, route = Screen.ProfileTab.route) {
            composable(Screen.OwnProfile.route) {
                val profileViewModel: ProfileViewModel = hiltViewModel()
                ProfileScreen(navigator = navigator, viewModel = profileViewModel, onBack = null)
            }
        }
        composable(Screen.Thread.route) {
            val threadViewModel: ThreadViewModel = hiltViewModel()
            ThreadScreen(onBack = { navigator.back() }, navigator = navigator, viewModel = threadViewModel)
        }
        composable(Screen.Hashtag.route) {
            val hashtagViewModel: HashtagViewModel = hiltViewModel()
            HashtagScreen(
                viewModel = hashtagViewModel,
                onNavigateBack = { navigator.back() },
                onOpenThread = { navigator.openThread(it) },
                onOpenProfile = { navigator.openProfile(it) },
                onReply = { navigator.reply(it.id) },
                onQuote = { navigator.quote(it.id) }
            )
        }
        composable(Screen.RelayFeed.route) {
            RelayFeedScreen(
                viewModel = hiltViewModel<RelayFeedViewModel>(),
                favoritesViewModel = hiltViewModel<FavoriteRelaysViewModel>(),
                blockedViewModel = hiltViewModel<BlockedRelaysViewModel>(),
                onNavigateBack = { navigator.back() },
                onOpenThread = { navigator.openThread(it) },
                onOpenProfile = { navigator.openProfile(it) },
                onReply = { navigator.reply(it.id) },
                onQuote = { navigator.quote(it.id) }
            )
        }
        composable(Screen.FollowSets.route) {
            FollowSetsScreen(
                viewModel = followSetsViewModel,
                onNavigateBack = { navigator.back() },
                onOpenProfile = { navigator.openProfile(it) }
            )
        }
        composable(Screen.FollowedHashtags.route) {
            FollowedHashtagsScreen(
                viewModel = hiltViewModel<FollowedHashtagsViewModel>(),
                onNavigateBack = { navigator.back() },
                onOpenHashtag = { navigator.openHashtag(it) }
            )
        }
        composable(Screen.Drafts.route) {
            DraftsScreen(
                viewModel = hiltViewModel<DraftsViewModel>(),
                onNavigateBack = { navigator.back() },
                onOpenDraft = { navigator.openDraft(it) },
                onAddPrivateRelay = { navigator.openRelays() }
            )
        }
        composable(Screen.MuteList.route) {
            MuteListScreen(
                viewModel = hiltViewModel<MuteListViewModel>(),
                onNavigateBack = { navigator.back() },
                onOpenProfile = { navigator.openProfile(it) },
                onOpenThread = { navigator.openThread(it) }
            )
        }
        composable(Screen.EmojiPacks.route) {
            EmojiPacksScreen(
                viewModel = hiltViewModel<EmojiPacksViewModel>(),
                onNavigateBack = { navigator.back() }
            )
        }
        composable(Screen.ReadLater.route) {
            ReadLaterScreen(
                viewModel = readLaterViewModel,
                onNavigateBack = { navigator.back() },
                onOpenThread = { navigator.openThread(it) },
                onOpenProfile = { navigator.openProfile(it) }
            )
        }
        composable(Screen.NetworkUsage.route) {
            val networkUsageViewModel: NetworkUsageViewModel = hiltViewModel()
            NetworkUsageScreen(viewModel = networkUsageViewModel, onNavigateBack = { navigator.back() })
        }
        composable(Screen.Settings.route) {
            val loginViewModel: LoginViewModel = hiltViewModel()
            SettingsScreen(navigator = navigator, loginViewModel = loginViewModel)
        }
        // RelayConfig/RelayDetails/ActiveSubscriptions nested under one graph so they share a
        // single RelayConfigViewModel (scoped to this graph's own back-stack entry, via
        // hiltViewModel(relayGraphEntry) below) instead of each navigate() minting a fresh
        // screen-scoped instance. A fresh instance meant every hop between these three screens
        // re-ran RelayConfigViewModel's init{} from scratch — re-collecting relays/relayRequests/
        // relayIssues/connectedRelayUrls and delivering each one's full current snapshot
        // instantly (see observeRelayRequests()'s "deliver first snapshot immediately" behavior),
        // which in turn forced RelayConfigScreen's remember{} blocks (relayBuckets,
        // relayConnectionStates, telemetrySnapshot, groupByPurpose) to redo their full O(relays ×
        // issues) computation synchronously during that screen's very first composition. That's
        // what made opening any of these three screens feel laggy even after relayRequests/
        // relayIssues emission-throttling fixes landed — those reduced update *frequency* once a
        // screen was already open, not the fixed cost paid on every single navigation into one.
        // Sharing the instance means that cost is paid once per visit to the relay section
        // (entering from Settings), not once per hop between its three screens.
        navigation(startDestination = Screen.RelayConfig.route, route = Screen.RelayGraph.route) {
            composable(Screen.RelayConfig.route) { backStackEntry ->
                val relayGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.RelayGraph.route) }
                val relayConfigViewModel: RelayConfigViewModel = hiltViewModel(relayGraphEntry)
                RelayConfigScreen(navigator = navigator, viewModel = relayConfigViewModel)
            }
            composable(Screen.RelayDetails.route) { backStackEntry ->
                val relayId = backStackEntry.arguments?.getString("relayId")
                if (relayId != null) {
                    val relayGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.RelayGraph.route) }
                    val relayConfigViewModel: RelayConfigViewModel = hiltViewModel(relayGraphEntry)
                    RelayDetailsScreen(
                        navigator = navigator,
                        relayId = relayId,
                        viewModel = relayConfigViewModel,
                        favoritesViewModel = hiltViewModel<FavoriteRelaysViewModel>(),
                        blockedViewModel = hiltViewModel<BlockedRelaysViewModel>()
                    )
                }
            }
            composable(Screen.ActiveSubscriptions.route) { backStackEntry ->
                val relayGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.RelayGraph.route) }
                val relayConfigViewModel: RelayConfigViewModel = hiltViewModel(relayGraphEntry)
                ActiveSubscriptionsScreen(navigator = navigator, viewModel = relayConfigViewModel)
            }
            composable(Screen.RelayManagement.route) { backStackEntry ->
                val relayId = backStackEntry.arguments?.getString("relayId")
                if (relayId != null) {
                    val relayGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.RelayGraph.route) }
                    val relayConfigViewModel: RelayConfigViewModel = hiltViewModel(relayGraphEntry)
                    val relayState by relayConfigViewModel.state.collectAsStateWithLifecycle()
                    // The relay list has settled by the time the user reaches the Manage-relay
                    // row, so firstOrNull resolves immediately; nothing renders before then.
                    val relayUrl = relayState.relays.firstOrNull { it.id == relayId }?.url
                    if (relayUrl != null) {
                        RelayManagementScreen(
                            navigator = navigator,
                            relayUrl = relayUrl,
                            viewModel = hiltViewModel()
                        )
                    }
                }
            }
        }
        navigation(startDestination = Screen.FeedConfig.route, route = Screen.FeedConfigGraph.route) {
            composable(Screen.FeedConfig.route) { backStackEntry ->
                val feedConfigGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.FeedConfigGraph.route) }
                val feedConfigViewModel: FeedConfigViewModel = hiltViewModel(feedConfigGraphEntry)
                FeedConfigScreen(navigator = navigator, viewModel = feedConfigViewModel)
            }
            composable(Screen.FeedFilterEdit.route) { backStackEntry ->
                val feedConfigGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.FeedConfigGraph.route) }
                val feedConfigViewModel: FeedConfigViewModel = hiltViewModel(feedConfigGraphEntry)
                FeedFilterEditScreen(navigator = navigator, viewModel = feedConfigViewModel)
            }
        }
        composable(Screen.BlossomServers.route) {
            val blossomServersViewModel: BlossomServersViewModel = hiltViewModel()
            BlossomServersScreen(
                onNavigateBack = { navigator.back() },
                viewModel = blossomServersViewModel
            )
        }
        composable(Screen.DeveloperOptions.route) {
            val developerOptionsViewModel: DeveloperOptionsViewModel = hiltViewModel()
            DeveloperOptionsScreen(
                onNavigateBack = { navigator.back() },
                viewModel = developerOptionsViewModel
            )
        }
        composable(Screen.Appearance.route) {
            val appearanceViewModel: AppearanceViewModel = hiltViewModel()
            AppearanceScreen(
                onNavigateBack = { navigator.back() },
                viewModel = appearanceViewModel
            )
        }
        composable(Screen.AppResourceUsage.route) {
            val appResourceUsageViewModel: AppResourceUsageViewModel = hiltViewModel()
            AppResourceUsageScreen(
                onNavigateBack = { navigator.back() },
                viewModel = appResourceUsageViewModel
            )
        }
        composable(Screen.DbInspector.route) {
            val dbInspectorViewModel: DbInspectorViewModel = hiltViewModel()
            DbInspectorScreen(
                onNavigateBack = { navigator.back() },
                viewModel = dbInspectorViewModel
            )
        }
        composable(Screen.Profile.route) {
            val profileViewModel: ProfileViewModel = hiltViewModel()
            ProfileScreen(navigator = navigator, viewModel = profileViewModel)
        }
        composable(Screen.EditProfile.route) {
            val editProfileViewModel: EditProfileViewModel = hiltViewModel()
            EditProfileScreen(
                onNavigateBack = { navigator.back() },
                viewModel = editProfileViewModel
            )
        }
        composable(
            Screen.Composer.route,
            arguments = listOf(
                navArgument("replyTo") { type = NavType.StringType; nullable = true },
                navArgument("quote") { type = NavType.StringType; nullable = true },
                navArgument("draft") { type = NavType.StringType; nullable = true }
            )
        ) {
            val composerViewModel: ComposerViewModel = hiltViewModel()
            ComposerScreen(
                onNavigateBack = { navigator.back() },
                onManageEmojiPacks = navigator::openEmojiPacks,
                viewModel = composerViewModel
            )
        }
        }
    }
    BroadcastBanner(
        broadcasts = activeBroadcasts,
        onRetryFailed = broadcastViewModel::retryFailedRelays,
        onDismiss = broadcastViewModel::dismiss,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    )
    }
    }
    }
    }
    }
}
