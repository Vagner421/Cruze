package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.telemetry.AlertSeverity
import com.example.telemetry.VehicleAlertTarget
import com.example.telemetry.VehicleAlertType
import com.example.telemetry.VehicleHealthAlert
import com.example.theme.LocalCruzeTokens

@Composable
fun HomeAlertBanner(
    alerts: List<VehicleHealthAlert>,
    onDismiss: (VehicleAlertType) -> Unit,
    onOpenTarget: (VehicleAlertTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    if (alerts.isEmpty()) return

    val tokens = LocalCruzeTokens.current
    var selectedIndex by remember(alerts.size) { mutableIntStateOf(0) }
    val safeIndex = selectedIndex.coerceIn(0, alerts.lastIndex)
    val activeAlert = alerts[safeIndex]

    val isCritical = activeAlert.severity == AlertSeverity.CRITICAL
    val accentColor = if (isCritical) tokens.error else tokens.warning
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .widthIn(min = 290.dp, max = 610.dp)
            .clip(shape)
            .background(tokens.surfaceElevated.copy(alpha = 0.94f))
            .border(1.2.dp, accentColor.copy(alpha = if (isCritical) 0.85f else 0.72f), shape)
            .padding(end = 4.dp)
            .testTag("home_alert_card"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .clip(RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp))
                .clickable { onOpenTarget(activeAlert.target) }
                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                .testTag("home_alert_content"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = alertIconFor(activeAlert),
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(modifier = Modifier.weight(1f, fill = false)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = activeAlert.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = activeAlert.valueLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = accentColor,
                        maxLines = 1,
                        modifier = Modifier.testTag("home_alert_value")
                    )
                }
                Text(
                    text = activeAlert.message,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (alerts.size > 1) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { selectedIndex = (safeIndex + 1) % alerts.size }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("home_alert_cycle_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${safeIndex + 1}/${alerts.size}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    ),
                    color = accentColor
                )
            }
        } else {
            Spacer(modifier = Modifier.width(2.dp))
        }

        IconButton(
            onClick = { onDismiss(activeAlert.type) },
            modifier = Modifier
                .size(48.dp)
                .testTag("home_alert_dismiss_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cd_dismiss_alert),
                tint = tokens.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun alertIconFor(alert: VehicleHealthAlert): ImageVector = when (alert.type) {
    VehicleAlertType.FUEL_LOW,
    VehicleAlertType.FUEL_TRIM_OUT_OF_RANGE -> Icons.Rounded.LocalGasStation
    VehicleAlertType.COOLANT_OVERHEAT,
    VehicleAlertType.COOLANT_COLD_THERMOSTAT,
    VehicleAlertType.OIL_OVERHEAT,
    VehicleAlertType.INTAKE_AIR_HOT -> Icons.Rounded.Thermostat
    VehicleAlertType.BATTERY_VOLTAGE_LOW,
    VehicleAlertType.BATTERY_VOLTAGE_HIGH -> Icons.Rounded.BatteryAlert
    VehicleAlertType.RPM_HIGH -> Icons.Rounded.Speed
    VehicleAlertType.MIL_ON -> Icons.Rounded.ErrorOutline
}
