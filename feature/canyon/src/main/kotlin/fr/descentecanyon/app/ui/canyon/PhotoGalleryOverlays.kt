package fr.descentecanyon.app.ui.canyon

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonPhoto
import fr.descentecanyon.app.ui.design.excludeFromBackGesture

/**
 * The top of the gallery, edge to edge from the top of the screen, as the caption at the bottom: a
 * shade over the photo rather than a box, the buttons on round chips that stay readable on a bright
 * photo, clear of the camera cutout. Back, the page number, then download and the menu.
 */
@Composable
internal fun GalleryTopBar(
    pageLabel: String,
    photo: CanyonPhoto,
    state: PhotoGalleryUiState,
    onBackClick: () -> Unit,
    onDownload: () -> Unit,
    /** The photo at the top of the canyon page: this one, or null for the app's own choice. */
    onSetHero: (String?) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)))
            .windowInsetsPadding(GalleryTopInsets)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 32.dp)
            .excludeFromBackGesture(),
    ) {
        GalleryChipButton(
            onClick = onBackClick,
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
            )
        }
        Surface(
            modifier = Modifier.align(Alignment.Center),
            color = GalleryChipColor,
            contentColor = Color.White,
            shape = CircleShape,
        ) {
            Text(
                text = pageLabel,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (photo.localPath == null) {
                val downloading = state.downloadingPhotoIds.contains(photo.id)
                GalleryChipButton(onClick = onDownload, enabled = photo.id != 0L && !downloading) {
                    if (downloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = stringResource(R.string.photo_download_action),
                        )
                    }
                }
            }
            GalleryMenu(photo, state, onSetHero)
        }
    }
}

@Composable
private fun GalleryMenu(photo: CanyonPhoto, state: PhotoGalleryUiState, onSetHero: (String?) -> Unit) {
    Box {
        var menuOpen by remember { mutableStateOf(false) }
        GalleryChipButton(onClick = { menuOpen = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.more_actions),
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            val isHero = photo.url == state.heroPhotoUrl
            DropdownMenuItem(
                text = { Text(stringResource(R.string.photo_hero_set)) },
                leadingIcon = { Icon(Icons.Default.Wallpaper, contentDescription = null) },
                // The app's own choice can still be pinned, so that a new photo
                // with a better caption does not replace it.
                enabled = !(isHero && state.isHeroChosenByUser),
                onClick = {
                    menuOpen = false
                    onSetHero(photo.url)
                },
            )
            if (state.isHeroChosenByUser) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.photo_hero_reset)) },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onSetHero(null)
                    },
                )
            }
        }
    }
}

/** What the photo is (badges), its description and its author, over a shade at the bottom. */
@Composable
internal fun GalleryCaption(photo: CanyonPhoto, state: PhotoGalleryUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))))
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (photo.url == state.heroPhotoUrl) {
                PhotoStatusBadge(text = stringResource(R.string.photo_hero_badge))
            }
            if (photo.localPath != null) {
                PhotoStatusBadge(text = stringResource(R.string.offline_available))
            } else if (state.downloadingPhotoIds.contains(photo.id)) {
                PhotoStatusBadge(text = stringResource(R.string.downloading_offline))
            }
        }
        Surface(
            color = Color.Black.copy(alpha = 0.34f),
            contentColor = Color.White,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                photo.description?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                photo.auteur?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The top of the screen the buttons keep clear of: the status bar (hidden here, swiped in over the photo) and the camera cutout. */
@OptIn(ExperimentalLayoutApi::class)
private val GalleryTopInsets: WindowInsets
    @Composable get() = WindowInsets.statusBarsIgnoringVisibility
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

private val GalleryChipColor = Color.Black.copy(alpha = 0.42f)

/** A round button of the gallery, white on a dark chip. */
@Composable
private fun GalleryChipButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.size(44.dp),
        color = GalleryChipColor,
        contentColor = Color.White,
        shape = CircleShape,
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.5f)),
        ) {
            content()
        }
    }
}

/** Saving to the public pictures needs the storage permission before Android 10. */
internal fun canWritePublicPhotos(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

@Composable
private fun PhotoStatusBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = Color.White.copy(alpha = 0.14f),
        contentColor = Color.White,
        shape = MaterialTheme.shapes.large,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
