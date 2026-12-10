package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import fr.descentecanyon.app.core.ui.R

@Composable
internal fun ZoomablePhoto(
    model: Any?,
    contentDescription: String?,
    onError: () -> Unit,
    onToggleOverlay: () -> Unit,
    onZoomStateChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var scale by remember(model) { mutableStateOf(1f) }
    var offset by remember(model) { mutableStateOf(Offset.Zero) }
    var containerSize by remember(model) { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(scale) {
        onZoomStateChanged(scale > 1.01f)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { size ->
                containerSize = size
                offset = constrainPhotoOffset(offset, scale, size)
            }
            .pointerInput(model) {
                detectTapGestures(
                    onTap = { onToggleOverlay() },
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val nextScale = DOUBLE_TAP_PHOTO_ZOOM
                            val center = Offset(size.width / 2f, size.height / 2f)
                            scale = nextScale
                            offset = constrainPhotoOffset(
                                Offset(
                                    x = (center.x - tapOffset.x) * (nextScale - 1f),
                                    y = (center.y - tapOffset.y) * (nextScale - 1f),
                                ),
                                nextScale,
                                containerSize,
                            )
                        }
                    },
                )
            }
            .pointerInput(model) {
                detectPhotoTransformGestures(
                    isZoomed = { scale > 1.01f },
                ) { pan, zoom ->
                    val nextScale = (scale * zoom).coerceIn(MIN_PHOTO_ZOOM, MAX_PHOTO_ZOOM)
                    val nextOffset = if (nextScale <= 1.01f) {
                        Offset.Zero
                    } else {
                        Offset(
                            x = offset.x + pan.x,
                            y = offset.y + pan.y,
                        )
                    }
                    scale = nextScale
                    offset = constrainPhotoOffset(nextOffset, nextScale, containerSize)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        RetryablePhoto(
            model = model,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit,
            // A photo narrower or flatter than the screen sits on black, not on the theme's surface.
            containerColor = Color.Black,
            onError = { onError() },
            loadingContent = {
                CircularProgressIndicator(color = Color.White)
            },
            errorContent = { onRetry ->
                DefaultPhotoError(
                    onRetry = onRetry,
                    message = stringResource(R.string.photo_gallery_load_error),
                )
            },
        )
    }
}

private suspend fun PointerInputScope.detectPhotoTransformGestures(
    isZoomed: () -> Boolean,
    onGesture: (pan: Offset, zoom: Float) -> Unit,
) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val pressedCount = event.changes.count { it.pressed }
            val shouldConsume = pressedCount > 1 || isZoomed()
            if (shouldConsume) {
                val zoom = event.calculateZoom()
                val pan = event.calculatePan()
                if (zoom != 1f || pan != Offset.Zero) {
                    onGesture(pan, zoom)
                    event.changes.forEach { change ->
                        if (change.positionChanged()) {
                            change.consume()
                        }
                    }
                }
            }
        }
    }
}

private fun constrainPhotoOffset(offset: Offset, scale: Float, containerSize: IntSize): Offset {
    if (scale <= 1f || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val maxX = containerSize.width * (scale - 1f) / 2f
    val maxY = containerSize.height * (scale - 1f) / 2f
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}

private const val MIN_PHOTO_ZOOM = 1f
private const val DOUBLE_TAP_PHOTO_ZOOM = 2.5f
private const val MAX_PHOTO_ZOOM = 4f
