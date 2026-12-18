package fr.descentecanyon.app.ui.home

import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.ForumActiveTopic
import fr.descentecanyon.app.domain.model.HomeFeedType
import fr.descentecanyon.app.ui.common.openUrl
import fr.descentecanyon.app.ui.common.rememberFollowWithNotificationPermission
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.components.EmergencyIconButton
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onCanyonClick: (Int) -> Unit,
    onQuickSearchClick: () -> Unit,
    onMapClick: () -> Unit,
    onUsersClick: () -> Unit,
    onPendingDebitsClick: () -> Unit = {},
    onOutingClick: (canyonId: Int, outingId: Long) -> Unit = { _, _ -> },
    onOutingsClick: () -> Unit = {},
    onStayClick: (stayId: Long) -> Unit = {},
    onOutingEnded: (Int) -> Unit = {},
    onEmergencyClick: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    homeViewModel: HomeViewModel = hiltViewModel(),
    serverNoticesViewModel: ServerNoticesViewModel = hiltViewModel(),
) {
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val serverNotices by serverNoticesViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val donationUrl = stringResource(R.string.support_donation_url)
    val contentWidth = rememberDcContentWidth()
    val screenHorizontalPadding = rememberDcScreenHorizontalPadding()
    var selectedFeedOverride by rememberSaveable { mutableStateOf<HomeFeedType?>(null) }
    // Following needs notifications: the permission is asked first, then the toggle runs.
    val toggleFollowAskingPermission = rememberFollowWithNotificationPermission()
    val selectedFeed = selectedFeedOverride ?: homeState.selectedFeed
    val listState = rememberLazyListState()
    val selectFeed: (HomeFeedType) -> Unit = { type ->
        selectedFeedOverride = type
        homeViewModel.selectFeed(type)
    }

    LifecycleResumeEffect(homeViewModel) {
        homeViewModel.recheckConnectivity()
        onPauseOrDispose {}
    }

    LaunchedEffect(homeState.selectedFeed, selectedFeedOverride) {
        if (selectedFeedOverride == homeState.selectedFeed) {
            selectedFeedOverride = null
        }
    }

    LoadMoreDebitsEffect(
        listState = listState,
        selectedFeed = selectedFeed,
        canLoadMore = homeState.debitGeoFilter.canLoadMore,
        itemCount = homeState.debitFeed.items.size,
        onLoadMore = homeViewModel::loadMoreDebits,
    )

    Scaffold(
        containerColor = LocalDcColors.current.backgroundBase,
        topBar = {
            CompactAppBar(
                title = stringResource(R.string.app_name),
                actions = {
                    // The canyon is found from the outing under way or the position. The account and
                    // the settings are in the Moi tab.
                    EmergencyIconButton(onClick = { onEmergencyClick(0) })
                },
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        // Pulling the list down refreshes the feed (the refresh button of its header stays).
        PullToRefreshBox(
            isRefreshing = when (selectedFeed) {
                HomeFeedType.DEBITS -> homeState.debitFeed.isLoading
                HomeFeedType.FORUM -> homeState.forumFeed.isLoading
            },
            onRefresh = homeViewModel::refreshSelectedFeed,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxHeight()
                    .width(contentWidth)
                    .padding(horizontal = screenHorizontalPadding),
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Spacer(modifier = Modifier.height(8.dp)) }
                homeOutingItems(
                    state = homeState,
                    context = context,
                    onOutingClick = onOutingClick,
                    onOutingsClick = onOutingsClick,
                    onStayClick = onStayClick,
                    onOutingEnded = onOutingEnded,
                    onEmergencyClick = onEmergencyClick,
                    onEndOuting = homeViewModel::endOuting,
                )
                if (homeState.pendingDebitCount > 0) {
                    item {
                        PendingDebitsBanner(count = homeState.pendingDebitCount, onClick = onPendingDebitsClick)
                    }
                }
                if (!serverNotices.isEmpty) {
                    item(key = "server_notices") {
                        HomeServerNotices(state = serverNotices, onDismiss = serverNoticesViewModel::dismiss)
                    }
                }
                homeFeedControlItems(
                    state = homeState,
                    selectedFeed = selectedFeed,
                    onFeedSelected = selectFeed,
                    onQuickSearchClick = onQuickSearchClick,
                    onUsersClick = onUsersClick,
                    onDonateClick = { context.openUrl(donationUrl) },
                    onRefresh = homeViewModel::refreshSelectedFeed,
                    onZoneSelected = homeViewModel::selectDebitZone,
                    onCategorySelected = homeViewModel::selectForumCategory,
                    onToggleCategoryFollow = { category ->
                        val isFollowed = category.key() in homeState.followedForumCategoryKeys
                        toggleFollowAskingPermission(isFollowed) { homeViewModel.toggleForumCategoryFollow(category) }
                    },
                )
                homeFeedStateItems(
                    state = homeState,
                    selectedFeed = selectedFeed,
                    onRetry = homeViewModel::refreshSelectedFeed,
                    onFeedSelected = selectFeed,
                    onQuickSearchClick = onQuickSearchClick,
                    onMapClick = onMapClick,
                    onClearDebitFilters = homeViewModel::clearDebitGeoFilter,
                    onOpenForumCategory = { category -> context.openUrl(category.forumUrl) },
                    onClearForumFilter = homeViewModel::clearForumCategoryFilter,
                )
                when (selectedFeed) {
                    HomeFeedType.DEBITS -> homeDebitItems(
                        state = homeState,
                        context = context,
                        onCanyonClick = onCanyonClick,
                    )

                    HomeFeedType.FORUM -> homeForumItems(
                        state = homeState,
                        context = context,
                        toggleFollowAskingPermission = toggleFollowAskingPermission,
                        onToggleCategoryFollow = homeViewModel::toggleForumCategoryFollow,
                        onToggleThreadFollow = homeViewModel::toggleForumThreadFollow,
                    )
                }
                item {
                    CreditCard()
                }
            }
        }
    }
}

private const val LOAD_MORE_VISIBLE_THRESHOLD = 3

/** Asks for older reports when the end of the debit feed comes into view. */
@Composable
private fun LoadMoreDebitsEffect(
    listState: LazyListState,
    selectedFeed: HomeFeedType,
    canLoadMore: Boolean,
    itemCount: Int,
    onLoadMore: () -> Unit,
) {
    LaunchedEffect(
        listState,
        selectedFeed,
        canLoadMore,
        itemCount,
    ) {
        if (selectedFeed != HomeFeedType.DEBITS || !canLoadMore) return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            layoutInfo.totalItemsCount > 0 && lastVisibleIndex >= layoutInfo.totalItemsCount - LOAD_MORE_VISIBLE_THRESHOLD
        }
            .distinctUntilChanged()
            .collect { shouldLoadMore ->
                if (shouldLoadMore) onLoadMore()
            }
    }
}

internal fun latestDebitItemKey(debit: Debit): String = buildString {
    append(debit.canyonId)
    append('-')
    append(debit.date)
    append('-')
    append(debit.auteur.orEmpty())
}

/**
 * Lazy-list keys must be unique or composition throws. Two reports of one canyon, same day, same author (or two
 * anonymous ones) share a [latestDebitItemKey]: the repeats get an occurrence suffix.
 */
internal fun <T> uniqueItemKeys(items: List<T>, keyOf: (T) -> String): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { item ->
        val key = keyOf(item)
        val occurrence = seen.merge(key, 1, Int::plus) ?: 1
        if (occurrence == 1) key else "$key#$occurrence"
    }
}

internal fun forumTopicItemKey(topic: ForumActiveTopic): String = buildString {
    append(topic.topicId)
    append('-')
    append(topic.lastPostedAtEpochMs ?: topic.lastPostedAtText)
}
