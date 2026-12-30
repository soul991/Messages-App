package com.messages.app.ui.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.messages.designsystem.rememberGlassState
import com.messages.designsystem.glassSource
import androidx.activity.compose.BackHandler
import com.messages.app.MainActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.zIndex
import androidx.compose.material3.Surface
import com.messages.app.ui.common.DateSkeletons
import com.messages.designsystem.DockItem
import com.messages.designsystem.BottomDock
import com.messages.designsystem.LocalDarkTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.MarkChatRead
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import com.messages.designsystem.groupCard
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import com.messages.designsystem.GlassTopBar
import com.messages.designsystem.LiquidGlassActionDivider
import com.messages.designsystem.LiquidGlassActionGroup
import com.messages.designsystem.LiquidGlassActionRow
import com.messages.designsystem.LiquidGlassIconButton
import com.messages.designsystem.LiquidGlassSheetDialog
import com.messages.designsystem.LiquidGlassSurface
import com.messages.designsystem.liquidGlassRimBrush
import com.messages.designsystem.liquidGlassSheenBrush
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.messages.app.ui.common.AppDateFormat
import com.messages.app.ui.common.ContactAvatar
import com.messages.app.ui.common.ListRender
import com.messages.app.ui.common.ListSkeleton
import com.messages.app.ui.common.LoadFailedState
import com.messages.app.ui.common.LoadState
import com.messages.app.ui.common.listRender
import com.messages.app.ui.common.rememberLoadingGrace
import com.messages.app.ui.common.sharedThreadAvatar
import com.messages.app.ui.common.sharedThreadName
import com.messages.app.ui.common.valueOrNull
import com.messages.app.ui.search.SearchHighlight
import com.messages.core.db.ConversationEntity
import com.messages.designsystem.DockIcons
import com.messages.designsystem.Haptics
import com.messages.designsystem.JumpToTopButton
import com.messages.designsystem.Motion
import com.messages.designsystem.categoryPalette
import com.messages.designsystem.SwipeIcons
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ripple
import androidx.compose.ui.text.TextStyle
import com.messages.core.util.FriendlySenderNames
import com.messages.designsystem.DesignTokens
import com.messages.designsystem.InterFontFamily
import com.messages.designsystem.dockActivePill
import com.messages.designsystem.dockBackground
import com.messages.designsystem.dockBorder
import com.messages.designsystem.greenText
import com.messages.designsystem.hairline
import com.messages.designsystem.selectedRow
import com.messages.designsystem.textMuted
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import com.messages.app.ui.common.showTransient
import com.messages.app.ui.common.AppTransientSnackbarHost
import com.messages.app.R

internal fun inboxBottomPadding(dock: Dp, compose: Dp): Dp = dock + 10.dp + compose + 16.dp

private val ROW_HEIGHT = 82.dp
private val ROW_AVATAR = 52.dp
private val ROW_GAP = 12.dp

private val SEARCH_LABELS = listOf(
    "OTP" to R.string.home_label_otp,
    "BANK" to R.string.home_label_bank,
    "DELIVERY" to R.string.home_label_delivery,
    "TRAVEL" to R.string.home_label_travel,
    "BILL" to R.string.home_label_bill,
)

/** Ignore small scroll jitter, hide on downward movement and show on upward movement. */
internal fun calculateDockVisibility(
    currentlyVisible: Boolean = true,
    deltaY: Float = 0f,
    isTop: Boolean = false,
): Boolean = when {
    isTop -> true
    deltaY <= -8f -> false
    deltaY >= 8f -> true
    else -> currentlyVisible
}

internal class DockScrollAccumulator {
    private var pending = 0f

    fun update(visible: Boolean, delta: Float, isTop: Boolean): Boolean {
        if ((pending > 0f && delta < 0f) || (pending < 0f && delta > 0f)) pending = 0f
        pending += delta
        val result = calculateDockVisibility(visible, pending, isTop)
        if (kotlin.math.abs(pending) >= 8f || isTop) pending = 0f
        return result
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    isDefaultSmsApp: Boolean,
    canReadSms: Boolean,
    onRequestReadSms: () -> Unit,
    initialFolder: String?,
    onFolderConsumed: () -> Unit = {},
    onRequestDefault: () -> Unit,
    onOpenThread: (Long) -> Unit,
    onOpenContact: (Long) -> Unit = {},
    /** Open a chat at a specific matched message with terms highlighted (§8.5.3). */
    onOpenSearchResult: (threadId: Long, messageId: Long, terms: List<String>) -> Unit,
    onCompose: () -> Unit,
    onSettings: () -> Unit,
    onDashboard: () -> Unit,
    onOpenStarred: () -> Unit = {},
    onOpenArchived: () -> Unit = {},
    onOpenOutbox: () -> Unit = {},
    /** Secret space: fired by the 3s press-and-hold on the "Messages" title. */
    onSecretEntry: () -> Unit = {},
    roleRequestFailed: Boolean = false,
    onOpenAppSettings: () -> Unit = {},
    onOpenDefaultApps: () -> Unit = {},
    vm: HomeViewModel = viewModel(),
) {
    LaunchedEffect(initialFolder) {
        if (initialFolder != null) {
            vm.setFolder(initialFolder)
            onFolderConsumed()
        }
    }

    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    // V2-36. Snackbars are raised from onSwipeAction and from onClick lambdas —
    // neither is a composable scope — so their copy is resolved here.
    val undoLabel = stringResource(R.string.action_undo)
    val archivedMessage = stringResource(R.string.home_archived_snackbar)
    val trashedMessage = stringResource(R.string.home_trashed_snackbar)
    val markedReadMessage = stringResource(R.string.home_folder_marked_read)
    // Counted, so it is a plural rather than an "s" glued on — and the count is
    // only known inside the click handler, hence a resolver instead of a value.
    val resources = LocalContext.current.resources
    val hostContext = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    // Cache permission/app-ops state above FolderPane so tab switches never run Binder IPC or
    // SharedPreferences reads on the first frame of a folder switch (BUG-27).
    val isRestrictedSettings = remember(roleRequestFailed, hostContext) {
        roleRequestFailed || MainActivity.isRestrictedSettingsActive(hostContext)
    }
    val settingsPrefs = remember(hostContext) {
        hostContext.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
    }
    var contactsGranted by remember(hostContext) {
        mutableStateOf(
            hostContext.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    var contactsBannerDismissed by remember(settingsPrefs) {
        mutableStateOf(settingsPrefs.getBoolean("contacts_banner_dismissed", false))
    }
    val trashedCount = { n: Int ->
        resources.getQuantityString(R.plurals.home_trashed_count_snackbar, n, n)
    }
    val folder by vm.folder.collectAsStateWithLifecycle()
    var searchActive by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val typing by vm.typing.collectAsStateWithLifecycle()
    val chips by vm.chips.collectAsStateWithLifecycle()
    val labelFilter by vm.labelFilter.collectAsStateWithLifecycle()
    val searchState by vm.searchState.collectAsStateWithLifecycle()
    val selectedThreads by vm.selectedThreads.collectAsStateWithLifecycle()
    val outboxWaiting by vm.outboxCount.collectAsStateWithLifecycle()
    val selectionActive = selectedThreads.isNotEmpty()
    var showHomeMenu by remember { mutableStateOf(false) }
    var moreSheetConv by remember { mutableStateOf<ConversationEntity?>(null) }

    // Hoist per-folder listState to maintain independent scroll positions across tabs
    val inboxListState = rememberLazyListState()
    val promotionsListState = rememberLazyListState()
    val spamListState = rememberLazyListState()
    val reviewListState = rememberLazyListState()
    val blockedListState = rememberLazyListState()
    val fallbackListState = rememberLazyListState()

    val folderListStates = remember(
        inboxListState,
        promotionsListState,
        spamListState,
        reviewListState,
        blockedListState,
    ) {
        mapOf(
            "INBOX" to inboxListState,
            "TRANSACTIONS" to inboxListState, // mapped to inbox for safe migration
            "PROMOTIONS" to promotionsListState,
            "SPAM" to spamListState,
            "REVIEW" to reviewListState,
            "BLOCKED" to blockedListState,
        )
    }
    val listStateFor: (String) -> LazyListState = { folderKey ->
        folderListStates[folderKey] ?: fallbackListState
    }

    var ready by remember { mutableStateOf(false) }
    fun exitSearch() {
        ready = false
        searchActive = false
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    val searchFocusRequester = remember { FocusRequester() }
    val transition = remember { Animatable(0f).apply { updateBounds(0f, 1f) } }
    LaunchedEffect(searchActive) {
        if (!searchActive && transition.value == 0f) return@LaunchedEffect
        ready = false
        transition.animateTo(if (searchActive) 1f else 0f, Motion.screenSpring())
        if (searchActive) {
            ready = true
            // Wait for the enabled editor to be attached. Reversal cancels this effect.
            androidx.compose.runtime.withFrameNanos { }
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        } else {
            vm.clearSearch()
        }
    }
    val searchProgress = remember(transition) { { transition.value } }
    val searchVisible by remember { derivedStateOf { transition.value > 0f } }
    BackHandler(enabled = !searchActive && !selectionActive && folder != "INBOX") {
        com.messages.app.ui.navigation.NavigationBackPolicy.handleHomeBack(
            searchActive = searchActive,
            selectionActive = selectionActive,
            currentFolder = folder,
            onResetFolderToInbox = { vm.setFolder("INBOX") },
        )
    }
    BackHandler(enabled = searchActive) {
        com.messages.app.ui.navigation.NavigationBackPolicy.handleHomeBack(
            searchActive = searchActive,
            selectionActive = selectionActive,
            currentFolder = folder,
            onExitSearch = { exitSearch() },
        )
    }
    BackHandler(enabled = selectionActive) {
        com.messages.app.ui.navigation.NavigationBackPolicy.handleHomeBack(
            searchActive = searchActive,
            selectionActive = selectionActive,
            currentFolder = folder,
            onClearSelection = { vm.clearSelection() },
        )
    }

    val currentFolderListState = listStateFor(folder)
    val density = androidx.compose.ui.platform.LocalDensity.current
    var dockVisible by remember { mutableStateOf(true) }
    LaunchedEffect(currentFolderListState) {
        dockVisible = true
        snapshotFlow {
            currentFolderListState.firstVisibleItemIndex == 0 &&
                currentFolderListState.firstVisibleItemScrollOffset == 0
        }.collect { atTop -> if (atTop) dockVisible = true }
    }
    val dockScrollConnection = remember(currentFolderListState, searchActive, selectionActive, density) {
        object : NestedScrollConnection {
            val accumulator = DockScrollAccumulator()
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (searchActive || selectionActive) return Offset.Zero
                val delta = consumed.y / density.density
                if (delta == 0f) return Offset.Zero
                val atTop = currentFolderListState.firstVisibleItemIndex == 0 &&
                    currentFolderListState.firstVisibleItemScrollOffset == 0
                dockVisible = accumulator.update(dockVisible, delta, atTop)
                return Offset.Zero
            }
        }
    }
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The dock can wrap for large text. Only an actual height change affects list padding.
    var dockHeight by remember(navInset, density) { mutableStateOf(78.dp + navInset) }
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    // Keep Codex Figma height (~52dp on 360x800, 56dp on 390x844), wrap tightly horizontally.
    val fabTargetH = remember(config, density.density) {
        val (fullWPx, fullHPx) = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val b = view.context.getSystemService(android.view.WindowManager::class.java)
                ?.currentWindowMetrics?.bounds
            if (b != null && b.width() > 0 && b.height() > 0) b.width() to b.height()
            else view.resources.displayMetrics.widthPixels to view.resources.displayMetrics.heightPixels
        } else {
            view.resources.displayMetrics.widthPixels to view.resources.displayMetrics.heightPixels
        }
        val fullW = fullWPx / density.density
        val fullH = fullHPx / density.density
        val targetArea = fullW * fullH * (210f * 56f / (390f * 844f))
        kotlin.math.sqrt(targetArea / 3.75f).coerceIn(48f, 56f).dp
    }
    // Short windows need the list and permission actions above the dock at large font scales.
    val shortWindow = config.screenHeightDp < 420 && config.screenWidthDp >= 460
    val aboveDock = dockHeight // BottomDock already includes 10.dp vertical padding above its surface.
    val listBottom = if (shortWindow) dockHeight + 8.dp else inboxBottomPadding(dockHeight, fabTargetH)


    // Swipe actions (§8.2) with undo snackbars for the destructive ones.
    val onSwipeAction: (String, ConversationEntity) -> Unit = { action, conv ->
        Haptics.tick(view)
        when (action) {
            SwipeActions.ARCHIVE -> {
                vm.archive(conv.threadId)
                scope.launch {
                    val r = snackbarHostState.showTransient(
                        archivedMessage, actionLabel = undoLabel, withDismissAction = true,
                    )
                    if (r == SnackbarResult.ActionPerformed) vm.unarchive(conv.threadId)
                }
            }
            SwipeActions.PIN -> vm.togglePin(conv.threadId, !conv.pinned)
            // Read swipe is a toggle (Phase 4 item 13): unread → read,
            // read → marked unread (Google Messages behavior).
            SwipeActions.READ ->
                if (conv.unreadCount > 0) vm.markThreadRead(conv.threadId)
                else vm.markThreadUnread(conv.threadId)
            SwipeActions.MUTE -> vm.toggleMute(conv.threadId, !conv.muted)
        }
    }

    val inboxUnreadFlow = remember(vm) { vm.folderUnread("INBOX") }
    val promoUnreadFlow = remember(vm) { vm.folderUnread("PROMOTIONS") }
    val spamUnreadFlow = remember(vm) { vm.folderUnread("SPAM") }
    val reviewUnreadFlow = remember(vm) { vm.folderUnread("REVIEW") }

    val inboxUnread by inboxUnreadFlow.collectAsStateWithLifecycle()
    val promoUnread by promoUnreadFlow.collectAsStateWithLifecycle()
    val spamUnread by spamUnreadFlow.collectAsStateWithLifecycle()
    val reviewUnread by reviewUnreadFlow.collectAsStateWithLifecycle()

    val dockItems = remember(inboxUnread, promoUnread, spamUnread, reviewUnread) {
        listOf(
            DockItem(
                key = "INBOX",
                title = resources.getString(R.string.category_personal),
                outlinedIcon = DockIcons.Personal,
                filledIcon = DockIcons.Personal,
                unreadCount = inboxUnread,
                unreadDescription = resources.getQuantityString(R.plurals.home_unread_count, inboxUnread, inboxUnread),
                category = "INBOX",
            ),
            DockItem(
                key = "PROMOTIONS",
                title = resources.getString(R.string.category_promotional),
                outlinedIcon = DockIcons.Promotional,
                filledIcon = DockIcons.Promotional,
                unreadCount = promoUnread,
                unreadDescription = resources.getQuantityString(R.plurals.home_unread_count, promoUnread, promoUnread),
                category = "PROMOTIONS",
            ),
            DockItem(
                key = "SPAM",
                title = resources.getString(R.string.category_spam),
                outlinedIcon = DockIcons.Spam,
                filledIcon = DockIcons.Spam,
                unreadCount = spamUnread,
                unreadDescription = resources.getQuantityString(R.plurals.home_unread_count, spamUnread, spamUnread),
                category = "SPAM",
            ),
            DockItem(
                key = "REVIEW",
                title = resources.getString(R.string.category_review),
                outlinedIcon = DockIcons.Review,
                filledIcon = DockIcons.Review,
                unreadCount = reviewUnread,
                unreadDescription = resources.getQuantityString(R.plurals.home_unread_count, reviewUnread, reviewUnread),
                category = "REVIEW",
            ),
        )
    }

    val hazeState = rememberGlassState()

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {},
            topBar = {
                GlassTopBar(
                    isDark = LocalDarkTheme.current,
                    hazeState = hazeState,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .collapseForSearch(searchProgress, searchActive)
                                .height(maxOf(56.dp, with(density) { 40.sp.toDp() })),
                        ) {
                            AnimatedContent(
                                targetState = selectionActive,
                                transitionSpec = {
                                    fadeIn(Motion.effectsDefault()) togetherWith fadeOut(Motion.effectsFast())
                                },
                                label = "home-topbar-mode",
                                modifier = Modifier.fillMaxSize(),
                            ) { isSelecting ->
                                if (isSelecting) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            IconButton(onClick = { vm.clearSelection() }) {
                                                Icon(
                                                    Icons.Filled.Close,
                                                    contentDescription = stringResource(R.string.home_clear_selection),
                                                    tint = MaterialTheme.colorScheme.onBackground,
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                pluralStringResource(
                                                    R.plurals.home_selected_count,
                                                    selectedThreads.size, selectedThreads.size,
                                                ),
                                                style = TextStyle(
                                                    fontFamily = InterFontFamily,
                                                    fontSize = 18.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = MaterialTheme.colorScheme.onBackground,
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            IconButton(onClick = {
                                                vm.markThreadsRead(selectedThreads)
                                                vm.clearSelection()
                                            }) {
                                                Icon(Icons.Filled.Drafts, contentDescription = stringResource(R.string.home_mark_read))
                                            }
                                            IconButton(onClick = {
                                                vm.markThreadsUnread(selectedThreads)
                                                vm.clearSelection()
                                            }) {
                                                Icon(Icons.Filled.MarkEmailUnread, contentDescription = stringResource(R.string.home_mark_unread))
                                            }
                                            IconButton(onClick = {
                                                vm.archiveThreads(selectedThreads)
                                                vm.clearSelection()
                                            }) {
                                                Icon(Icons.Filled.Archive, contentDescription = stringResource(R.string.home_archive))
                                            }
                                            IconButton(onClick = {
                                                val ids = selectedThreads
                                                val at = vm.trashThreads(ids)
                                                vm.clearSelection()
                                                scope.launch {
                                                    val r = snackbarHostState.showTransient(
                                                        trashedCount(ids.size),
                                                        actionLabel = undoLabel, withDismissAction = true,
                                                    )
                                                    if (r == SnackbarResult.ActionPerformed) {
                                                        vm.undoTrashThreads(ids)
                                                    }
                                                }
                                            }) {
                                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                                            }
                                        }
                                    }
                                } else if (folder == "BLOCKED") {
                                    // Blocked Header: Back button to return to Inbox + "Blocked" title + Shield & More options
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 8.dp, end = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            com.messages.app.ui.common.ScreenBackButton({ vm.setFolder("INBOX") })
                                            Text(
                                                text = stringResource(R.string.category_blocked),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = TextStyle(
                                                    fontFamily = InterFontFamily,
                                                    fontSize = 26.sp,
                                                    fontWeight = FontWeight(700),
                                                    letterSpacing = (-0.5).sp,
                                                ),
                                                color = MaterialTheme.colorScheme.onBackground,
                                            )
                                        }

                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val shieldTint = if (isDefaultSmsApp) MaterialTheme.colorScheme.greenText else MaterialTheme.colorScheme.textMuted
                                            LiquidGlassIconButton(onClick = onDashboard) {
                                                Icon(
                                                    imageVector = if (isDefaultSmsApp) DockIcons.Shield else DockIcons.ShieldOff,
                                                    contentDescription = stringResource(R.string.home_protection_dashboard),
                                                    tint = shieldTint,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                            LiquidGlassIconButton(onClick = { showHomeMenu = true }) {
                                                Icon(
                                                    Icons.Filled.MoreVert,
                                                    contentDescription = stringResource(R.string.action_more_options),
                                                    tint = MaterialTheme.colorScheme.onBackground,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    // Standard Header: "Messages" 30sp/700, Shield icon button, More options
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 16.dp, end = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val haptics = androidx.compose.ui.hapticfeedback.HapticFeedbackType
                                        val hapticFeedback = androidx.compose.ui.platform.LocalHapticFeedback.current
                                        val context = androidx.compose.ui.platform.LocalContext.current
                                        val accessibleEntry = remember {
                                            com.messages.app.ui.secret.SecretEntryAccess.enabled(context)
                                        }
                                        val entryLabel = stringResource(
                                            com.messages.app.ui.secret.SecretEntryAccess.ACTION_LABEL,
                                        )

                                        Text(
                                            text = stringResource(R.string.app_name),
                                            style = TextStyle(
                                                fontFamily = InterFontFamily,
                                                fontSize = 30.sp,
                                                fontWeight = FontWeight(700),
                                                letterSpacing = (-0.5).sp,
                                            ),
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f, fill = false)
                                                .heightIn(min = 48.dp)
                                                .pointerInput(Unit) {
                                                    awaitEachGesture {
                                                        awaitFirstDown(requireUnconsumed = false)
                                                        val held = try {
                                                            withTimeout(1_500) {
                                                                waitForUpOrCancellation()
                                                                false
                                                            }
                                                        } catch (_: PointerEventTimeoutCancellationException) {
                                                            true
                                                        }
                                                        if (held) {
                                                            Haptics.longPress(view)
                                                            onSecretEntry()
                                                        }
                                                    }
                                                }
                                                .then(
                                                    if (!accessibleEntry) Modifier else Modifier.semantics {
                                                        onLongClick(label = entryLabel) {
                                                            onSecretEntry(); true
                                                        }
                                                        customActions = listOf(
                                                            CustomAccessibilityAction(entryLabel) {
                                                                onSecretEntry(); true
                                                            },
                                                        )
                                                    },
                                                ),
                                        )

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (shortWindow) {
                                                LiquidGlassIconButton(onClick = { searchActive = true }) {
                                                    Icon(Icons.Filled.Search, stringResource(R.string.home_search_placeholder))
                                                }
                                                LiquidGlassIconButton(onClick = onCompose) {
                                                    Icon(DockIcons.NewMessage, stringResource(R.string.home_new_message))
                                                }
                                            }
                                            ProtectionStatus(
                                                isDefaultSmsApp = isDefaultSmsApp,
                                                reviewUnread = reviewUnread,
                                                onClick = onDashboard,
                                            )
                                            LiquidGlassIconButton(onClick = { showHomeMenu = true }) {
                                                Icon(
                                                    Icons.Filled.MoreVert,
                                                    contentDescription = stringResource(R.string.action_more_options),
                                                    tint = MaterialTheme.colorScheme.onBackground,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!shortWindow || searchActive || searchVisible) InboxSearchField(
                            active = searchActive,
                            editable = ready && searchActive,
                            progress = searchProgress,
                            enabled = !selectionActive,
                            value = typing,
                            hasChips = chips.isNotEmpty(),
                            focusRequester = searchFocusRequester,
                            onOpen = { searchActive = true },
                            onClose = { exitSearch() },
                            onValueChange = vm::setTyping,
                            onClear = { if (typing.isNotEmpty()) vm.setTyping("") else vm.clearSearch() },
                        )
                    }
                }
            },
        ) { padding ->
            // One source for both panes, even while reversing or switching folders.
            Box(Modifier.fillMaxSize().glassSource(hazeState).nestedScroll(dockScrollConnection)) {
                // Keep list slots mounted during Search. Park inactive content outside hit testing.
                Column(
                    Modifier.paneVisibility({ 1f - searchProgress() }, !searchActive)
                        .padding(padding),
                ) {
                    if (!selectionActive && folder != "BLOCKED" &&
                        (!canReadSms || !isDefaultSmsApp || (!contactsGranted && !contactsBannerDismissed))
                    ) {
                        val screen = config.screenHeightDp.dp
                        val showContactsBanner = !contactsGranted && !contactsBannerDismissed
                        val banners = listOf(!canReadSms, !isDefaultSmsApp, showContactsBanner).count { it }
                        // A fixed percentage floor can put the last action behind a two-row dock.
                        // Keep the entire scroll viewport above the measured dock and compose button.
                        val listSpace = if (shortWindow && canReadSms) 76.dp else 0.dp
                        val available = screen - padding.calculateTopPadding() - listBottom - listSpace
                        val headerLimit = minOf(
                            available.coerceAtLeast(64.dp),
                            screen * when (banners) {
                                3 -> 0.72f
                                2 -> 0.55f
                                else -> 0.40f
                            },
                        )
                        Column(
                            Modifier.heightIn(max = headerLimit)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (!canReadSms) {
                                ReadSmsBanner(onRequestReadSms, onOpenAppSettings)
                            }
                            if (!isDefaultSmsApp) {
                                DefaultSmsInfoCard(onRequestDefault, isRestrictedSettings, onOpenAppSettings, onOpenDefaultApps)
                            }
                            ContactsPermissionBanner(
                                granted = contactsGranted,
                                dismissed = contactsBannerDismissed,
                                onGranted = { contactsGranted = true },
                                onDismiss = {
                                    contactsBannerDismissed = true
                                    settingsPrefs.edit().putBoolean("contacts_banner_dismissed", true).apply()
                                },
                            )
                        }
                    }
                    FolderPane(
                        vm = vm,
                        folder = folder,
                        searchActive = searchActive,
                        listStateFor = listStateFor,
                        onOpenThread = onOpenThread,
                        onSwipeAction = onSwipeAction,
                        onMoreAction = { conv ->
                            Haptics.tick(view)
                            moreSheetConv = conv
                        },
                        contentPadding = PaddingValues(bottom = listBottom),
                    )
                }
                if (searchActive || searchVisible) {
                    Box(Modifier.paneVisibility(searchProgress, searchActive).imePadding()) {
                        SearchPane(
                            vm = vm,
                            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = navInset + 16.dp),
                            chips = chips,
                            typing = typing,
                            labelFilter = labelFilter,
                            state = searchState,
                            onOpenResult = { msg ->
                                vm.recordSearchUse()
                                onOpenSearchResult(msg.threadId, msg.id, searchState.activeKeywords)
                            },
                            onOpenThread = { threadId ->
                                vm.recordSearchUse()
                                onOpenThread(threadId)
                            },
                            onRemoveSavedSearch = { terms ->
                                val removed = vm.removeSavedSearch(terms)
                                if (removed != null) {
                                    scope.launch {
                                        val result = snackbarHostState.showTransient(
                                            resources.getString(R.string.home_search_entry_removed),
                                            actionLabel = undoLabel,
                                            withDismissAction = true,
                                        )
                                        if (result == SnackbarResult.ActionPerformed && !vm.restoreSavedSearch(removed)) {
                                            snackbarHostState.showTransient(resources.getString(R.string.home_search_restore_unavailable))
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        HomeJumpToTopButton(
            listState = currentFolderListState,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = aboveDock),
            visible = !searchActive && !selectionActive,
            contentDescription = stringResource(R.string.home_back_to_top),
        )

        AnimatedVisibility(
            visible = !searchActive && !selectionActive && !shortWindow,
            enter = scaleIn(Motion.butterSpring()),
            exit = scaleOut(Motion.butterSpring()),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(start = 76.dp, end = 20.dp, bottom = aboveDock),
        ) {
            val fabInteractionSource = remember { MutableInteractionSource() }
            val fabPressed by fabInteractionSource.collectIsPressedAsState()
            val fabExpanded = dockVisible && density.fontScale < 1.5f && config.screenWidthDp >= 306
            val composeLabel = stringResource(R.string.home_new_message)
            val fabScaleState = animateFloatAsState(
                targetValue = if (fabPressed) 0.92f else 1f,
                animationSpec = Motion.butterSpring(),
                label = "fab-scale",
            )
            Box(
                modifier = Modifier
                    .height(fabTargetH)
                    .widthIn(min = fabTargetH)
                    .graphicsLayer {
                        val s = fabScaleState.value
                        scaleX = s
                        scaleY = s
                    }
                    .shadow(elevation = 3.dp, shape = CircleShape)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .semantics { contentDescription = composeLabel }
                    .clickable(
                        interactionSource = fabInteractionSource,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onCompose,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier.padding(horizontal = if (fabExpanded) 13.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(DockIcons.NewMessage, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onPrimary)
                    if (fabExpanded) {
                        Text(
                            composeLabel,
                            modifier = Modifier.padding(start = 6.dp).clearAndSetSemantics {},
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Floating Undo / Transient Message Banner
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .then(
                    if (searchActive || selectionActive) {
                        Modifier
                            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                            .padding(bottom = 12.dp)
                    } else {
                        Modifier.padding(bottom = listBottom)
                    },
                )
                .zIndex(5f),
        ) {
            AppTransientSnackbarHost(
                hostState = snackbarHostState,
            )
        }

        AnimatedVisibility(
            visible = folder != "BLOCKED" && !searchActive && !selectionActive && dockVisible,
            enter = slideInVertically(Motion.butterSpring()) { it },
            exit = slideOutVertically(Motion.butterSpring()) { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            BottomDock(
                modifier = Modifier.onSizeChanged {
                    val measured = with(density) { it.height.toDp() }
                    if (it.height > 0 && measured != dockHeight) dockHeight = measured
                },
                items = dockItems,
                selectedKey = folder,
                onItemSelected = { key ->
                    // BottomDock emits Haptics.tick once per tab change on both tap and scrub.
                    vm.setFolder(key)
                },
                hazeState = hazeState,
            )
        }

        // Liquid Glass Home overflow menu sheet
        if (showHomeMenu) {
            LiquidGlassSheetDialog(
                onDismissRequest = { showHomeMenu = false },
            ) {
                LiquidGlassActionGroup {
                    LiquidGlassActionRow(
                        icon = Icons.Filled.Settings,
                        label = stringResource(R.string.settings_title),
                        onClick = { showHomeMenu = false; onSettings() },
                    )
                    LiquidGlassActionDivider()
                    LiquidGlassActionRow(
                        icon = Icons.Filled.Drafts,
                        label = if (outboxWaiting > 0) {
                            stringResource(R.string.outbox_title_count, outboxWaiting)
                        } else {
                            stringResource(R.string.outbox_title)
                        },
                        onClick = { showHomeMenu = false; onOpenOutbox() },
                    )
                    LiquidGlassActionDivider()
                    LiquidGlassActionRow(
                        icon = Icons.Outlined.Archive,
                        label = stringResource(R.string.archived_title),
                        onClick = { showHomeMenu = false; onOpenArchived() },
                    )
                    LiquidGlassActionDivider()
                    LiquidGlassActionRow(
                        icon = Icons.Outlined.StarOutline,
                        label = stringResource(R.string.home_starred_messages),
                        onClick = { showHomeMenu = false; onOpenStarred() },
                    )
                    if (folder != "BLOCKED") {
                        LiquidGlassActionDivider()
                        LiquidGlassActionRow(
                            icon = Icons.Outlined.Block,
                            label = stringResource(R.string.category_blocked),
                            onClick = {
                                showHomeMenu = false
                                vm.setFolder("BLOCKED")
                            },
                        )
                    }
                }
                LiquidGlassActionGroup {
                    LiquidGlassActionRow(
                        icon = Icons.Outlined.MarkChatRead,
                        label = stringResource(R.string.home_mark_all_as_read),
                        onClick = {
                            showHomeMenu = false
                            vm.markFolderRead(folder)
                            scope.launch {
                                snackbarHostState.showTransient(markedReadMessage)
                            }
                        },
                    )
                }
            }
        }

        // Mac WhatsApp Liquid Glass conversation "More" action sheet
        moreSheetConv?.let { conv ->
            val displayName = remember(conv.contactName, conv.address) {
                conv.contactName?.takeIf { it.isNotBlank() } ?: FriendlySenderNames.format(conv.address)
            }
            val blockedSnackbarText = stringResource(R.string.home_blocked_snackbar, displayName)
            LiquidGlassSheetDialog(
                onDismissRequest = { moreSheetConv = null },
                header = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ContactAvatar(
                            name = displayName,
                            category = conv.category,
                            size = 44.dp,
                            photoUri = com.messages.app.ui.common.rememberContactPhoto(conv.address.ifBlank { null }),
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = com.messages.app.ui.common.displayMessageText(displayName),
                            style = TextStyle(
                                fontFamily = InterFontFamily,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
            ) {
                LiquidGlassActionGroup {
                    LiquidGlassActionRow(
                        icon = if (conv.muted) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff,
                        label = stringResource(if (conv.muted) R.string.home_unmute else R.string.home_mute),
                        onClick = {
                            moreSheetConv = null
                            Haptics.tick(view)
                            vm.toggleMute(conv.threadId, !conv.muted)
                        },
                    )
                    LiquidGlassActionDivider()
                    LiquidGlassActionRow(
                        icon = Icons.Outlined.Info,
                        label = stringResource(R.string.home_contact_info),
                        onClick = {
                            moreSheetConv = null
                            onOpenContact(conv.threadId)
                        },
                    )
                    LiquidGlassActionDivider()
                    LiquidGlassActionRow(
                        icon = if (conv.unreadCount > 0) Icons.Outlined.MarkChatRead else Icons.Outlined.MarkChatUnread,
                        label = stringResource(if (conv.unreadCount > 0) R.string.home_mark_read else R.string.home_mark_unread),
                        onClick = {
                            moreSheetConv = null
                            Haptics.tick(view)
                            if (conv.unreadCount > 0) vm.markThreadRead(conv.threadId)
                            else vm.markThreadUnread(conv.threadId)
                        },
                    )
                    LiquidGlassActionDivider()
                    LiquidGlassActionRow(
                        icon = Icons.Outlined.PushPin,
                        label = stringResource(if (conv.pinned) R.string.home_unpin else R.string.home_pin),
                        onClick = {
                            moreSheetConv = null
                            Haptics.tick(view)
                            vm.togglePin(conv.threadId, !conv.pinned)
                        },
                    )
                }
                val canBlock = conv.category != "BLOCKED" && conv.address.isNotBlank() && !conv.address.contains(';')
                LiquidGlassActionGroup {
                    if (canBlock) {
                        LiquidGlassActionRow(
                            icon = Icons.Outlined.Block,
                            label = stringResource(R.string.home_block_sender, displayName),
                            destructive = true,
                            onClick = {
                                moreSheetConv = null
                                Haptics.tick(view)
                                vm.blockSender(conv.address, conv.threadId)
                                scope.launch {
                                    snackbarHostState.showTransient(blockedSnackbarText)
                                }
                            },
                        )
                        LiquidGlassActionDivider()
                    }
                    LiquidGlassActionRow(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(R.string.home_delete_chat),
                        destructive = true,
                        onClick = {
                            moreSheetConv = null
                            Haptics.tick(view)
                            val trashedAfter = System.currentTimeMillis()
                            vm.trashThread(conv.threadId)
                            scope.launch {
                                val r = snackbarHostState.showTransient(
                                    trashedMessage,
                                    actionLabel = undoLabel,
                                    withDismissAction = true,
                                )
                                if (r == SnackbarResult.ActionPerformed) {
                                    vm.undoTrashThread(conv.threadId, trashedAfter)
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Conversation list, with a directional animated switch (§9). Flat list without section headers or card containers. */
@Composable
private fun FolderPane(
    vm: HomeViewModel,
    folder: String,
    searchActive: Boolean,
    onOpenThread: (Long) -> Unit,
    onSwipeAction: (String, ConversationEntity) -> Unit,
    onMoreAction: (ConversationEntity) -> Unit,
    listStateFor: (String) -> LazyListState,
    contentPadding: PaddingValues,
) {
    val drafts by com.messages.app.ui.common.DraftStore.drafts.collectAsStateWithLifecycle()
    val selectedThreads by vm.selectedThreads.collectAsStateWithLifecycle()
    val selectionActive = selectedThreads.isNotEmpty()
    val rowView = LocalView.current
    var openSwipeThreadId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(folder, selectionActive, searchActive) {
        if (openSwipeThreadId != null) {
            openSwipeThreadId = null
        }
    }

    val layers = remember { mutableMapOf(folder to FolderLayer(true)) }
    val mounted = remember { mutableStateListOf(folder) }
    var previous by remember { mutableStateOf(folder) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(folder) {
        if (folder !in mounted) mounted.add(folder)
        if (previous == folder) return@LaunchedEffect
        val from = previous
        previous = folder
        val direction = folderDirection(from, folder, rtl)
        val moves = layers.mapNotNull { (target, layer) ->
            layer.move(target == folder, direction)
        }
        val distance = kotlin.math.abs(folderIndex(folder) - folderIndex(from))
        animate(0f, 1f, animationSpec = Motion.dockPillTween(distance.toFloat())) { fraction, _ ->
            moves.forEach { it(fraction) }
        }
        // Blocked is a menu destination, never part of the permanent dock set.
        mounted.removeAll { it != folder && it !in DOCK_FOLDERS }
    }

    // Yield to the first frame, then precompose one folder at a time while idle.
    val currentList = listStateFor(folder)
    LaunchedEffect(folder, searchActive, selectionActive, currentList) {
        if (searchActive || selectionActive || folder !in DOCK_FOLDERS) return@LaunchedEffect
        snapshotFlow { currentList.isScrollInProgress || openSwipeThreadId != null }.collectLatest { busy ->
            if (!busy) {
                for (target in DOCK_FOLDERS) {
                    if (target in mounted) continue
                    // Don't stack list composition on a slow startup or navigation frame.
                    // Taps can always mount the requested folder immediately.
                    var last = withFrameNanos { it }
                    var smoothFrames = 0
                    for (frame in 1..12) {
                        val now = withFrameNanos { it }
                        smoothFrames = if (now - last < 25_000_000L) smoothFrames + 1 else 0
                        last = now
                        if (smoothFrames == 3) break
                    }
                    mounted.add(target)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        (mounted + folder).distinct().forEach { targetFolder ->
            val layer = layers.getOrPut(targetFolder) { FolderLayer(false) }
            key(targetFolder) {
                val folderListState = listStateFor(targetFolder)
                val active = folderIsInteractive(targetFolder, folder, searchActive)
                LaunchedEffect(active, folderListState) {
                    if (!active) {
                        if (folderListState.isScrollInProgress) folderListState.stopScroll()
                        return@LaunchedEffect
                    }
                    snapshotFlow { folderListState.isScrollInProgress }.collect { scrolling ->
                        if (scrolling) openSwipeThreadId = null
                    }
                }
                Box(Modifier.folderLayer(layer, active)) {
                    val loadState by remember(vm, targetFolder) {
                        vm.conversationsFor(targetFolder)
                    }.collectAsStateWithLifecycle()
                    val pastGrace = rememberLoadingGrace(loadState is LoadState.Loading)
                    val render = listRender(loadState, pastGrace)
                    val conversations = loadState.valueOrNull.orEmpty()
                    LazyColumn(
                        state = folderListState,
                        modifier = Modifier.fillMaxSize().then(
                            if (active) Modifier.testTag("home_conversation_list") else Modifier,
                        ),
                        contentPadding = contentPadding,
                    ) {
                        if (render != ListRender.CONTENT) {
                            item(key = "state", contentType = "state") {
                                Box(Modifier.fillParentMaxSize()) {
                                    when (render) {
                                        ListRender.LOADING -> ListSkeleton(stringResource(R.string.home_loading_conversations))
                                        ListRender.FAILED -> LoadFailedState(
                                            headline = stringResource(R.string.home_load_failed),
                                            reason = (loadState as? LoadState.Failed)?.reason,
                                            onRetry = vm::retry,
                                        )
                                        ListRender.EMPTY -> EmptyFolderState(targetFolder)
                                        else -> Unit
                                    }
                                }
                            }
                        }
                        items(
                            items = conversations,
                            key = { it.threadId },
                            contentType = { "conversation" },
                        ) { conv ->
                            SwipeableConversationRow(
                                conv = conv,
                                draft = drafts[conv.threadId],
                                isSwipedOpen = openSwipeThreadId == conv.threadId,
                                onSwipeOpenChange = { open ->
                                    if (open && vm.folder.value == targetFolder) openSwipeThreadId = conv.threadId
                                    else if (openSwipeThreadId == conv.threadId) openSwipeThreadId = null
                                },
                                onAction = onSwipeAction,
                                onMore = { onMoreAction(conv) },
                                accessibilityActionsEnabled = !selectionActive,
                                onClick = {
                                    if (openSwipeThreadId != null) {
                                        openSwipeThreadId = null
                                    } else if (targetFolder == vm.folder.value) {
                                        if (selectionActive) vm.toggleSelected(conv.threadId)
                                        else onOpenThread(conv.threadId)
                                    }
                                },
                                selectionActive = selectionActive,
                                selected = conv.threadId in selectedThreads,
                                onLongClick = {
                                    if (targetFolder == vm.folder.value) {
                                        openSwipeThreadId = null
                                        Haptics.longPress(rowView)
                                        vm.toggleSelected(conv.threadId)
                                    }
                                },
                                canCommitSwipe = { targetFolder == vm.folder.value && !folderListState.isScrollInProgress },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The shield reports the real unread review count without promising protection. */
@Composable
private fun ProtectionStatus(isDefaultSmsApp: Boolean, reviewUnread: Int, onClick: () -> Unit) {
    val dashboard = stringResource(R.string.home_protection_dashboard)
    val review = stringResource(R.string.category_review)
    val unread = pluralStringResource(R.plurals.home_unread_count, reviewUnread, reviewUnread)
    Row(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            if (isDefaultSmsApp) DockIcons.Shield else DockIcons.ShieldOff,
            if (reviewUnread > 0) "$dashboard, $review, $unread" else dashboard,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
        if (reviewUnread > 0) {
            Text(
                if (reviewUnread > 99) "99+" else reviewUnread.toString(),
                Modifier.padding(start = 4.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Pinned Conversations Carousel (iMessage-inspired horizontal glass avatar bar) */
@Composable
private fun PinnedConversationsRow(
    pinnedList: List<ConversationEntity>,
    onOpenThread: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (pinnedList.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.PushPin,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.home_pinned_section),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 1.2.sp,
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp),
        ) {
            items(pinnedList, key = { it.threadId }) { conv ->
                val unread = conv.unreadCount > 0
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(66.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onOpenThread(conv.threadId) }
                        .padding(vertical = 4.dp),
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (unread) 2.dp else 1.dp,
                                    color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            val pinnedName = conv.contactName?.takeIf { it.isNotBlank() } ?: FriendlySenderNames.format(conv.address)
                            ContactAvatar(
                                name = pinnedName,
                                category = conv.category,
                                size = 52.dp,
                                modifier = Modifier.sharedThreadAvatar(conv.threadId),
                                photoUri = if (conv.locked) null
                                else com.messages.app.ui.common.rememberContactPhoto(conv.address),
                            )
                        }
                        if (unread) {
                            Box(
                                modifier = Modifier
                                    .size(13.dp)
                                    .clip(CircleShape)
                                    .background(if (LocalDarkTheme.current) DesignTokens.Dark.Green else DesignTokens.Light.FocusAccent)
                                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    val pinnedShortName = conv.contactName?.takeIf { it.isNotBlank() }?.split(" ")?.firstOrNull() ?: FriendlySenderNames.format(conv.address)
                    Text(
                        text = pinnedShortName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun Modifier.searchCascadeEntrance(
    key: Any,
    index: Int,
    alreadyAnimatedKeys: MutableSet<Any>,
    isScrolling: Boolean,
): Modifier {
    if (!Motion.animationsEnabled()) return this

    // An item animates ONLY if its key is not in the set AND its index < 8 AND the list is not scrolling;
    // add the key to the set on first composition. Items outside those conditions render at full alpha with no delay.
    val shouldAnimate = remember(key) {
        val inSet = alreadyAnimatedKeys.contains(key)
        alreadyAnimatedKeys.add(key)
        !inSet && index < 8 && !isScrolling
    }
    if (!shouldAnimate) return this

    val delayMs = (index * 35L).coerceAtLeast(0L)
    var visible by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
        visible = true
    }
    val animProgress = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = Motion.screenSpring(),
        label = "search-cascade-$index",
    )
    return this.graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        val p = animProgress.value
        translationY = (1f - p) * 12.dp.toPx()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchPane(
    vm: HomeViewModel,
    contentPadding: PaddingValues,
    chips: List<String>,
    typing: String,
    labelFilter: String?,
    state: HomeViewModel.SearchState,
    onOpenResult: (com.messages.core.db.MessageEntity) -> Unit,
    onOpenThread: (Long) -> Unit,
    onRemoveSavedSearch: (List<String>) -> Unit,
) {
    var confirmClearHistory by remember { mutableStateOf(false) }
    val queryKey = listOf(chips, typing, labelFilter, state.activeKeywords)
    val alreadyAnimatedKeys = remember(queryKey) { mutableSetOf<Any>() }
    val searchListState = rememberLazyListState()
    LaunchedEffect(queryKey) { searchListState.scrollToItem(0) }
    val isScrolling = searchListState.isScrollInProgress

    val hasQuery = state.activeKeywords.isNotEmpty()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = searchListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        ) {
            item(key = "filters") {
                Column(Modifier.fillMaxWidth()) {
                    // Committed keyword chips — unlimited, each removable (§8.5.2).
                    if (chips.isNotEmpty()) {
                        FlowRow(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            chips.forEach { chip ->
                                InputChip(
                                    selected = true,
                                    onClick = { vm.removeChip(chip) },
                                    label = { Text(chip) },
                                    colors = androidx.compose.material3.InputChipDefaults.inputChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    border = null,
                                    trailingIcon = {
                                        Icon(
                                            Icons.Filled.Close, contentDescription = stringResource(R.string.home_remove_chip, chip),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }

                    // Label filter chips (OTP / Bank / Delivery / Travel / Bill) + suggestions.
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        itemsIndexed(SEARCH_LABELS) { index, (key, labelRes) ->
                            FilterChip(
                                selected = labelFilter == key,
                                onClick = { vm.setLabelFilter(if (labelFilter == key) null else key) },
                                label = { Text(stringResource(labelRes)) },
                                colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = labelFilter == key,
                                    borderColor = Color.Transparent,
                                    selectedBorderColor = Color.Transparent,
                                ),
                                modifier = Modifier.searchCascadeEntrance(
                                    key = "label-$key",
                                    index = index,
                                    alreadyAnimatedKeys = alreadyAnimatedKeys,
                                    isScrolling = false,
                                ),
                            )
                        }
                    }

                    // Suggested chips extracted from the current result set (§8.5.2).
                    if (state.suggestedChips.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                        ) {
                            items(state.suggestedChips) { suggestion ->
                                AssistChip(
                                    onClick = { vm.addChip(suggestion) },
                                    label = { Text(suggestion) },
                                    colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    border = null,
                                )
                            }
                        }
                    }

                    if (!hasQuery) {
                        // Below the 3-char threshold: recent searches instead of results (§8.5.1).
                        val saved by vm.savedSearches.collectAsStateWithLifecycle()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            if (typing.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.home_search_min_length),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            if (saved.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.home_recent_searches),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    androidx.compose.material3.TextButton(
                                        onClick = { confirmClearHistory = true },
                                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(R.string.home_search_clear_all))
                                    }
                                }
                                saved.forEach { combo ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                                .clickable(role = Role.Button) { vm.applySavedSearch(combo) },
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(12.dp))
                                            Text(combo.joinToString("  "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                        IconButton(
                                            onClick = { onRemoveSavedSearch(combo) },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(R.string.home_search_remove_entry, combo.joinToString(" ")),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        return@Column
                    }

                    if (state.isLoading || state.failed) {
                        Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                stringResource(if (state.isLoading) R.string.home_search_loading else R.string.home_search_failed),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (state.failed) {
                                androidx.compose.material3.TextButton(
                                    onClick = vm::retrySearch,
                                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                                ) { Text(stringResource(R.string.action_retry)) }
                            }
                        }
                        return@Column
                    }
                    if (state.results.isEmpty() && state.conversationMatches.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text(
                                stringResource(R.string.home_search_no_match),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        return@Column
                    }
                }
            }
            if (!hasQuery) return@LazyColumn
            val (filtered, normal) = state.results.partition {
                it.message.category == "SPAM" || it.message.category == "BLOCKED"
            }
            // §8.5.3: conversations whose contact name / number matches ("mom").
            if (state.conversationMatches.isNotEmpty()) {
                item {
                    SearchSectionHeader(stringResource(R.string.home_search_section_conversations))
                }
                itemsIndexed(state.conversationMatches, key = { _, it -> "conv-${it.threadId}" }) { index, conv ->
                    val rowKey = "conv-${conv.threadId}"
                    Box(Modifier.searchCascadeEntrance(rowKey, index, alreadyAnimatedKeys, isScrolling)) {
                        ConversationMatchRow(conv, state.activeKeywords) { onOpenThread(conv.threadId) }
                    }
                }
                if (state.results.isNotEmpty()) {
                    item { SearchSectionHeader(stringResource(R.string.home_search_section_messages)) }
                }
            }
            itemsIndexed(normal, key = { _, it -> it.message.id }) { index, row ->
                val rowKey = "msg-${row.message.id}"
                Box(Modifier.searchCascadeEntrance(rowKey, index, alreadyAnimatedKeys, isScrolling)) {
                    SearchResultRow(row, state.activeKeywords, onOpenResult)
                }
            }
            if (filtered.isNotEmpty()) {
                item { SearchSectionHeader(stringResource(R.string.home_search_section_spam)) }
                itemsIndexed(filtered, key = { _, it -> it.message.id }) { index, row ->
                    val rowKey = "spam-${row.message.id}"
                    Box(Modifier.searchCascadeEntrance(rowKey, index, alreadyAnimatedKeys, isScrolling)) {
                        SearchResultRow(row, state.activeKeywords, onOpenResult)
                    }
                }
            }
        }
        if (confirmClearHistory) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmClearHistory = false },
                title = { Text(stringResource(R.string.home_search_clear_confirm_title)) },
                text = { Text(stringResource(R.string.home_search_clear_confirm_body)) },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        onClick = { vm.clearSearchHistory(); confirmClearHistory = false },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    ) { Text(stringResource(R.string.home_search_clear_all)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(
                        onClick = { confirmClearHistory = false },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    ) { Text(stringResource(R.string.action_cancel)) }
                },
            )
        }
        HomeJumpToTopButton(
            listState = searchListState,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 16.dp, bottom = 24.dp),
            contentDescription = stringResource(R.string.home_back_to_top),
        )
    }
}

@Composable
private fun SearchSectionHeader(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { heading() },
    )
}

/** A conversation whose contact name / number matched a keyword (§8.5.3). */
@Composable
private fun ConversationMatchRow(
    conv: ConversationEntity,
    keywords: List<String>,
    onClick: () -> Unit,
) {
    val highlight = SpanStyle(
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.Bold,
        background = MaterialTheme.colorScheme.primaryContainer,
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val displayName = conv.contactName?.takeIf { it.isNotBlank() } ?: FriendlySenderNames.format(conv.address)
        ContactAvatar(
            displayName, conv.category,
            modifier = Modifier.sharedThreadAvatar(conv.threadId),
            photoUri = com.messages.app.ui.common.rememberContactPhoto(conv.address),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                SearchHighlight.annotate(displayName, keywords, highlight),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    conv.lastMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (conv.muted || conv.pinned) {
                    Spacer(Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (conv.muted) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsOff,
                                contentDescription = stringResource(R.string.home_muted),
                                tint = MaterialTheme.colorScheme.textMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        if (conv.pinned) {
                            Icon(
                                imageVector = SwipeIcons.PinFilled,
                                contentDescription = stringResource(R.string.home_pinned),
                                tint = MaterialTheme.colorScheme.textMuted,
                                modifier = Modifier
                                    .size(16.dp)
                                    .rotate(45f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    row: HomeViewModel.SearchRowUi,
    keywords: List<String>,
    onOpen: (com.messages.core.db.MessageEntity) -> Unit,
) {
    val msg = row.message
    val highlight = SpanStyle(
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.Bold,
        background = MaterialTheme.colorScheme.primaryContainer,
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpen(msg) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(
            row.displayName ?: msg.address, msg.category,
            photoUri = com.messages.app.ui.common.rememberContactPhoto(msg.address),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    SearchHighlight.annotate(row.displayName ?: msg.address, keywords, highlight),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    formatTime(msg.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Snippet windowed around the first match, all terms highlighted (§8.5.3).
            Text(
                SearchHighlight.annotate(
                    SearchHighlight.snippet(msg.body, keywords),
                    keywords, highlight,
                ),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (keywords.size > 1) {
                Text(
                    pluralStringResource(
                        R.plurals.home_match_count,
                        keywords.size, row.matchCount, keywords.size,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Contextual READ_CONTACTS request: a dismissible "Show contact names" card.
 * Grant → contact names refresh immediately; denial keeps the card (tap
 * again re-requests); permanent denial routes to the app-settings page.
 */
@Composable
private fun ContactsPermissionBanner(
    granted: Boolean,
    dismissed: Boolean,
    onGranted: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (granted || dismissed) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? android.app.Activity
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { ok ->
        if (ok) {
            onGranted()
            com.messages.core.contacts.ContactSync.ensureObserver(context)
            com.messages.core.contacts.ContactSync.refreshOnForeground(context)
        } else if (activity != null &&
            !activity.shouldShowRequestPermissionRationale(android.Manifest.permission.READ_CONTACTS)
        ) {
            // "Don't ask again" — the system dialog will never show; take the
            // user to the app-settings page instead.
            runCatching {
                context.startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", context.packageName, null),
                    )
                )
            }
        }
    }
    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_contacts_prompt_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.home_contacts_prompt_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                androidx.compose.material3.TextButton(
                    onClick = { launcher.launch(android.Manifest.permission.READ_CONTACTS) },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) { Text(stringResource(R.string.home_contacts_allow)) }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_dismiss))
            }
        }
    }
}

@Composable
private fun ReadSmsBanner(request: () -> Unit, openSettings: () -> Unit) {
    val activity = LocalContext.current as? android.app.Activity
    var requested by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("home_sms_permission"),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.home_read_sms_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.home_read_sms_body), style = MaterialTheme.typography.bodySmall)
            androidx.compose.material3.TextButton(
                onClick = {
                    if (requested && activity?.shouldShowRequestPermissionRationale(android.Manifest.permission.READ_SMS) == false) {
                        openSettings()
                    } else {
                        requested = true
                        request()
                    }
                },
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text(stringResource(R.string.home_read_sms_action)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DefaultSmsInfoCard(
    onRequestDefault: () -> Unit,
    isRestricted: Boolean = false,
    onOpenAppSettings: () -> Unit = {},
    onOpenDefaultApps: () -> Unit = {},
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.groupCard,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.home_default_sms_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.home_default_sms_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (isRestricted) {
                    androidx.compose.material3.TextButton(
                        onClick = onOpenAppSettings,
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Text(stringResource(R.string.action_open_app_settings))
                    }
                    androidx.compose.material3.TextButton(
                        onClick = onOpenDefaultApps,
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Text(stringResource(R.string.action_open_default_apps))
                    }
                }
                Button(onClick = onRequestDefault) {
                    Text(
                        if (isRestricted) stringResource(R.string.restricted_settings_retry)
                        else stringResource(R.string.home_default_sms_action),
                    )
                }
            }
        }
    }
}

/**
 * Mac WhatsApp Liquid Glass dual-side swipe-to-reveal row.
 *
 * - Swipe right (start→end) reveals two rounded floating action cards: Unread/Read (emerald) + Pin/Unpin (smoked glass).
 * - Swipe left (end→start) reveals two rounded floating action cards: More (smoked glass) + Archive (emerald).
 * - Horizontal-axis-locked drags ([SwipeGesturePolicy]) keep vertical scrolling crisp and accidental swipes impossible.
 * - Snaps open cleanly so the user taps the exact card they want (no accidental delete on swipe).
 */
@Composable
private fun SwipeableConversationRow(
    conv: ConversationEntity,
    draft: String?,
    isSwipedOpen: Boolean,
    onSwipeOpenChange: (Boolean) -> Unit,
    onAction: (String, ConversationEntity) -> Unit,
    onMore: () -> Unit,
    accessibilityActionsEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: com.messages.protection.SenderBadges.Badge? = null,
    onBadgeTap: (com.messages.protection.SenderBadges.Badge) -> Unit = {},
    selectionActive: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    canCommitSwipe: () -> Boolean = { true },
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rowHeight = maxOf(ROW_HEIGHT, with(density) { 45.sp.toDp() } + 22.dp)
    if (selectionActive) {
        Box(modifier = modifier.fillMaxWidth().height(rowHeight)) {
            ConversationRow(
                conv = conv,
                draft = draft,
                onClick = onClick,
                badge = badge,
                onBadgeTap = onBadgeTap,
                selected = selected,
                onLongClick = onLongClick,
                onAction = { action -> onAction(action, conv) },
                onMore = onMore,
                accessibilityActionsEnabled = accessibilityActionsEnabled,
            )
        }
        return
    }

    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val revealWidthDp = 168.dp
    val revealWidthPx = with(density) { revealWidthDp.toPx() }
    val maxPullPx = revealWidthPx * 1.15f

    // Synchronous live drag state + spring settle Animatable: zero per-pixel recomposition or coroutine churn at 120Hz.
    val dragOffset = remember(conv.threadId) { mutableFloatStateOf(0f) }
    val settleAnim = remember(conv.threadId) { Animatable(0f) }
    var settleJob by remember(conv.threadId) { mutableStateOf<Job?>(null) }

    fun currentOffsetPx(): Float = dragOffset.floatValue + settleAnim.value

    fun settleTo(target: Float) {
        val from = currentOffsetPx()
        settleJob?.cancel()
        settleJob = scope.launch {
            settleAnim.snapTo(from)
            dragOffset.floatValue = 0f
            if (from != target) {
                settleAnim.animateTo(target, Motion.butterSpring())
            }
        }
    }

    val latestIsSwipedOpen by rememberUpdatedState(isSwipedOpen)
    val latestOnSwipeOpenChange by rememberUpdatedState(onSwipeOpenChange)
    val latestCanCommitSwipe by rememberUpdatedState(canCommitSwipe)

    DisposableEffect(conv.threadId) {
        onDispose {
            if (latestIsSwipedOpen) {
                latestOnSwipeOpenChange(false)
            }
        }
    }

    LaunchedEffect(isSwipedOpen) {
        if (!isSwipedOpen && currentOffsetPx() != 0f) {
            settleTo(0f)
        }
    }

    fun closeRow(after: (() -> Unit)? = null) {
        latestOnSwipeOpenChange(false)
        settleTo(0f)
        after?.invoke()
    }

    val startSideRevealed by remember(conv.threadId, isRtl) {
        derivedStateOf {
            val tx = dragOffset.floatValue + settleAnim.value
            if (isRtl) tx < -1f else tx > 1f
        }
    }
    val endSideRevealed by remember(conv.threadId, isRtl) {
        derivedStateOf {
            val tx = dragOffset.floatValue + settleAnim.value
            if (isRtl) tx > 1f else tx < -1f
        }
    }
    val revealProgressProvider: () -> Float = remember(conv.threadId, revealWidthPx) {
        { (kotlin.math.abs(dragOffset.floatValue + settleAnim.value) / revealWidthPx).coerceIn(0f, 1f) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(rowHeight),
    ) {
        // Revealed Start-side action cards (Swipe Right in LTR): Unread/Read + Pin/Unpin
        if (startSideRevealed) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(revealWidthDp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val p = revealProgressProvider()
                        alpha = (p * 1.4f).coerceIn(0f, 1f)
                        val s = 0.90f + 0.10f * p
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(if (isRtl) 1f else 0f, 0.5f)
                    }
                    .padding(start = 6.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isUnread = conv.unreadCount > 0
                LiquidGlassSwipeTile(
                    icon = SwipeIcons.UnreadBubble,
                    label = stringResource(if (isUnread) R.string.home_swipe_read else R.string.home_swipe_unread),
                    accentGreen = true,
                    progress = revealProgressProvider,
                    onClick = { closeRow { onAction(SwipeActions.READ, conv) } },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("swipe_unread_${conv.threadId}"),
                )
                LiquidGlassSwipeTile(
                    icon = if (conv.pinned) SwipeIcons.PinOutlined else SwipeIcons.PinFilled,
                    label = stringResource(if (conv.pinned) R.string.home_unpin else R.string.home_pin),
                    accentGreen = false,
                    progress = revealProgressProvider,
                    onClick = { closeRow { onAction(SwipeActions.PIN, conv) } },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("swipe_pin_${conv.threadId}"),
                )
            }
        }

        // Revealed End-side action cards (Swipe Left in LTR): More + Archive
        if (endSideRevealed) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(revealWidthDp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val p = revealProgressProvider()
                        alpha = (p * 1.4f).coerceIn(0f, 1f)
                        val s = 0.90f + 0.10f * p
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(if (isRtl) 0f else 1f, 0.5f)
                    }
                    .padding(start = 4.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiquidGlassSwipeTile(
                    icon = SwipeIcons.MoreDots,
                    label = stringResource(R.string.home_swipe_more),
                    accentGreen = false,
                    progress = revealProgressProvider,
                    onClick = { closeRow { onMore() } },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("swipe_more_${conv.threadId}"),
                )
                LiquidGlassSwipeTile(
                    icon = SwipeIcons.ArchiveFilled,
                    label = stringResource(R.string.home_archive),
                    accentGreen = true,
                    progress = revealProgressProvider,
                    onClick = { closeRow { onAction(SwipeActions.ARCHIVE, conv) } },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("swipe_archive_${conv.threadId}"),
                )
            }
        }

        // Foreground conversation row sliding smoothly on spring physics
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = dragOffset.floatValue + settleAnim.value }
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(conv.threadId, selectionActive, isRtl, revealWidthPx) {
                    if (selectionActive) return@pointerInput
                    val touchSlopPx = with(density) { SwipeGesturePolicy.TOUCH_SLOP_DP.dp.toPx() }
                    val verticalAbortSlopPx = with(density) { 6.dp.toPx() }
                    val verticalCancelSlopPx = with(density) { 16.dp.toPx() }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!latestCanCommitSwipe()) return@awaitEachGesture

                        var totalDx = 0f
                        var totalDy = 0f
                        var dragDx = 0f
                        var dragDy = 0f
                        var dragStarted = false
                        var settled = false
                        val initialOffset = currentOffsetPx()

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break

                                if (!change.pressed) {
                                    if (dragStarted) {
                                        settled = true
                                        val released = currentOffsetPx()
                                        val threshold = revealWidthPx * SwipeGesturePolicy.COMMIT_THRESHOLD_FRACTION
                                        val target = when {
                                            released >= threshold -> revealWidthPx
                                            released <= -threshold -> -revealWidthPx
                                            else -> 0f
                                        }
                                        val willBeOpen = target != 0f
                                        if (willBeOpen && initialOffset == 0f) {
                                            Haptics.tick(view)
                                        }
                                        latestOnSwipeOpenChange(willBeOpen)
                                        settleTo(target)
                                    }
                                    break
                                }

                                if (!latestCanCommitSwipe()) {
                                    if (dragStarted) {
                                        settled = true
                                        latestOnSwipeOpenChange(false)
                                        settleTo(0f)
                                    }
                                    break
                                }

                                val dragAmountX = change.position.x - change.previousPosition.x
                                val dragAmountY = change.position.y - change.previousPosition.y
                                totalDx += dragAmountX
                                totalDy += dragAmountY

                                val absDx = kotlin.math.abs(totalDx)
                                val absDy = kotlin.math.abs(totalDy)

                                if (!dragStarted) {
                                    // Require >= 6dp vertical movement before yielding so 1px thumb jitter never kills horizontal swipes
                                    if (absDy >= verticalAbortSlopPx && (absDx == 0f || (absDy / absDx) >= SwipeGesturePolicy.MAX_DY_DX_RATIO)) {
                                        break
                                    }
                                    // Engage drag once horizontal slop (24dp) is crossed (or smaller slop if already open)
                                    val effectiveSlop = if (initialOffset != 0f) touchSlopPx * 0.5f else touchSlopPx
                                    if (absDx >= effectiveSlop && SwipeGesturePolicy.isHorizontalDominant(totalDx, totalDy)) {
                                        dragStarted = true
                                        dragDx = 0f
                                        dragDy = 0f
                                        settleJob?.cancel()
                                        settleJob = null
                                        latestOnSwipeOpenChange(true)
                                        change.consume()
                                    }
                                } else {
                                    dragDx += dragAmountX
                                    dragDy += dragAmountY
                                    val absDragDx = kotlin.math.abs(dragDx)
                                    val absDragDy = kotlin.math.abs(dragDy)
                                    if (absDragDy > verticalCancelSlopPx && (absDragDx == 0f || absDragDy / absDragDx > 1.5f)) {
                                        settled = true
                                        latestOnSwipeOpenChange(false)
                                        settleTo(0f)
                                        break
                                    }
                                    change.consume()
                                    val current = currentOffsetPx()
                                    val rawNext = current + dragAmountX
                                    // Gentle rubber-band past revealWidthPx: damp only dragAmountX, never accumulated overshoot
                                    val damped = when {
                                        dragAmountX > 0f && current >= revealWidthPx ->
                                            current + dragAmountX * 0.25f
                                        dragAmountX > 0f && rawNext > revealWidthPx ->
                                            revealWidthPx + (rawNext - revealWidthPx) * 0.25f
                                        dragAmountX < 0f && current <= -revealWidthPx ->
                                            current + dragAmountX * 0.25f
                                        dragAmountX < 0f && rawNext < -revealWidthPx ->
                                            -revealWidthPx + (rawNext + revealWidthPx) * 0.25f
                                        else -> rawNext
                                    }.coerceIn(-maxPullPx, maxPullPx)
                                    dragOffset.floatValue = damped - settleAnim.value
                                }
                            }
                        } finally {
                            if (dragStarted && !settled) {
                                latestOnSwipeOpenChange(false)
                                settleTo(0f)
                            }
                        }
                    }
                },
        ) {
            ConversationRow(
                conv = conv,
                draft = draft,
                onClick = onClick,
                badge = badge,
                onBadgeTap = onBadgeTap,
                selected = selected,
                onLongClick = onLongClick,
                onAction = { action -> onAction(action, conv) },
                onMore = onMore,
                accessibilityActionsEnabled = accessibilityActionsEnabled,
            )
        }
    }
}

/**
 * Individual rounded Liquid Glass swipe action card matching Mac WhatsApp's
 * floating pill geometry (emerald green for primary action, smoked glass for secondary).
 */
@Composable
private fun LiquidGlassSwipeTile(
    icon: ImageVector,
    label: String,
    accentGreen: Boolean,
    progress: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalDarkTheme.current
    val shape = remember { RoundedCornerShape(16.dp) }
    val labelStyle = remember {
        TextStyle(
            fontFamily = InterFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
    val bgColor = if (accentGreen) {
        if (isDark) DesignTokens.Dark.Green else DesignTokens.Light.Green
    } else {
        MaterialTheme.colorScheme.surface
    }
    val contentColor = if (accentGreen) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScaleState = animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = Motion.butterSpring(),
        label = "swipe-tile-press",
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                val s = pressScaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(bgColor, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = contentColor.copy(alpha = 0.2f)),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .graphicsLayer {
                    val contentAlpha = ((progress() - 0.30f) / 0.45f).coerceIn(0f, 1f)
                    val contentScale = 0.76f + 0.24f * contentAlpha
                    alpha = contentAlpha
                    scaleX = contentScale
                    scaleY = contentScale
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = label,
                style = labelStyle,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    conv: ConversationEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    draft: String? = null,
    badge: com.messages.protection.SenderBadges.Badge? = null,
    onBadgeTap: (com.messages.protection.SenderBadges.Badge) -> Unit = {},
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onAction: (String) -> Unit = {},
    onMore: () -> Unit = {},
    accessibilityActionsEnabled: Boolean = false,
) {
    val unread = conv.unreadCount > 0
    val context = LocalContext.current
    val rowBg = if (selected) MaterialTheme.colorScheme.selectedRow else Color.Transparent

    val rowInteractionSource = remember { MutableInteractionSource() }
    val rowPressed by rowInteractionSource.collectIsPressedAsState()
    val rowScale by animateFloatAsState(
        targetValue = if (rowPressed) 0.98f else 1f,
        animationSpec = Motion.butterSpring(),
        label = "row-press-scale",
    )

    val displayName = remember(conv.contactName, conv.address) {
        conv.contactName?.takeIf { it.isNotBlank() } ?: FriendlySenderNames.format(conv.address)
    }
    val avatarLetter = remember(displayName) {
        com.messages.app.ui.common.avatarMonogram(displayName)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .graphicsLayer {
                scaleX = rowScale
                scaleY = rowScale
            }
            .background(rowBg)
            .combinedClickable(
                interactionSource = rowInteractionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick != null) stringResource(R.string.home_select_conversation) else null,
            )
            .semantics {
                if (accessibilityActionsEnabled) {
                    customActions = listOf(
                        CustomAccessibilityAction(context.getString(R.string.home_archive)) {
                            onAction(SwipeActions.ARCHIVE); true
                        },
                        CustomAccessibilityAction(
                            context.getString(if (conv.pinned) R.string.home_unpin else R.string.home_pin),
                        ) {
                            onAction(SwipeActions.PIN); true
                        },
                        CustomAccessibilityAction(
                            context.getString(if (unread) R.string.home_mark_read else R.string.home_mark_unread),
                        ) {
                            onAction(SwipeActions.READ); true
                        },
                        CustomAccessibilityAction(context.getString(R.string.home_swipe_more)) {
                            onMore(); true
                        },
                    )
                }
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Keep initials local. Unread rows get a quiet tint in addition to the numeric badge.
        Box(
            modifier = Modifier
                .sharedThreadAvatar(conv.threadId)
                .size(ROW_AVATAR)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = avatarLetter,
                style = TextStyle(
                    fontFamily = InterFontFamily,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (unread) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.textMuted,
            )
        }

        Spacer(Modifier.width(14.dp))

        // Right column with inset hairline bottom border
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                // Top line: Name (16sp, 600 if unread, 500 if read) and Time (12sp, greenText if unread, textMuted if read)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = com.messages.app.ui.common.displayMessageText(displayName),
                        style = TextStyle(
                            fontFamily = InterFontFamily,
                            fontSize = 16.sp,
                            fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).sharedThreadName(conv.threadId),
                    )

                    Spacer(Modifier.width(8.dp))

                    Text(
                        text = formatTime(conv.lastTimestamp),
                        style = TextStyle(
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = if (unread) MaterialTheme.colorScheme.greenText else MaterialTheme.colorScheme.textMuted,
                    )
                }

                Spacer(Modifier.height(5.dp))

                // Bottom line: Preview (14sp muted, 1 line ellipsis) and trailing indicators (muted, pinned, unread badge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val previewText = when {
                        conv.locked -> stringResource(R.string.conversation_locked_preview)
                        draft != null -> stringResource(R.string.home_draft_prefix, draft)
                        else -> conv.lastMessage
                    }
                    Text(
                        text = com.messages.app.ui.common.displayMessageText(previewText),
                        style = TextStyle(
                            fontFamily = InterFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = MaterialTheme.colorScheme.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (conv.muted || conv.pinned || unread) {
                        Spacer(Modifier.width(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (conv.muted) {
                                Icon(
                                    imageVector = Icons.Outlined.NotificationsOff,
                                    contentDescription = stringResource(R.string.home_muted),
                                    tint = MaterialTheme.colorScheme.textMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            if (conv.pinned) {
                                Icon(
                                    imageVector = SwipeIcons.PinFilled,
                                    contentDescription = stringResource(R.string.home_pinned),
                                    tint = MaterialTheme.colorScheme.textMuted,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .rotate(45f),
                                )
                            }
                            if (unread) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 20.dp)
                                        .widthIn(min = 20.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primary)
                                        .padding(horizontal = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = conv.unreadCount.toString(),
                                        modifier = Modifier.clearAndSetSemantics {
                                            contentDescription = context.resources.getQuantityString(
                                                if (conv.muted) R.plurals.home_unread_count_muted else R.plurals.home_unread_count,
                                                conv.unreadCount, conv.unreadCount,
                                            )
                                        },
                                        style = TextStyle(
                                            fontFamily = InterFontFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = DesignTokens.Dark.OnGreen,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Inset hairline divider at the bottom of the right column
            HorizontalDivider(
                color = MaterialTheme.colorScheme.hairline,
                thickness = 1.dp,
            )
        }
    }
}

private data class EmptyStateSpec(
    val icon: ImageVector,
    @StringRes val headline: Int,
    @StringRes val supporting: Int,
)

private fun emptySpecFor(folder: String): EmptyStateSpec = when (folder) {
    "SPAM" -> EmptyStateSpec(
        Icons.Outlined.Shield,
        R.string.home_empty_spam_headline,
        R.string.home_empty_spam_supporting,
    )
    "PROMOTIONS" -> EmptyStateSpec(
        Icons.Outlined.LocalOffer,
        R.string.home_empty_promotions_headline,
        R.string.home_empty_promotions_supporting,
    )
    "REVIEW" -> EmptyStateSpec(
        Icons.Outlined.RateReview,
        R.string.home_empty_review_headline,
        R.string.home_empty_review_supporting,
    )
    "BLOCKED" -> EmptyStateSpec(
        Icons.Outlined.Block,
        R.string.home_empty_blocked_headline,
        R.string.home_empty_blocked_supporting,
    )
    "TRANSACTIONS" -> EmptyStateSpec(
        Icons.Outlined.ReceiptLong,
        R.string.home_empty_transactions_headline,
        R.string.home_empty_transactions_supporting,
    )
    else -> EmptyStateSpec(
        Icons.Outlined.Forum,
        R.string.home_empty_default_headline,
        R.string.home_empty_default_supporting,
    )
}

/** §9 delight: layered-shape illustration settling in on a gentle spring. */
@Composable
private fun EmptyFolderState(folder: String) {
    val spec = emptySpecFor(folder)
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val scale by animateFloatAsState(
        targetValue = if (appeared) 1f else 0.85f,
        animationSpec = Motion.gentle(),
        label = "empty-scale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = Motion.effectsSlow(),
        label = "empty-alpha",
    )
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(120.dp)
                        .rotate(-10f)
                        .clip(RoundedCornerShape(32.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
                Box(
                    Modifier
                        .size(104.dp)
                        .rotate(8f)
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                )
                Icon(
                    spec.icon, contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(spec.headline),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(spec.supporting),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// V2-45: the formatters used to live here as file-level vals, which froze the
// locale and time zone at class-init. AppDateFormat reads both at render time
// and still reuses the formatter objects — allocating one per row per frame
// showed up in the Phase 6 fling profile, and that stays fixed.
private fun formatTime(ts: Long): String = AppDateFormat.listRowStamp(ts)

@Composable
private fun HomeJumpToTopButton(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    contentDescription: String = stringResource(R.string.home_back_to_top),
) {
    val coroutineScope = rememberCoroutineScope()
    val showButton by remember(listState) {
        derivedStateOf {
            com.messages.designsystem.JumpToTopDefaults.isVisible(listState.firstVisibleItemIndex)
        }
    }
    AnimatedVisibility(
        visible = visible && showButton,
        enter = scaleIn(Motion.butterSpring()),
        exit = scaleOut(Motion.butterSpring()),
        modifier = modifier.testTag("jump_to_top_button"),
    ) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.90f else 1f,
            animationSpec = Motion.butterSpring(),
            label = "home-jump-top-scale",
        )
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, radius = 22.dp),
                    role = Role.Button,
                    onClick = {
                        coroutineScope.launch {
                            if (Motion.animationsEnabled()) listState.animateScrollToItem(0)
                            else listState.scrollToItem(0)
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            val isDark = LocalDarkTheme.current
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .shadow(elevation = if (isDark) 0.dp else 4.dp, shape = CircleShape)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        width = if (isDark) 1.5.dp else 1.dp,
                        color = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
