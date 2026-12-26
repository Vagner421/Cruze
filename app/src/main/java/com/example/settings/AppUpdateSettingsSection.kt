package com.example.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.theme.LocalCruzeTokens
import com.example.update.AppReleaseInfo
import com.example.update.AppUpdateState
import java.util.Locale

@Composable
internal fun AppUpdateSettingsSection(
    repoSlug: String,
    currentVersionName: String,
    currentVersionCode: Long,
    updateState: AppUpdateState,
    onRepoSlugChanged: (String) -> Unit,
    onCheckForUpdate: (String) -> Unit,
    onDownloadAndInstall: (AppReleaseInfo) -> Unit,
    onInstallPending: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    onCancelDownload: () -> Unit,
    onDismissState: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val keyboard = LocalSoftwareKeyboardController.current
    var draftRepo by remember { mutableStateOf(repoSlug) }

    LaunchedEffect(repoSlug) {
        if (draftRepo.isBlank() && repoSlug.isNotBlank()) {
            draftRepo = repoSlug
        }
    }

    val isBusy = updateState is AppUpdateState.Checking || updateState is AppUpdateState.Downloading

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag("settings_update_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = "Atualização do aplicativo",
                    tint = tokens.accentBright,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Atualização pela rede (GitHub Releases)",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "Versão instalada: v$currentVersionName ($currentVersionCode) • Verificação manual",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = draftRepo,
                onValueChange = { value ->
                    draftRepo = value
                },
                label = { Text("Repositório GitHub (usuario/repositorio)") },
                placeholder = { Text("ex: seunome/cruze-launcher") },
                singleLine = true,
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        keyboard?.hide()
                        val trimmed = draftRepo.trim()
                        onRepoSlugChanged(trimmed)
                        if (!isBusy) onCheckForUpdate(trimmed)
                    }
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.accentBright,
                    unfocusedBorderColor = tokens.border,
                    focusedTextColor = tokens.textPrimary,
                    unfocusedTextColor = tokens.textPrimary,
                    focusedLabelColor = tokens.accentBright,
                    unfocusedLabelColor = tokens.textSecondary,
                    cursorColor = tokens.accentBright
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_update_repo_input")
            )

            Button(
                onClick = {
                    keyboard?.hide()
                    onCheckForUpdate(draftRepo)
                },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.accent,
                    contentColor = tokens.backgroundTop
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 52.dp)
                    .testTag("settings_check_update_button")
            ) {
                if (updateState is AppUpdateState.Checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = tokens.backgroundTop
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verificando…")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verificar atualização")
                }
            }
        }

        when (val state = updateState) {
            AppUpdateState.Idle,
            AppUpdateState.Checking -> Unit

            is AppUpdateState.UpToDate -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.surfaceElevated, RoundedCornerShape(8.dp))
                        .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("settings_update_up_to_date"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = tokens.accentBright,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Aplicativo atualizado (v${state.currentVersion}). Última release: ${state.checkedTag}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            is AppUpdateState.UpdateAvailable -> {
                val info = state.info
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.accentGlow, RoundedCornerShape(8.dp))
                        .border(1.dp, tokens.accent, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("settings_update_available"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Nova versão disponível: ${info.tagName}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = tokens.accentBright
                                )
                                if (info.isPreRelease) {
                                    Text(
                                        text = "PRE-RELEASE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = tokens.warning,
                                        modifier = Modifier
                                            .background(tokens.surfaceElevated, RoundedCornerShape(4.dp))
                                            .border(1.dp, tokens.warning, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                            .testTag("settings_update_prerelease_badge")
                                    )
                                }
                            }
                            Text(
                                text = buildString {
                                    append(info.apkName)
                                    if (info.apkSizeBytes > 0L) {
                                        append(" • ")
                                        append(formatMb(info.apkSizeBytes))
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary
                            )
                        }
                        Button(
                            onClick = { onDownloadAndInstall(info) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.accentBright,
                                contentColor = tokens.backgroundTop
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_download_update_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Baixar e instalar")
                        }
                    }
                    if (info.releaseNotes.isNotBlank()) {
                        Text(
                            text = info.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textPrimary,
                            maxLines = 4
                        )
                    }
                }
            }

            is AppUpdateState.Downloading -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.surfaceElevated, RoundedCornerShape(8.dp))
                        .border(1.dp, tokens.accent, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("settings_update_downloading"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Baixando ${state.info.tagName}…",
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.textPrimary
                            )
                            val sizeLabel = if (state.totalBytes > 0L) {
                                "${formatMb(state.bytesDownloaded)} / ${formatMb(state.totalBytes)} (${(state.progressFraction * 100).toInt()}%)"
                            } else {
                                formatMb(state.bytesDownloaded)
                            }
                            Text(
                                text = sizeLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary
                            )
                        }
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_cancel_update_button")
                        ) {
                            Text("Cancelar", color = tokens.textPrimary)
                        }
                    }
                    if (state.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { state.progressFraction },
                            color = tokens.accentBright,
                            trackColor = tokens.border,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            color = tokens.accentBright,
                            trackColor = tokens.border,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
            }

            is AppUpdateState.NeedsInstallPermission -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.surfaceElevated, RoundedCornerShape(8.dp))
                        .border(1.dp, tokens.warning, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("settings_update_needs_permission"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = tokens.warning,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Autorize \"Instalar apps desconhecidos\" para concluir a instalação da versão ${state.info.tagName}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onOpenInstallPermission,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.warning,
                                contentColor = tokens.backgroundTop
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Permitir instalação")
                        }
                        OutlinedButton(
                            onClick = onInstallPending,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Instalar agora", color = tokens.textPrimary)
                        }
                    }
                }
            }

            is AppUpdateState.ReadyToInstall -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.surfaceElevated, RoundedCornerShape(8.dp))
                        .border(1.dp, tokens.accentBright, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("settings_update_ready"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.InstallMobile,
                        contentDescription = null,
                        tint = tokens.accentBright,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "APK ${state.info.tagName} pronto para instalar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onInstallPending,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Instalar novamente", color = tokens.accentBright)
                    }
                }
            }

            is AppUpdateState.Error -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.surfaceElevated, RoundedCornerShape(8.dp))
                        .border(1.dp, tokens.error, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("settings_update_error"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = tokens.error,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onDismissState,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Fechar", color = tokens.textSecondary)
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.getDefault(), "%.1f MB", mb)
}
