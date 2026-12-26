package com.example.music

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.models.AudioTrack
import com.example.models.PlayerState
import com.example.models.ResourceState
import com.example.models.TrackOrdering
import com.example.theme.LocalCruzeTokens
import com.example.ui.components.AlbumArtView
import com.example.ui.components.formatDurationMs

@Composable
fun MusicLibraryScreen(
    tracks: List<AudioTrack>,
    scanState: ResourceState<List<AudioTrack>>,
    usbState: UsbVolumeState,
    hasStoragePermission: Boolean,
    hasUsbTreeConfigured: Boolean,
    playerState: PlayerState,
    showAlbumArt: Boolean,
    quarantineCount: Int,
    loadAlbumArt: suspend (AudioTrack) -> Bitmap?,
    getCachedAlbumArt: (AudioTrack) -> Bitmap? = { null },
    onRequestPermission: () -> Unit,
    onSelectUsbFolder: () -> Unit,
    onRescanLibrary: () -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>) -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenPlayer: () -> Unit,
    onQuarantineTrack: (AudioTrack) -> Unit,
    onOpenQuarantine: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val currentTrack = playerState.currentTrack

    val tracksByFolder = remember(tracks) {
        tracks.groupBy { it.folderName }
            .mapValues { (_, list) -> TrackOrdering.sortNaturallyByFileName(list) }
    }

    val folderNames = remember(tracksByFolder) {
        tracksByFolder.keys.sortedWith { a, b -> TrackOrdering.compareNatural(a, b) }
    }

    var selectedFolder by remember { mutableStateOf<String?>(null) }
    val foldersListState = rememberLazyListState()
    val tracksListState = rememberLazyListState()
    var hasInitialFolderScroll by remember { mutableStateOf(false) }
    var lastScrolledTrackKey by remember { mutableStateOf<String?>(null) }

    // Mantém sempre uma pasta válida selecionada (prioriza a pasta da música atual ao abrir)
    LaunchedEffect(folderNames, currentTrack?.folderName) {
        when {
            folderNames.isEmpty() -> selectedFolder = null
            selectedFolder == null || selectedFolder !in folderNames -> {
                val playingFolder = currentTrack?.folderName?.takeIf { it in folderNames }
                selectedFolder = playingFolder ?: folderNames.first()
            }
        }
    }

    val activeFolder = selectedFolder?.takeIf { it in folderNames } ?: folderNames.firstOrNull()
    val activeTracks = remember(tracksByFolder, activeFolder) {
        if (activeFolder != null) tracksByFolder[activeFolder].orEmpty() else emptyList()
    }
    val playableTracks = remember(activeTracks) { activeTracks.filterNot { it.isCorrupted } }
    val usbBreadcrumb = (usbState.label ?: "USB 1").uppercase()

    // Rola automaticamente o painel de pastas até a pasta em reprodução ao abrir a biblioteca
    LaunchedEffect(folderNames, activeFolder) {
        if (!hasInitialFolderScroll && folderNames.isNotEmpty() && activeFolder != null) {
            val folderIdx = folderNames.indexOf(activeFolder)
            if (folderIdx >= 0) {
                foldersListState.scrollToItem((folderIdx - 1).coerceAtLeast(0))
                hasInitialFolderScroll = true
            }
        }
    }

    // Rola automaticamente o painel de músicas até a faixa atual (mostrando vizinhas acima e abaixo)
    LaunchedEffect(activeFolder, activeTracks.size, currentTrack?.filePath) {
        if (activeFolder == null || activeTracks.isEmpty()) return@LaunchedEffect
        val currentIdx = currentTrack?.let { ct ->
            activeTracks.indexOfFirst { it.filePath == ct.filePath }
        } ?: -1
        val scrollKey = if (currentIdx >= 0) "$activeFolder#${currentTrack?.filePath}" else activeFolder
        if (lastScrolledTrackKey != scrollKey) {
            if (currentIdx >= 0) {
                tracksListState.scrollToItem((currentIdx - 2).coerceAtLeast(0))
            } else {
                tracksListState.scrollToItem(0)
            }
            lastScrolledTrackKey = scrollKey
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 6.dp)
            .testTag("music_library_screen")
    ) {
        // CABEÇALHO LIMPO: Trilha + Reproduzir pasta + USB + Quarentena + Atualizar
        LibraryHeaderBar(
            usbBreadcrumb = usbBreadcrumb,
            activeFolderName = activeFolder,
            quarantineCount = quarantineCount,
            canPlayFolder = playableTracks.isNotEmpty(),
            onPlayFolder = {
                playableTracks.firstOrNull()?.let { first ->
                    onPlayTrack(first, playableTracks)
                }
            },
            onSelectUsbFolder = onSelectUsbFolder,
            onOpenQuarantine = onOpenQuarantine,
            onRescanLibrary = onRescanLibrary
        )

        HorizontalDivider(thickness = 1.dp, color = tokens.divider.copy(alpha = 0.8f))

        if (!hasStoragePermission && !hasUsbTreeConfigured) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp)
                    .background(tokens.surface.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                    .border(1.dp, tokens.warning.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Autorize leitura de áudio ou selecione a pasta do pendrive USB (memória interna e áudios de GPS são ignorados).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                Button(
                    onClick = onRequestPermission,
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_grant_permission_button")
                ) {
                    Text("Autorizar", color = tokens.backgroundTop)
                }
            }
        }

        if (scanState is ResourceState.Loading) {
            Row(
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = tokens.accentBright,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.library_scanning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }
        }

        // CORPO PRINCIPAL: Painel dividido fixo — Pastas à esquerda | Músicas da pasta à direita
        if (folderNames.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 10.dp)
            ) {
                EmptyLibraryBox(
                    usbConnected = usbState.isConnected || hasUsbTreeConfigured,
                    onSelectUsbFolder = onSelectUsbFolder
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // COLUNA ESQUERDA: Lista de pastas do pendrive em ordem natural
                LazyColumn(
                    state = foldersListState,
                    modifier = Modifier
                        .width(264.dp)
                        .fillMaxHeight()
                        .padding(top = 8.dp, bottom = 8.dp, end = 10.dp)
                        .testTag("library_folders_pane"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(folderNames, key = { it }) { folderName ->
                        val folderTracks = tracksByFolder[folderName].orEmpty()
                        val isSelected = folderName == activeFolder
                        val isPlayingFolder = currentTrack != null && folderTracks.any { it.filePath == currentTrack.filePath }
                        FolderRowItem(
                            folderName = folderName,
                            trackCount = folderTracks.size,
                            isSelected = isSelected,
                            isPlayingFolder = isPlayingFolder,
                            onClick = { selectedFolder = folderName },
                            modifier = Modifier.testTag("library_folder_item_$folderName")
                        )
                    }
                }

                VerticalDivider(
                    modifier = Modifier.fillMaxHeight(),
                    thickness = 1.dp,
                    color = tokens.divider.copy(alpha = 0.8f)
                )

                // COLUNA DIREITA: Músicas da pasta selecionada (nome + artista + duração + quarentena)
                LazyColumn(
                    state = tracksListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(start = 14.dp, top = 8.dp, bottom = 8.dp)
                        .testTag("library_tracks_pane")
                ) {
                    items(activeTracks, key = { it.filePath }) { track ->
                        val isPlayingThis = track.filePath == currentTrack?.filePath
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isPlayingThis) tokens.surfaceElevated.copy(alpha = 0.86f) else Color.Transparent
                                    )
                                    .then(
                                        when {
                                            track.isCorrupted -> Modifier.border(
                                                1.dp,
                                                tokens.error.copy(alpha = 0.7f),
                                                RoundedCornerShape(8.dp)
                                            )
                                            isPlayingThis -> Modifier.border(
                                                1.dp,
                                                tokens.accent.copy(alpha = 0.85f),
                                                RoundedCornerShape(8.dp)
                                            )
                                            else -> Modifier
                                        }
                                    )
                                    .clickable {
                                        val queue = playableTracks.ifEmpty { activeTracks }
                                        onPlayTrack(track, queue)
                                    }
                                    .minimumInteractiveComponentSize()
                                    .padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Barra vertical azul-gelo na esquerda destacando a música atual
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .fillMaxHeight()
                                        .padding(vertical = 6.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(
                                            when {
                                                isPlayingThis -> tokens.accentBright
                                                else -> Color.Transparent
                                            }
                                        )
                                        .then(
                                            if (isPlayingThis) {
                                                Modifier.testTag("library_current_track_bar")
                                            } else {
                                                Modifier
                                            }
                                        )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = if (track.isCorrupted) Icons.Rounded.BrokenImage else Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = when {
                                        track.isCorrupted -> tokens.error
                                        isPlayingThis -> tokens.accentBright
                                        else -> tokens.textSecondary
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = 8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = if (isPlayingThis) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (isPlayingThis) tokens.accentBright else tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isPlayingThis && !track.isCorrupted) {
                                            Text(
                                                text = stringResource(
                                                    if (playerState.isPlaying) {
                                                        R.string.library_badge_playing
                                                    } else {
                                                        R.string.library_badge_paused
                                                    }
                                                ),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = 0.6.sp
                                                ),
                                                color = tokens.backgroundTop,
                                                maxLines = 1,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(tokens.accentBright)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    .testTag("library_current_track_badge")
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (track.isCorrupted) {
                                            "Arquivo corrompido: ${track.corruptedReason ?: "ilegível"}"
                                        } else {
                                            track.artist
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (track.isCorrupted) tokens.error else tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = formatDurationMs(track.durationMs),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = tokens.textSecondary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                IconButton(
                                    onClick = { onQuarantineTrack(track) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = "Enviar para quarentena",
                                        tint = tokens.textMuted
                                    )
                                }
                            }
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = tokens.divider.copy(alpha = 0.5f)
                            )
                        }
                    }
                }
            }
        }

        // MINI-PLAYER INFERIOR
        if (currentTrack != null) {
            LibraryBottomMiniPlayer(
                track = currentTrack,
                isPlaying = playerState.isPlaying,
                showAlbumArt = showAlbumArt,
                loadAlbumArt = loadAlbumArt,
                getCachedAlbumArt = getCachedAlbumArt,
                onOpenPlayer = onOpenPlayer,
                onTogglePlayPause = onTogglePlayPause
            )
        }
    }
}

@Composable
private fun FolderRowItem(
    folderName: String,
    trackCount: Int,
    isSelected: Boolean,
    isPlayingFolder: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) tokens.surfaceElevated.copy(alpha = 0.88f) else Color.Transparent)
            .then(
                if (isSelected) {
                    Modifier.border(1.dp, tokens.accent.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (isSelected) Icons.Rounded.FolderOpen else Icons.Rounded.Folder,
            contentDescription = null,
            tint = when {
                isSelected || isPlayingFolder -> tokens.accentBright
                else -> tokens.textSecondary
            },
            modifier = Modifier.size(21.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folderName,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (isSelected) tokens.textPrimary else tokens.textPrimary.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (trackCount == 1) "1 música" else "$trackCount músicas",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = if (isPlayingFolder) tokens.accentBright else tokens.textSecondary,
                maxLines = 1
            )
        }
        if (isPlayingFolder) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = "Pasta em reprodução",
                tint = tokens.accentBright,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun LibraryHeaderBar(
    usbBreadcrumb: String,
    activeFolderName: String?,
    quarantineCount: Int,
    canPlayFolder: Boolean,
    onPlayFolder: () -> Unit,
    onSelectUsbFolder: () -> Unit,
    onOpenQuarantine: () -> Unit,
    onRescanLibrary: () -> Unit
) {
    val tokens = LocalCruzeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val breadcrumb = buildString {
            append(stringResource(R.string.library_breadcrumb_root))
            append("  >  ")
            append(usbBreadcrumb)
            append("  >  PASTAS")
            if (!activeFolderName.isNullOrBlank()) {
                append("  >  ")
                append(activeFolderName.uppercase())
            }
        }
        Text(
            text = breadcrumb,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.Medium
            ),
            color = tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
                .testTag("library_breadcrumb")
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = onPlayFolder,
                enabled = canPlayFolder,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_play_all_button")
            ) {
                Text(
                    text = stringResource(R.string.library_play_all),
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.8.sp),
                    color = if (canPlayFolder) tokens.textPrimary else tokens.textMuted
                )
            }

            OutlinedButton(
                onClick = onSelectUsbFolder,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_select_usb_button")
            ) {
                Icon(Icons.Rounded.Usb, contentDescription = null, tint = tokens.accentBright, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("USB", color = tokens.textPrimary)
            }

            OutlinedButton(
                onClick = onOpenQuarantine,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_quarantine_button")
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = tokens.textSecondary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("$quarantineCount", color = tokens.textPrimary)
            }

            IconButton(
                onClick = onRescanLibrary,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("library_rescan_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reindexar pendrive USB",
                    tint = tokens.accentBright
                )
            }
        }
    }
}

@Composable
private fun LibraryBottomMiniPlayer(
    track: AudioTrack,
    isPlaying: Boolean,
    showAlbumArt: Boolean,
    loadAlbumArt: suspend (AudioTrack) -> Bitmap?,
    getCachedAlbumArt: (AudioTrack) -> Bitmap? = { null },
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    val tokens = LocalCruzeTokens.current
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = tokens.divider.copy(alpha = 0.85f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .background(tokens.surface.copy(alpha = 0.68f))
                .clickable(onClick = onOpenPlayer)
                .padding(horizontal = 12.dp)
                .testTag("library_mini_player"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                AlbumArtView(
                    track = track,
                    showAlbumArt = showAlbumArt,
                    loadBitmap = loadAlbumArt,
                    getCachedBitmap = getCachedAlbumArt,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                val prefix = stringResource(R.string.library_mini_playing_prefix)
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = tokens.textSecondary, fontWeight = FontWeight.Normal)) {
                            append("$prefix ")
                        }
                        withStyle(SpanStyle(color = tokens.textPrimary, fontWeight = FontWeight.SemiBold)) {
                            append(track.title)
                        }
                        withStyle(SpanStyle(color = tokens.textSecondary, fontWeight = FontWeight.Normal)) {
                            append(" - ${track.artist}")
                        }
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("library_mini_play_pause_button")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_play_pause),
                    tint = tokens.textPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryBox(
    usbConnected: Boolean,
    onSelectUsbFolder: () -> Unit
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.surface.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
            .border(1.dp, tokens.border.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = if (usbConnected) {
                stringResource(R.string.library_empty)
            } else {
                "Conecte um pendrive USB ou selecione a pasta de músicas do USB"
            },
            style = MaterialTheme.typography.titleMedium,
            color = tokens.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "A memória interna da central e arquivos de voz do GPS são ignorados automaticamente.",
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textMuted
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onSelectUsbFolder,
            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("library_empty_select_usb_button")
        ) {
            Icon(Icons.Rounded.Usb, contentDescription = null, tint = tokens.backgroundTop)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Selecionar Pendrive USB", color = tokens.backgroundTop)
        }
    }
}
