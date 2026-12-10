package fr.descentecanyon.app.ui.home

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException

internal enum class HomeFeedFailureKind {
    NETWORK,
    SERVICE,
}

internal val OFFLINE_NOTICES = setOf(HomeFeedNotice.OFFLINE_BANNER, HomeFeedNotice.OFFLINE_EMPTY)

/** The notice of a feed when only the connectivity changed (no refresh was tried). */
internal fun resolvePassiveNotice(items: List<*>, isOnline: Boolean, currentNotice: HomeFeedNotice?): HomeFeedNotice? = when {
    !isOnline && items.isNotEmpty() -> HomeFeedNotice.OFFLINE_BANNER
    !isOnline && items.isEmpty() -> HomeFeedNotice.OFFLINE_EMPTY
    isOnline && currentNotice in OFFLINE_NOTICES -> null
    else -> currentNotice
}

/** The notice of a feed after a refresh, failed for [failureKind] or, when null, done. */
internal fun resolveNotice(items: List<*>, isOnline: Boolean, failureKind: HomeFeedFailureKind?): HomeFeedNotice? = when {
    !isOnline && items.isNotEmpty() -> HomeFeedNotice.OFFLINE_BANNER
    failureKind == HomeFeedFailureKind.NETWORK && items.isNotEmpty() -> HomeFeedNotice.OFFLINE_BANNER
    failureKind == HomeFeedFailureKind.NETWORK && items.isEmpty() -> HomeFeedNotice.OFFLINE_EMPTY
    failureKind == HomeFeedFailureKind.SERVICE && items.isNotEmpty() -> HomeFeedNotice.STALE_BANNER
    failureKind == HomeFeedFailureKind.SERVICE && items.isEmpty() -> HomeFeedNotice.SERVICE_UNAVAILABLE
    else -> null
}

internal fun Throwable.toFailureKind(isOnline: Boolean): HomeFeedFailureKind = if (!isOnline || isLikelyNetworkIssue()) {
    HomeFeedFailureKind.NETWORK
} else {
    HomeFeedFailureKind.SERVICE
}

internal fun Throwable.isLikelyNetworkIssue(): Boolean = generateSequence(this) { it.cause }.any { cause ->
    cause is UnknownHostException ||
        cause is UnresolvedAddressException ||
        cause is ConnectException ||
        cause is SocketTimeoutException ||
        cause.message?.contains("Unable to resolve host", ignoreCase = true) == true ||
        cause.message?.contains("No address associated with hostname", ignoreCase = true) == true
}

/** The feed after a refresh that brought [items]. */
internal fun <T> HomeFeedSectionState<T>.refreshed(items: List<T>, syncedAtEpochMs: Long?): HomeFeedSectionState<T> = copy(
    items = items,
    isLoading = false,
    notice = resolveNotice(items = items, isOnline = true, failureKind = null),
    lastSyncedAtEpochMs = syncedAtEpochMs,
)

/** The feed after a refresh that failed with [throwable]: it keeps its items. */
internal fun <T> HomeFeedSectionState<T>.failed(throwable: Throwable, isOnline: Boolean): HomeFeedSectionState<T> = copy(
    isLoading = false,
    notice = resolveNotice(items = items, isOnline = isOnline, failureKind = throwable.toFailureKind(isOnline)),
)

/** The feed when no refresh was tried because the device is offline. */
internal fun <T> HomeFeedSectionState<T>.offline(): HomeFeedSectionState<T> = copy(
    isLoading = false,
    notice = resolveNotice(items = items, isOnline = false, failureKind = HomeFeedFailureKind.NETWORK),
)

/** The state when the connectivity became [online]: only the notices of the feeds follow. */
internal fun HomeUiState.withConnectivity(online: Boolean): HomeUiState = copy(
    isOnline = online,
    debitFeed = debitFeed.copy(
        notice = resolvePassiveNotice(items = debitFeed.items, isOnline = online, currentNotice = debitFeed.notice),
    ),
    forumFeed = forumFeed.copy(
        notice = resolvePassiveNotice(items = forumFeed.items, isOnline = online, currentNotice = forumFeed.notice),
    ),
)
