package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.models.AudioTrack
import com.example.theme.LocalCruzeTokens

@Composable
fun AlbumArtView(
    track: AudioTrack?,
    showAlbumArt: Boolean,
    loadBitmap: suspend (AudioTrack) -> Bitmap?,
    modifier: Modifier = Modifier,
    getCachedBitmap: (AudioTrack) -> Bitmap? = { null }
) {
    val tokens = LocalCruzeTokens.current
    var bitmap by remember(track?.filePath, showAlbumArt) {
        mutableStateOf(
            if (track != null && showAlbumArt) getCachedBitmap(track) else null
        )
    }
    val imageBitmap = remember(bitmap) {
        bitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
    }

    LaunchedEffect(track?.filePath, showAlbumArt) {
        if (track == null || !showAlbumArt) {
            bitmap = null
        } else if (bitmap == null || bitmap?.isRecycled == true) {
            bitmap = loadBitmap(track)
        }
    }

    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(tokens.surface)
            .border(1.dp, tokens.border.copy(alpha = 0.8f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (!showAlbumArt || track == null) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = stringResource(R.string.cd_album_art),
                tint = tokens.textMuted,
                modifier = Modifier.size(48.dp)
            )
        } else if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = stringResource(R.string.cd_album_art),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.ic_album_placeholder),
                contentDescription = stringResource(R.string.cd_album_art),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
