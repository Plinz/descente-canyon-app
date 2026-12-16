package fr.descentecanyon.app.ui.canyon

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.design.excludeFromBackGesture

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoGalleryScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Closes the gallery when it has nothing to show. */
    onClose: () -> Unit = onBackClick,
    viewModel: PhotoGalleryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val photos = uiState.photos
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showOverlay by rememberSaveable { mutableStateOf(true) }
    var pendingDownloadPhotoId by remember { mutableStateOf<Long?>(null) }
    val writeStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        val photoId = pendingDownloadPhotoId
        pendingDownloadPhotoId = null
        if (isGranted && photoId != null) {
            viewModel.downloadPhoto(photoId)
        }
    }

    if (uiState.isLoading) {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = Color.Black,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = Color.White)
            }
        }
        return
    }

    if (photos.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    BackHandler(onBack = onBackClick)

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { photos.size },
    )
    var zoomedPageIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(uiState.currentIndex, photos.size) {
        if (photos.isNotEmpty() && pagerState.currentPage != uiState.currentIndex) {
            pagerState.scrollToPage(uiState.currentIndex)
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            zoomedPageIndex = null
            viewModel.onPageChanged(page)
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.reconcilePersistedPhotos()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    HideSystemBarsEffect()

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color.Black,
    ) {
        val currentPhoto = photos.getOrElse(pagerState.currentPage) { photos.first() }

        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = zoomedPageIndex == null,
            ) { page ->
                val photo = photos[page]
                ZoomablePhoto(
                    model = photo.localPath ?: photo.url,
                    contentDescription = photo.description,
                    onError = {
                        if (photo.localPath != null) {
                            viewModel.onPersistedPhotoMissing(photo.id)
                        }
                    },
                    onToggleOverlay = { showOverlay = !showOverlay },
                    onZoomStateChanged = { isZoomed ->
                        zoomedPageIndex = if (isZoomed) page else zoomedPageIndex?.takeIf { it != page }
                    },
                )
            }

            AnimatedVisibility(
                visible = showOverlay,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                GalleryTopBar(
                    pageLabel = "${pagerState.currentPage + 1} / ${photos.size}",
                    photo = currentPhoto,
                    state = uiState,
                    onBackClick = onBackClick,
                    onDownload = {
                        if (canWritePublicPhotos(context)) {
                            viewModel.downloadPhoto(currentPhoto.id)
                        } else {
                            pendingDownloadPhotoId = currentPhoto.id
                            writeStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        }
                    },
                    onSetHero = viewModel::setHeroPhoto,
                )
            }

            AnimatedVisibility(
                visible = showOverlay,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                GalleryCaption(photo = currentPhoto, state = uiState)
            }
        }
    }
}

/** The photos are seen edge to edge: the system bars go away while the gallery is open and come back after. */
@Composable
private fun HideSystemBarsEffect() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val activity = context as? Activity
        val window = activity?.window
        val insetsController = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val previousLightStatus = insetsController?.isAppearanceLightStatusBars
        val previousLightNav = insetsController?.isAppearanceLightNavigationBars

        if (window != null && insetsController != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            insetsController.isAppearanceLightStatusBars = false
            insetsController.isAppearanceLightNavigationBars = false
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
            insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        onDispose {
            if (window != null && insetsController != null) {
                previousLightStatus?.let { insetsController.isAppearanceLightStatusBars = it }
                previousLightNav?.let { insetsController.isAppearanceLightNavigationBars = it }
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}
