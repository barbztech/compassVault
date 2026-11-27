package com.example.compassvault.vault

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.compassvault.data.MediaType
import com.example.compassvault.data.VaultMediaItem
import com.example.compassvault.security.CryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@OptIn(UnstableApi::class)
@Composable
fun MediaViewerScreen(
    items: List<VaultMediaItem>,
    initialIndex: Int,
    cryptoManager: CryptoManager,
    onBack: () -> Unit,
    onUnhide: (VaultMediaItem) -> Unit,
    onDelete: (VaultMediaItem) -> Unit
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val safeInitialIndex = initialIndex.coerceIn(0, items.size - 1)
    val pagerState = rememberPagerState(
        initialPage = safeInitialIndex,
        pageCount = { items.size }
    )

    val currentItem = items.getOrNull(pagerState.currentPage) ?: items.first()

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0F172A))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = currentItem.originalName,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} of ${items.size}",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }

                Row {
                    IconButton(onClick = { onUnhide(currentItem) }) {
                        Icon(
                            Icons.Default.Restore,
                            contentDescription = "Unhide to Gallery",
                            tint = Color(0xFF38BDF8)
                        )
                    }
                    IconButton(onClick = { onDelete(currentItem) }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Move to Trash",
                            tint = Color(0xFFEF4444)
                        )
                    }
                }
            }
        },
        containerColor = Color.Black
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            key = { index -> if (index < items.size) items[index].id else index }
        ) { page ->
            val pageItem = items.getOrNull(page)
            if (pageItem != null) {
                val isCurrentPage = pagerState.currentPage == page
                if (pageItem.mediaType == MediaType.IMAGE) {
                    PhotoPage(
                        item = pageItem,
                        cryptoManager = cryptoManager,
                        isCurrentPage = isCurrentPage
                    )
                } else {
                    VideoPage(
                        item = pageItem,
                        cryptoManager = cryptoManager,
                        isCurrentPage = isCurrentPage
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoPage(
    item: VaultMediaItem,
    cryptoManager: CryptoManager,
    isCurrentPage: Boolean
) {
    var photoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    // Reset zoom when swiping away from this image
    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    LaunchedEffect(item.file) {
        withContext(Dispatchers.IO) {
            try {
                cryptoManager.openDecryptedStream(item.file).use { inputStream ->
                    photoBitmap = BitmapFactory.decodeStream(inputStream)
                }
            } catch (_: Exception) { }
        }
    }

    val transformState = rememberTransformableState { zoomChange, offsetChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset += offsetChange
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        photoBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = item.originalName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
                    .transformable(state = transformState)
            )
        } ?: CircularProgressIndicator(color = Color(0xFF38BDF8))
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPage(
    item: VaultMediaItem,
    cryptoManager: CryptoManager,
    isCurrentPage: Boolean
) {
    val context = LocalContext.current
    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var tempVideoFile by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(item.file) {
        withContext(Dispatchers.IO) {
            val tempFile = File.createTempFile("vault_player_", ".mp4", context.cacheDir)
            tempVideoFile = tempFile
            FileOutputStream(tempFile).use { out ->
                cryptoManager.decryptToFile(item.file, out)
            }

            withContext(Dispatchers.Main) {
                val player = ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(tempFile)))
                    prepare()
                    playWhenReady = isCurrentPage
                }
                exoPlayer = player
            }
        }
    }

    // Auto-pause video when user swipes away
    LaunchedEffect(isCurrentPage) {
        exoPlayer?.let { player ->
            if (!isCurrentPage) {
                player.pause()
            }
        }
    }

    DisposableEffect(item.file) {
        onDispose {
            exoPlayer?.release()
            exoPlayer = null
            tempVideoFile?.delete()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        exoPlayer?.let { player ->
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } ?: CircularProgressIndicator(color = Color(0xFF38BDF8))
    }
}
