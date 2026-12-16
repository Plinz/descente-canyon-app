package fr.descentecanyon.app.ui.home

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.ForumActiveTopic
import fr.descentecanyon.app.domain.model.ForumCategory
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.HomeFeedType
import fr.descentecanyon.app.domain.model.forumCategoryKey
import fr.descentecanyon.app.domain.model.zoneIn
import fr.descentecanyon.app.ui.common.openUrl
import fr.descentecanyon.app.ui.common.shareOutingBackMessage
import fr.descentecanyon.app.ui.onboarding.DcHint

/** The outing under way, the stay and the next outings, at the top of the home screen. */
internal fun LazyListScope.homeOutingItems(
    state: HomeUiState,
    context: Context,
    onOutingClick: (canyonId: Int, outingId: Long) -> Unit,
    onOutingsClick: () -> Unit,
    onStayClick: (stayId: Long) -> Unit,
    onOutingEnded: (Int) -> Unit,
    onEmergencyClick: (Int) -> Unit,
    onEndOuting: () -> Unit,
) {
    state.activeOuting?.let { outing ->
        item {
            ActiveOutingCard(
                outing = outing,
                zone = outing.zoneIn(state.canyonZones),
                onOpen = { onOutingClick(outing.canyonId, outing.id) },
                onBack = {
                    onEndOuting()
                    // The relative who received the plan waits for this news.
                    if (outing.relativeInformed) context.shareOutingBackMessage(outing.canyonName)
                    onOutingEnded(outing.canyonId)
                },
                onEmergency = { onEmergencyClick(outing.canyonId) },
            )
        }
    }
    state.stay?.let { stay ->
        item {
            HomeStayCard(stay = stay, onOpen = { onStayClick(stay.stay.id) })
        }
    }
    if (state.upcomingOutings.isNotEmpty()) {
        item {
            UpcomingOutingsCard(
                outings = state.upcomingOutings,
                zones = state.canyonZones,
                onOpen = { outing -> onOutingClick(outing.canyonId, outing.id) },
                onSeeAll = onOutingsClick,
            )
        }
    }
}

/** The search, the shortcuts and the feed picker with its filter, above the feed. */
internal fun LazyListScope.homeFeedControlItems(
    state: HomeUiState,
    selectedFeed: HomeFeedType,
    onFeedSelected: (HomeFeedType) -> Unit,
    onQuickSearchClick: () -> Unit,
    onUsersClick: () -> Unit,
    onDonateClick: () -> Unit,
    onRefresh: () -> Unit,
    onZoneSelected: (String?, String?) -> Unit,
    onCategorySelected: (String?) -> Unit,
    onToggleCategoryFollow: (ForumCategory) -> Unit,
) {
    item {
        QuickSearchBar(onClick = onQuickSearchClick)
    }

    item {
        HomeShortcutRow(onUsersClick = onUsersClick, onDonateClick = onDonateClick)
    }

    item {
        DcHint(
            hint = Hint.HOME_FEED,
            title = stringResource(R.string.hint_home_feed_title),
            text = stringResource(R.string.hint_home_feed_body),
        ) {
            HomeFeedPicker(
                selectedFeed = selectedFeed,
                onFeedSelected = onFeedSelected,
            )
        }
    }

    item {
        HomeFeedHeader(
            selectedFeed = selectedFeed,
            onRefresh = onRefresh,
            filter = if (selectedFeed == HomeFeedType.DEBITS) {
                { HomeDebitZoneFilter(filterState = state.debitGeoFilter, onZoneSelected = onZoneSelected) }
            } else {
                null
            },
        )
    }

    if (selectedFeed == HomeFeedType.FORUM) {
        item {
            HomeForumCategoryFilter(
                filterState = state.forumFilter,
                followedCategoryKeys = state.followedForumCategoryKeys,
                onCategorySelected = onCategorySelected,
                onToggleCategoryFollow = onToggleCategoryFollow,
            )
        }
    }
}

/** The banner, the loading wheel or the empty state of the feed shown. */
internal fun LazyListScope.homeFeedStateItems(
    state: HomeUiState,
    selectedFeed: HomeFeedType,
    onRetry: () -> Unit,
    onFeedSelected: (HomeFeedType) -> Unit,
    onQuickSearchClick: () -> Unit,
    onMapClick: () -> Unit,
    onClearDebitFilters: () -> Unit,
    onOpenForumCategory: (ForumCategory) -> Unit,
    onClearForumFilter: () -> Unit,
) {
    val activeFeedState = when (selectedFeed) {
        HomeFeedType.DEBITS -> state.debitFeed
        HomeFeedType.FORUM -> state.forumFeed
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
                onRetry = onRetry,
                onShowDebits = { onFeedSelected(HomeFeedType.DEBITS) },
                onShowForum = { onFeedSelected(HomeFeedType.FORUM) },
                onQuickSearchClick = onQuickSearchClick,
                onMapClick = onMapClick,
                hasCachedDebits = state.debitFeed.items.isNotEmpty(),
                hasCachedForum = state.forumFeed.items.isNotEmpty(),
                isDebitFilterActive = state.debitGeoFilter.hasActiveFilter(),
                onClearDebitFilters = onClearDebitFilters,
                forumFilterCategory = state.forumFilter.selectedCategory(),
                onOpenForumCategory = onOpenForumCategory,
                onClearForumFilter = onClearForumFilter,
            )
        }
    }
}

internal fun LazyListScope.homeDebitItems(state: HomeUiState, context: Context, onCanyonClick: (Int) -> Unit) {
    // Keys and items are read together: this content block sees new items before the screen recomposes, so keys
    // computed outside it can be shorter than the list.
    val debits = state.debitFeed.items
    val keys = uniqueItemKeys(debits, ::latestDebitItemKey)
    itemsIndexed(
        items = debits,
        key = { index, _ -> keys[index] },
    ) { _, debit ->
        val isExternalOnly = state.isLocalCanyonCatalogLoaded &&
            debit.canyonId !in state.localCanyonIds
        DebitCard(
            debit = debit,
            place = state.canyonPlaces[debit.canyonId],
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

internal fun LazyListScope.homeForumItems(
    state: HomeUiState,
    context: Context,
    toggleFollowAskingPermission: (isFollowed: Boolean, toggle: () -> Unit) -> Unit,
    onToggleCategoryFollow: (ForumCategory) -> Unit,
    onToggleThreadFollow: (ForumActiveTopic) -> Unit,
) {
    items(
        items = state.forumFeed.items,
        key = { forumTopicItemKey(it) },
    ) { topic ->
        val isCategoryFollowed = forumCategoryKey(topic.forumId, topic.forumName) in state.followedForumCategoryKeys
        val isThreadFollowed = topic.topicId in state.followedForumThreadIds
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
                    onToggleCategoryFollow(
                        ForumCategory(forumId = topic.forumId, forumName = topic.forumName, forumUrl = topic.topicUrl),
                    )
                }
            },
            onToggleThreadFollow = {
                toggleFollowAskingPermission(isThreadFollowed) { onToggleThreadFollow(topic) }
            },
        )
    }
}
