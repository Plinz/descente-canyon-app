package fr.descentecanyon.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.ForumActiveTopic
import fr.descentecanyon.app.domain.model.ForumCategory
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.HomeFeedType
import fr.descentecanyon.app.domain.model.forumCategoryKey
import fr.descentecanyon.app.domain.model.zoneIn
import fr.descentecanyon.app.ui.common.openUrl
import fr.descentecanyon.app.ui.common.rememberFollowWithNotificationPermission
import fr.descentecanyon.app.ui.common.shareOutingBackMessage
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.components.EmergencyIconButton
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags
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

    LaunchedEffect(
        listState,
        selectedFeed,
        homeState.debitGeoFilter.canLoadMore,
        homeState.debitFeed.items.size,
    ) {
        if (selectedFeed != HomeFeedType.DEBITS || !homeState.debitGeoFilter.canLoadMore) return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            layoutInfo.totalItemsCount > 0 && lastVisibleIndex >= layoutInfo.totalItemsCount - LOAD_MORE_VISIBLE_THRESHOLD
        }
            .distinctUntilChanged()
            .collect { shouldLoadMore ->
                if (shouldLoadMore) homeViewModel.loadMoreDebits()
            }
    }

    val activeFeedState = when (selectedFeed) {
        HomeFeedType.DEBITS -> homeState.debitFeed
        HomeFeedType.FORUM -> homeState.forumFeed
    }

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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val debitKeys = remember(homeState.debitFeed.items) {
                uniqueItemKeys(homeState.debitFeed.items, ::latestDebitItemKey)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxHeight()
                    .width(contentWidth)
                    .padding(horizontal = screenHorizontalPadding),
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Spacer(modifier = Modifier.height(8.dp)) }

                homeState.activeOuting?.let { outing ->
                    item {
                        ActiveOutingCard(
                            outing = outing,
                            zone = outing.zoneIn(homeState.canyonZones),
                            onOpen = { onOutingClick(outing.canyonId, outing.id) },
                            onBack = {
                                homeViewModel.endOuting()
                                // The relative who received the plan waits for this news.
                                if (outing.relativeInformed) context.shareOutingBackMessage(outing.canyonName)
                                onOutingEnded(outing.canyonId)
                            },
                            onEmergency = { onEmergencyClick(outing.canyonId) },
                        )
                    }
                }
                homeState.stay?.let { stay ->
                    item {
                        HomeStayCard(stay = stay, onOpen = { onStayClick(stay.stay.id) })
                    }
                }
                if (homeState.upcomingOutings.isNotEmpty()) {
                    item {
                        UpcomingOutingsCard(
                            outings = homeState.upcomingOutings,
                            zones = homeState.canyonZones,
                            onOpen = { outing -> onOutingClick(outing.canyonId, outing.id) },
                            onSeeAll = onOutingsClick,
                        )
                    }
                }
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

                item {
                    QuickSearchBar(onClick = onQuickSearchClick)
                }

                item {
                    HomeShortcutRow(onUsersClick = onUsersClick, onDonateClick = { context.openUrl(donationUrl) })
                }

                item {
                    DcHint(
                        hint = Hint.HOME_FEED,
                        title = stringResource(R.string.hint_home_feed_title),
                        text = stringResource(R.string.hint_home_feed_body),
                    ) {
                        HomeFeedPicker(
                            selectedFeed = selectedFeed,
                            onFeedSelected = selectFeed,
                        )
                    }
                }

                item {
                    HomeFeedHeader(
                        selectedFeed = selectedFeed,
                        onRefresh = homeViewModel::refreshSelectedFeed,
                    )
                }

                if (selectedFeed == HomeFeedType.DEBITS) {
                    item {
                        HomeDebitZoneFilter(
                            filterState = homeState.debitGeoFilter,
                            onZoneSelected = homeViewModel::selectDebitZone,
                        )
                    }
                }

                if (selectedFeed == HomeFeedType.FORUM) {
                    item {
                        HomeForumCategoryFilter(
                            filterState = homeState.forumFilter,
                            followedCategoryKeys = homeState.followedForumCategoryKeys,
                            onCategorySelected = homeViewModel::selectForumCategory,
                            onToggleCategoryFollow = { category ->
                                val isFollowed = category.key() in homeState.followedForumCategoryKeys
                                toggleFollowAskingPermission(isFollowed) { homeViewModel.toggleForumCategoryFollow(category) }
                            },
                        )
                    }
                }

                if (activeFeedState.notice == HomeFeedNotice.OFFLINE_BANNER ||
                    activeFeedState.notice == HomeFeedNotice.STALE_BANNER
                ) {
                    item {
                        HomeFeedBanner(
                            selectedFeed = selectedFeed,
                            notice = activeFeedState.notice,
                            lastSyncedAtEpochMs = activeFeedState.lastSyncedAtEpochMs,
                        )
                    }
                }

                if (activeFeedState.isLoading && activeFeedState.items.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                if (!activeFeedState.isLoading && activeFeedState.items.isEmpty()) {
                    item {
                        HomeEmptyState(
                            selectedFeed = selectedFeed,
                            notice = activeFeedState.notice,
                            onRetry = homeViewModel::refreshSelectedFeed,
                            onShowDebits = { selectFeed(HomeFeedType.DEBITS) },
                            onShowForum = { selectFeed(HomeFeedType.FORUM) },
                            onQuickSearchClick = onQuickSearchClick,
                            onMapClick = onMapClick,
                            hasCachedDebits = homeState.debitFeed.items.isNotEmpty(),
                            hasCachedForum = homeState.forumFeed.items.isNotEmpty(),
                            isDebitFilterActive = homeState.debitGeoFilter.hasActiveFilter(),
                            onClearDebitFilters = homeViewModel::clearDebitGeoFilter,
                            forumFilterCategory = homeState.forumFilter.selectedCategory(),
                            onOpenForumCategory = { category -> context.openUrl(category.forumUrl) },
                            onClearForumFilter = homeViewModel::clearForumCategoryFilter,
                        )
                    }
                }

                when (selectedFeed) {
                    HomeFeedType.DEBITS -> {
                        itemsIndexed(
                            items = homeState.debitFeed.items,
                            key = { index, _ -> debitKeys[index] },
                        ) { _, debit ->
                            val isExternalOnly = homeState.isLocalCanyonCatalogLoaded &&
                                debit.canyonId !in homeState.localCanyonIds
                            DebitCard(
                                debit = debit,
                                place = homeState.canyonPlaces[debit.canyonId],
                                isExternalOnly = isExternalOnly,
                                onClick = {
                                    if (isExternalOnly) {
                                        context.openUrl(descenteCanyonCanyonUrl(debit.canyonId))
                                    } else {
                                        onCanyonClick(debit.canyonId)
                                    }
                                },
                            )
                        }
                    }

                    HomeFeedType.FORUM -> {
                        items(
                            items = homeState.forumFeed.items,
                            key = { forumTopicItemKey(it) },
                        ) { topic ->
                            val isCategoryFollowed = forumCategoryKey(topic.forumId, topic.forumName) in homeState.followedForumCategoryKeys
                            val isThreadFollowed = topic.topicId in homeState.followedForumThreadIds
                            ForumTopicCard(
                                topic = topic,
                                isCategoryFollowed = isCategoryFollowed,
                                isThreadFollowed = isThreadFollowed,
                                onClick = {
                                    val url = topic.lastMessageUrl.ifBlank { topic.topicUrl }
                                    context.openUrl(url)
                                },
                                onToggleCategoryFollow = {
                                    toggleFollowAskingPermission(isCategoryFollowed) {
                                        homeViewModel.toggleForumCategoryFollow(
                                            ForumCategory(forumId = topic.forumId, forumName = topic.forumName, forumUrl = topic.topicUrl),
                                        )
                                    }
                                },
                                onToggleThreadFollow = {
                                    toggleFollowAskingPermission(isThreadFollowed) { homeViewModel.toggleForumThreadFollow(topic) }
                                },
                            )
                        }
                    }
                }

                item {
                    CreditCard()
                }
            }
        }
    }
}

private const val LOAD_MORE_VISIBLE_THRESHOLD = 3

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
