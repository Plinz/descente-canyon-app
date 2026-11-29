package fr.descentecanyon.app.ui.favorites

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.common.startActivitySafely
import fr.descentecanyon.app.ui.components.CanyonSummaryCard
import fr.descentecanyon.app.ui.design.DcEmptyState
import fr.descentecanyon.app.ui.design.DcTabHeader
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import fr.descentecanyon.app.ui.test.TestTags

@Composable
fun FavoritesScreen(
    onCanyonClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onSearchClick: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: FavoritesViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val contentWidth = rememberDcContentWidth()
    val screenHorizontalPadding = rememberDcScreenHorizontalPadding()
    val snackbarHostState = remember { SnackbarHostState() }
    val removedMessage = uiState.removedFavorite?.let { stringResource(R.string.favorite_removed, it.nom) }
    val undoLabel = stringResource(R.string.undo)

    val context = LocalContext.current
    val shareFailed = stringResource(R.string.favorites_share_failed)
    val shareText = stringResource(R.string.favorites_share_text)
    LaunchedEffect(uiState.sharedListUrl, uiState.shareListFailed) {
        uiState.sharedListUrl?.let { url ->
            viewModel.sharedListHandled()
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$shareText $url")
            context.startActivitySafely(Intent.createChooser(send, null))
        }
        if (uiState.shareListFailed) {
            viewModel.sharedListHandled()
            snackbarHostState.showSnackbar(shareFailed)
        }
    }

    LaunchedEffect(removedMessage) {
        removedMessage ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(message = removedMessage, actionLabel = undoLabel, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoRemoveFavorite() else viewModel.onRemovedFavoriteShown()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LocalDcColors.current.backgroundBase)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(contentWidth)
                .align(Alignment.TopCenter)
                .padding(horizontal = screenHorizontalPadding),
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            DcTabHeader(
                title = stringResource(R.string.tab_favorites),
                subtitle = stringResource(R.string.favorites_screen_subtitle),
                modifier = Modifier.padding(bottom = 12.dp),
                action = if (uiState.canShareList && uiState.favorites.isNotEmpty()) {
                    {
                        // A well-known icon: no label, the name is read out by TalkBack.
                        IconButton(
                            onClick = viewModel::shareList,
                            enabled = !uiState.isSharingList,
                            modifier = Modifier.testTag(TestTags.FAVORITES_SHARE),
                        ) {
                            if (uiState.isSharingList) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Share, contentDescription = stringResource(R.string.favorites_share))
                            }
                        }
                    }
                } else {
                    null
                },
            )

            if (uiState.totalCount > 1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 8.dp).horizontalScroll(rememberScrollState()),
                ) {
                    FavoritesFilters(uiState, viewModel)
                }
            }

            uiState.error?.let { error ->
                Text(
                    text = error.asString(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = contentPadding.calculateBottomPadding()),
            ) {
                if (uiState.isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (uiState.favorites.isEmpty() && uiState.toDoOnly && uiState.totalCount > 0) {
                    DcEmptyState(
                        title = stringResource(R.string.favorites_todo_empty),
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        modifier = Modifier.padding(32.dp),
                    )
                } else if (uiState.favorites.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            DcEmptyState(
                                title = stringResource(R.string.no_favorites),
                                icon = Icons.Default.FavoriteBorder,
                            )
                            Button(onClick = onSearchClick) {
                                Icon(Icons.Default.Search, contentDescription = null)
                                Text(stringResource(R.string.search_canyon_action), modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.testTag(TestTags.FAVORITES_LIST),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items = uiState.favorites,
                            key = { it.id },
                        ) { canyon ->
                            FavoriteDismissItem(
                                onRemove = { viewModel.removeFavorite(canyon) },
                            ) {
                                CanyonSummaryCard(
                                    canyon = canyon,
                                    onClick = { onCanyonClick(canyon.id) },
                                    isDescended = canyon.id in uiState.descendedIds,
                                    estimate = uiState.estimates[canyon.id],
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding() + 8.dp),
        )
    }
}

@Composable
private fun FavoriteDismissItem(onRemove: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // Not saveable: a favorite brought back by "undo" must come back settled, not dismissed.
    val positionalThreshold = SwipeToDismissBoxDefaults.positionalThreshold
    val dismissState = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, positionalThreshold) }
    val currentOnRemove by rememberUpdatedState(onRemove)
    // Stable lambda: SwipeToDismissBox restarts its dismiss effect whenever the callback changes.
    val onDismiss = remember {
        { direction: SwipeToDismissBoxValue ->
            if (direction == SwipeToDismissBoxValue.EndToStart) currentOnRemove()
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        onDismiss = onDismiss,
        modifier = modifier,
        backgroundContent = {
            val isDismissed = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart ||
                dismissState.currentValue == SwipeToDismissBoxValue.EndToStart
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.remove_favorite),
                        tint = if (isDismissed) MaterialTheme.colorScheme.error else Color.Transparent,
                        modifier = Modifier.padding(end = 20.dp),
                    )
                }
            }
        },
    ) {
        content()
    }
}

/** "To do" and the orders of the favorites. */
@Composable
private fun RowScope.FavoritesFilters(uiState: FavoritesUiState, viewModel: FavoritesViewModel) {
    FilterChip(
        selected = uiState.toDoOnly,
        onClick = viewModel::toggleToDoOnly,
        label = { Text(stringResource(R.string.favorites_filter_todo)) },
        leadingIcon = { Icon(Icons.Default.FilterList, contentDescription = null, modifier = Modifier.size(18.dp)) },
        modifier = Modifier.testTag(TestTags.FAVORITES_TODO_FILTER),
    )
    VerticalDivider(modifier = Modifier.height(32.dp).align(Alignment.CenterVertically))
    FavoritesSort.entries.forEach { sort ->
        FilterChip(
            selected = uiState.sort == sort,
            onClick = { viewModel.selectSort(sort) },
            label = {
                Text(
                    stringResource(
                        when (sort) {
                            FavoritesSort.ADDED -> R.string.favorites_sort_added
                            FavoritesSort.NAME -> R.string.favorites_sort_name
                            FavoritesSort.LATEST_REPORT -> R.string.favorites_sort_report
                        },
                    ),
                )
            },
        )
    }
}
