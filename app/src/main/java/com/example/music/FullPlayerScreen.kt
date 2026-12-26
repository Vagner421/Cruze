package com.example.music

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.models.AudioTrack
import com.example.models.LauncherSettings
import com.example.models.PlayerState
import com.example.models.RepeatMode
import com.example.theme.LocalCruzeTokens
import com.example.ui.components.AlbumArtView
import com.example.ui.components.WaveformVisualizer
import com.example.ui.components.formatDurationMs

@Composable
fun FullPlayerScreen(
    playerState: PlayerState,
    settings: LauncherSettings,
    loadAlbumArt: suspend (AudioTrack) -> Bitmap?,
    getCachedAlbumArt: (AudioTrack) -> Bitmap? = { null },
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 8.dp)
            .testTag("full_player_screen")
    ) {
        val isCompactHeight = maxHeight < 380.dp
        val heroArtSize = when {
            maxHeight >= 520.dp -> 268.dp
            maxHeight >= 430.dp -> 236.dp
            maxHeight >= 360.dp -> 206.dp
            else -> 174.dp
        }
        val track = playerState.currentTrack

        Column(modifier = Modifier.fillMaxSize()) {
            // Cabeçalho limpo: TOCANDO AGORA centralizado + botões discretos EQ e Pastas
            NowPlayingTopHeader(
                onOpenLibrary = onOpenLibrary,
                onOpenEqualizer = onOpenEqualizer
            )

            if (track == null) {
                EmptyPlayerStage(
                    onOpenLibrary = onOpenLibrary,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // COLUNA ESQUERDA: Capa ampliada + Título/Artista/Álbum centralizados + Favorito / Repetir
                    PlayerArtworkAndMetaColumn(
                        track = track,
                        isPlaying = playerState.isPlaying,
                        repeatMode = playerState.repeatMode,
                        showAlbumArt = settings.showAlbumArt,
                        artSize = heroArtSize,
                        isCompactHeight = isCompactHeight,
                        loadAlbumArt = loadAlbumArt,
                        getCachedAlbumArt = getCachedAlbumArt,
                        onCycleRepeat = onCycleRepeat,
                        modifier = Modifier
                            .weight(0.37f)
                            .fillMaxHeight()
                    )

                    // COLUNA DIREITA: Slider de progresso amplo + Controles grandes + Ondas sonoras (sem cards de EQ ou A Seguir)
                    PlayerTransportAndWaveColumn(
                        playerState = playerState,
                        isCompactHeight = isCompactHeight,
                        onTogglePlayPause = onTogglePlayPause,
                        onSeekTo = onSeekTo,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onDismissBanner = onDismissBanner,
                        modifier = Modifier
                            .weight(0.63f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingTopHeader(
    onOpenLibrary: () -> Unit,
    onOpenEqualizer: () -> Unit
) {
    val tokens = LocalCruzeTokens.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.now_playing_header),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(142.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(tokens.accentBright)
                )
            }

            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tokens.surface.copy(alpha = 0.65f))
                        .border(1.dp, tokens.border.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenEqualizer)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("player_open_eq_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = stringResource(R.string.cd_open_equalizer),
                        tint = tokens.accentBright,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.player_open_eq),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.textPrimary
                    )
                }

                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tokens.surface.copy(alpha = 0.65f))
                        .border(1.dp, tokens.border.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenLibrary)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("player_open_library_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = stringResource(R.string.cd_open_library),
                        tint = tokens.accentBright,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.player_open_folders),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.textPrimary
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = tokens.divider.copy(alpha = 0.75f))
    }
}

@Composable
private fun PlayerArtworkAndMetaColumn(
    track: AudioTrack,
    isPlaying: Boolean,
    repeatMode: RepeatMode,
    showAlbumArt: Boolean,
    artSize: Dp,
    isCompactHeight: Boolean,
    loadAlbumArt: suspend (AudioTrack) -> Bitmap?,
    getCachedAlbumArt: (AudioTrack) -> Bitmap? = { null },
    onCycleRepeat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val glowBrush = remember(tokens.accentGlow) {
        Brush.radialGradient(listOf(tokens.accentGlow, Color.Transparent))
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(artSize + 12.dp)
                .clip(RoundedCornerShape(20.dp))
                .then(
                    if (isPlaying) Modifier.background(glowBrush) else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            AlbumArtView(
                track = track,
                showAlbumArt = showAlbumArt,
                loadBitmap = loadAlbumArt,
                getCachedBitmap = getCachedAlbumArt,
                modifier = Modifier
                    .size(artSize)
                    .clip(RoundedCornerShape(16.dp))
                    .testTag("player_hero_album_art")
            )
        }

        Spacer(modifier = Modifier.height(if (isCompactHeight) 10.dp else 16.dp))

        Text(
            text = track.title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = if (isCompactHeight) 20.sp else 24.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = tokens.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(3.dp))

        Text(
            text = track.artist,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = if (isCompactHeight) 14.sp else 16.sp
            ),
            color = tokens.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = track.album,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = if (isCompactHeight) 13.sp else 14.sp
            ),
            color = tokens.textMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(if (isCompactHeight) 8.dp else 14.dp))

        IconButton(
            onClick = onCycleRepeat,
            modifier = Modifier
                .size(48.dp)
                .testTag("player_repeat_button")
        ) {
            Icon(
                imageVector = if (repeatMode == RepeatMode.ONE) {
                    Icons.Rounded.RepeatOne
                } else {
                    Icons.Rounded.Repeat
                },
                contentDescription = stringResource(R.string.cd_repeat),
                tint = if (repeatMode != RepeatMode.OFF) tokens.accentBright else tokens.textSecondary,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun PlayerTransportAndWaveColumn(
    playerState: PlayerState,
    isCompactHeight: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = modifier.padding(end = 8.dp),
        verticalArrangement = Arrangement.Center
    ) {
        if (playerState.statusBanner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
                    .background(tokens.warning.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                    .border(1.dp, tokens.warning.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = tokens.warning,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = playerState.statusBanner,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = onDismissBanner) {
                    Text("OK", color = tokens.warning)
                }
            }
        }

        // Barra de progresso em largura total + tempos nas extremidades
        val duration = playerState.durationMs.coerceAtLeast(1L)
        val progress = (playerState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
        Slider(
            value = progress,
            onValueChange = { onSeekTo((it * duration).toLong()) },
            colors = SliderDefaults.colors(
                thumbColor = tokens.textPrimary,
                activeTrackColor = tokens.textPrimary.copy(alpha = 0.9f),
                inactiveTrackColor = tokens.border.copy(alpha = 0.7f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_progress_slider")
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDurationMs(playerState.positionMs),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 14.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = tokens.textSecondary
            )
            Text(
                text = formatDurationMs(playerState.durationMs),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 14.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = tokens.textSecondary
            )
        }

        Spacer(modifier = Modifier.height(if (isCompactHeight) 22.dp else 36.dp))

        // Linha centralizada com controles de transporte à esquerda e ondas sonoras à direita (estilo da imagem)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isCompactHeight) 14.dp else 20.dp)
            ) {
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("player_prev_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_previous_track),
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(if (isCompactHeight) 36.dp else 42.dp)
                    )
                }

                val playSize = if (isCompactHeight) 68.dp else 80.dp
                Box(
                    modifier = Modifier
                        .size(playSize)
                        .clip(CircleShape)
                        .background(tokens.playDiscSurface)
                        .clickable(onClick = onTogglePlayPause)
                        .testTag("player_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = tokens.playDiscContent,
                        modifier = Modifier.size(if (isCompactHeight) 36.dp else 42.dp)
                    )
                }

                IconButton(
                    onClick = onNext,
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("player_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.cd_next_track),
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(if (isCompactHeight) 36.dp else 42.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(if (isCompactHeight) 18.dp else 28.dp))

            WaveformVisualizer(
                isPlaying = playerState.isPlaying,
                height = if (isCompactHeight) 52.dp else 70.dp,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun EmptyPlayerStage(
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .width(520.dp)
                .background(tokens.surface.copy(alpha = 0.86f), RoundedCornerShape(18.dp))
                .border(1.dp, tokens.border, RoundedCornerShape(18.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.LibraryMusic,
                contentDescription = null,
                tint = tokens.accentBright,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.player_empty_title),
                style = MaterialTheme.typography.headlineSmall,
                color = tokens.textPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.player_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            OutlinedButton(
                onClick = onOpenLibrary,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("Abrir Pastas do Pendrive", color = tokens.accentBright)
            }
        }
    }
}
