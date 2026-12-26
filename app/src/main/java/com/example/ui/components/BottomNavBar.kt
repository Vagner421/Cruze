package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.models.ShortcutConfig
import com.example.models.ShortcutKind
import com.example.navigation.CruzeRoutes
import com.example.theme.LocalCruzeTokens

@Composable
fun BottomNavBar(
    currentRoute: String,
    shortcut1: ShortcutConfig,
    shortcut2: ShortcutConfig,
    shortcut3: ShortcutConfig,
    shortcut4: ShortcutConfig,
    onNavigateHome: () -> Unit,
    onNavigateApps: () -> Unit,
    onTriggerShortcut1: () -> Unit,
    onTriggerShortcut2: () -> Unit,
    onTriggerShortcut3: () -> Unit,
    onTriggerShortcut4: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current

    val isAppsActive = currentRoute == CruzeRoutes.APPS
    val isHomeActive = currentRoute == CruzeRoutes.HOME

    val navShape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, bottom = 14.dp)
            .testTag("bottom_nav_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp)
                .clip(navShape)
                .background(tokens.navBarBackground.copy(alpha = 0.20f))
                .border(1.dp, tokens.border.copy(alpha = 0.48f), navShape)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1 & 2: Apenas Apps e Home fixos com ícones
            MinimalNavIconSlot(
                label = stringResource(R.string.nav_apps),
                icon = Icons.Rounded.Apps,
                isActive = isAppsActive,
                onClick = onNavigateApps,
                testTag = "nav_apps_button",
                modifier = Modifier.weight(1f)
            )

            MinimalNavIconSlot(
                label = stringResource(R.string.nav_home),
                icon = if (isHomeActive) Icons.Rounded.Home else Icons.Outlined.Home,
                isActive = isHomeActive,
                onClick = onNavigateHome,
                testTag = "nav_home_button",
                modifier = Modifier.weight(1f)
            )

            // 3 a 6: Todos configuráveis de atalho, sem ícones, exibindo apenas o nome do app/função
            MinimalNavTextShortcutSlot(
                label = shortcut1.displayLabel(),
                isActive = isShortcutActive(shortcut1, currentRoute),
                onClick = onTriggerShortcut1,
                testTag = "nav_shortcut_1_button",
                modifier = Modifier.weight(1f)
            )

            MinimalNavTextShortcutSlot(
                label = shortcut2.displayLabel(),
                isActive = isShortcutActive(shortcut2, currentRoute),
                onClick = onTriggerShortcut2,
                testTag = "nav_shortcut_2_button",
                modifier = Modifier.weight(1f)
            )

            MinimalNavTextShortcutSlot(
                label = shortcut3.displayLabel(),
                isActive = isShortcutActive(shortcut3, currentRoute),
                onClick = onTriggerShortcut3,
                testTag = "nav_shortcut_3_button",
                modifier = Modifier.weight(1f)
            )

            MinimalNavTextShortcutSlot(
                label = shortcut4.displayLabel(),
                isActive = isShortcutActive(shortcut4, currentRoute),
                onClick = onTriggerShortcut4,
                testTag = "nav_shortcut_4_button",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MinimalNavIconSlot(
    label: String,
    icon: ImageVector,
    isActive: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val contentColor = if (isActive) tokens.accentBright else tokens.textSecondary
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(60.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (isActive) {
                    Modifier
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    tokens.accentGlow.copy(alpha = 0.44f),
                                    tokens.accentGlow.copy(alpha = 0.14f)
                                ),
                                radius = 140f
                            )
                        )
                        .border(1.dp, tokens.accent.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                } else {
                    Modifier.background(tokens.surface.copy(alpha = 0.20f))
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = tokens.accent),
                role = Role.Tab,
                onClick = onClick
            )
            .semantics { contentDescription = label }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(31.dp)
        )
    }
}

@Composable
private fun MinimalNavTextShortcutSlot(
    label: String,
    isActive: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val contentColor = if (isActive) tokens.accentBright else tokens.textPrimary
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(60.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (isActive) {
                    Modifier
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    tokens.accentGlow.copy(alpha = 0.44f),
                                    tokens.accentGlow.copy(alpha = 0.14f)
                                ),
                                radius = 140f
                            )
                        )
                        .border(1.dp, tokens.accent.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                } else {
                    Modifier.background(tokens.surface.copy(alpha = 0.20f))
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = tokens.accent),
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = 8.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp
            ),
            color = contentColor,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun isShortcutActive(config: ShortcutConfig, currentRoute: String): Boolean {
    return when (config.kind) {
        ShortcutKind.SETTINGS -> currentRoute.startsWith(CruzeRoutes.SETTINGS)
        ShortcutKind.TELEMETRY -> currentRoute == CruzeRoutes.TELEMETRY ||
            currentRoute == CruzeRoutes.TELEMETRY_FUEL ||
            currentRoute == CruzeRoutes.OBD_CONFIG
        ShortcutKind.PLAYER -> currentRoute == CruzeRoutes.PLAYER ||
            currentRoute == CruzeRoutes.EQUALIZER ||
            currentRoute == CruzeRoutes.LIBRARY ||
            currentRoute == CruzeRoutes.QUARANTINE
        ShortcutKind.EQUALIZER -> currentRoute == CruzeRoutes.EQUALIZER
        ShortcutKind.LIBRARY -> currentRoute == CruzeRoutes.LIBRARY || currentRoute == CruzeRoutes.QUARANTINE
        else -> false
    }
}
