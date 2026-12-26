package com.example.apps

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.models.AppSortOrder
import com.example.models.LauncherAppInfo
import com.example.models.ShortcutConfig
import com.example.models.ShortcutKind
import com.example.models.ShortcutSlot
import com.example.navigation.CruzeRoutes
import com.example.theme.LocalCruzeTokens

private data class BuiltInModuleTile(
    val title: String,
    val route: String,
    val icon: ImageVector,
    val testTag: String
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppsDrawerScreen(
    installedApps: List<LauncherAppInfo>,
    sortOrder: AppSortOrder,
    showHiddenApps: Boolean,
    loadAppIconBitmap: suspend (String) -> Bitmap?,
    onChangeSortOrder: (AppSortOrder) -> Unit,
    onToggleShowHidden: () -> Unit,
    onRefreshApps: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onNavigateRoute: (String) -> Unit,
    onTogglePinned: (LauncherAppInfo) -> Unit,
    onToggleHidden: (LauncherAppInfo) -> Unit,
    onAssignShortcut: (ShortcutConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    var selectedAppForOptions by remember { mutableStateOf<LauncherAppInfo?>(null) }

    val builtInModules = remember {
        listOf(
            BuiltInModuleTile("Player", CruzeRoutes.PLAYER, Icons.Rounded.MusicNote, "drawer_module_player"),
            BuiltInModuleTile("Biblioteca", CruzeRoutes.LIBRARY, Icons.Rounded.LibraryMusic, "drawer_module_library"),
            BuiltInModuleTile("Mapa GPS", CruzeRoutes.GPS_MAP, Icons.Rounded.Map, "drawer_module_gps_map"),
            BuiltInModuleTile("Telemetria", CruzeRoutes.TELEMETRY, Icons.Rounded.Speed, "drawer_module_telemetry"),
            BuiltInModuleTile("Quarentena", CruzeRoutes.QUARANTINE, Icons.Rounded.Shield, "drawer_module_quarantine"),
            BuiltInModuleTile("Configurações", CruzeRoutes.SETTINGS, Icons.Rounded.Settings, "drawer_module_settings")
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 10.dp)
            .testTag("apps_drawer_screen")
    ) {
        // Barra de ferramentas da gaveta
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.apps_title),
                style = MaterialTheme.typography.labelLarge,
                color = tokens.textPrimary
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppSortOrder.entries.forEach { order ->
                    val active = order == sortOrder
                    OutlinedButton(
                        onClick = { onChangeSortOrder(order) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(
                            text = order.label,
                            color = if (active) tokens.accentBright else tokens.textSecondary
                        )
                    }
                }

                IconButton(
                    onClick = onToggleShowHidden,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (showHiddenApps) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = "Exibir ocultos",
                        tint = if (showHiddenApps) tokens.accentBright else tokens.textMuted
                    )
                }

                IconButton(
                    onClick = onRefreshApps,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Atualizar aplicativos",
                        tint = tokens.textSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 138.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(builtInModules, key = { it.route }) { mod ->
                Column(
                    modifier = Modifier
                        .height(114.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.surface)
                        .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
                        .combinedClickable(
                            onClick = { onNavigateRoute(mod.route) },
                            onLongClick = { onNavigateRoute(mod.route) }
                        )
                        .padding(12.dp)
                        .testTag(mod.testTag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = mod.icon,
                        contentDescription = mod.title,
                        tint = tokens.accentBright,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = mod.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            items(installedApps, key = { it.packageName }) { app ->
                var iconBitmap by remember(app.packageName) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(app.packageName) {
                    iconBitmap = loadAppIconBitmap(app.packageName)
                }
                Box(
                    modifier = Modifier
                        .height(114.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (app.isHidden) tokens.surface.copy(alpha = 0.45f) else tokens.surface)
                        .border(
                            1.dp,
                            if (app.isPinned) tokens.accent else tokens.border,
                            RoundedCornerShape(12.dp)
                        )
                        .combinedClickable(
                            onClick = { onLaunchApp(app.packageName) },
                            onLongClick = { selectedAppForOptions = app }
                        )
                        .padding(12.dp)
                        .testTag("drawer_app_${app.packageName}")
                ) {
                    if (app.isPinned) {
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = "Fixado",
                            tint = tokens.accentBright,
                            modifier = Modifier
                                .size(16.dp)
                                .align(Alignment.TopEnd)
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        val bmp = iconBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = app.label,
                                modifier = Modifier.size(40.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = app.label,
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    selectedAppForOptions?.let { app ->
        AlertDialog(
            onDismissRequest = { selectedAppForOptions = null },
            containerColor = tokens.surfaceElevated,
            title = {
                Text(app.label, color = tokens.textPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Escolha uma ação para este aplicativo na central:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                    Button(
                        onClick = {
                            onTogglePinned(app)
                            selectedAppForOptions = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.surface),
                        modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                    ) {
                        Text(if (app.isPinned) "Desafixar aplicativo" else "Fixar no topo", color = tokens.textPrimary)
                    }
                    Button(
                        onClick = {
                            onToggleHidden(app)
                            selectedAppForOptions = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.surface),
                        modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                    ) {
                        Text(if (app.isHidden) "Exibir na gaveta" else "Ocultar da gaveta", color = tokens.textPrimary)
                    }
                    ShortcutSlot.entries.chunked(2).forEach { rowSlots ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowSlots.forEach { slot ->
                                Button(
                                    onClick = {
                                        onAssignShortcut(
                                            ShortcutConfig(
                                                slot = slot,
                                                kind = ShortcutKind.INSTALLED_APP,
                                                customLabel = app.label.take(12),
                                                targetPackageName = app.packageName
                                            )
                                        )
                                        selectedAppForOptions = null
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Text(slot.defaultLabel, color = tokens.backgroundTop, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedAppForOptions = null }) {
                    Text("Fechar", color = tokens.textSecondary)
                }
            }
        )
    }
}
