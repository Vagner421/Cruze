package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.models.LauncherSettings
import com.example.models.SensorHealthState
import com.example.models.TelemetrySnapshot
import com.example.telemetry.AlertPreferences
import com.example.telemetry.AlertSeverity
import com.example.telemetry.CruzeHealthAlertManager
import com.example.telemetry.VehicleAlertTarget
import com.example.telemetry.VehicleAlertType
import com.example.telemetry.VehicleHealthAlert
import com.example.theme.CruzeLauncherTheme
import com.example.ui.components.HomeAlertBanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1024dp-h600dp-land")
class CruzeHealthAlertTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun connectedSnapshot(
        coolantTempCelsius: Int? = 96,
        engineOilTempCelsius: Int? = 95,
        fuelLevelPercent: Float? = 55f,
        engineRpm: Float? = 850f,
        speedKmh: Float? = 0f,
        controlModuleVoltage: Float? = 13.8f,
        batteryVoltage: Float? = null,
        longTermFuelTrimPercent: Float? = 2f,
        shortTermFuelTrimPercent: Float? = 0f,
        intakeAirTempCelsius: Int? = 32,
        engineRunTimeSeconds: Int? = 900,
        milOn: Boolean? = false,
        dtcCount: Int? = 0,
        healthState: SensorHealthState = SensorHealthState.CONNECTED
    ) = TelemetrySnapshot(
        healthState = healthState,
        coolantTempCelsius = coolantTempCelsius,
        engineOilTempCelsius = engineOilTempCelsius,
        fuelLevelPercent = fuelLevelPercent,
        engineRpm = engineRpm,
        speedKmh = speedKmh,
        controlModuleVoltage = controlModuleVoltage,
        batteryVoltage = batteryVoltage,
        longTermFuelTrimPercent = longTermFuelTrimPercent,
        shortTermFuelTrimPercent = shortTermFuelTrimPercent,
        intakeAirTempCelsius = intakeAirTempCelsius,
        engineRunTimeSeconds = engineRunTimeSeconds,
        milOn = milOn,
        dtcCount = dtcCount
    )

    @Test
    fun `disconnected telemetry emits zero alerts`() {
        val manager = CruzeHealthAlertManager()
        val alerts = manager.evaluate(
            connectedSnapshot(
                healthState = SensorHealthState.UNAVAILABLE,
                coolantTempCelsius = 120,
                fuelLevelPercent = 4f,
                milOn = true,
                dtcCount = 2
            )
        )
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun `cruze 1_8 coolant stays normal at 105-108C, warns at 110C, escalates at 115C and restores dismissed`() {
        val manager = CruzeHealthAlertManager()

        assertTrue(manager.evaluate(connectedSnapshot(coolantTempCelsius = 105)).isEmpty())
        assertTrue(manager.evaluate(connectedSnapshot(coolantTempCelsius = 108)).isEmpty())

        val warn = manager.evaluate(connectedSnapshot(coolantTempCelsius = 110))
        assertEquals(1, warn.size)
        assertEquals(VehicleAlertType.COOLANT_OVERHEAT, warn[0].type)
        assertEquals(AlertSeverity.WARNING, warn[0].severity)

        // Histerese: em 108C continua ativo até baixar de 107C
        assertEquals(1, manager.evaluate(connectedSnapshot(coolantTempCelsius = 108)).size)

        // Ao fechar aviso em WARNING, fica silenciado enquanto permanecer WARNING
        assertTrue(manager.dismiss(VehicleAlertType.COOLANT_OVERHEAT).isEmpty())
        assertTrue(manager.evaluate(connectedSnapshot(coolantTempCelsius = 111)).isEmpty())

        // Reexibir avisos fechados restaura o alerta ainda ativo
        assertEquals(1, manager.clearDismissed().size)

        // Fecha novamente e escala para CRITICAL (>= 115C) -> reaparece automaticamente
        assertTrue(manager.dismiss(VehicleAlertType.COOLANT_OVERHEAT).isEmpty())
        val critical = manager.evaluate(connectedSnapshot(coolantTempCelsius = 115))
        assertEquals(1, critical.size)
        assertEquals(AlertSeverity.CRITICAL, critical[0].severity)

        // Normaliza abaixo de 107C -> limpa silenciamento; se subir de novo para 110C alerta novamente
        assertTrue(manager.evaluate(connectedSnapshot(coolantTempCelsius = 104)).isEmpty())
        assertEquals(1, manager.evaluate(connectedSnapshot(coolantTempCelsius = 110)).size)
    }

    @Test
    fun `fuel low default warns at 10 percent, critical at 5 percent and honors custom preferences`() {
        val manager = CruzeHealthAlertManager()

        // 15% e 11% agora são silenciosos no novo padrão (10% / 5%)
        assertTrue(manager.evaluate(connectedSnapshot(fuelLevelPercent = 15f)).isEmpty())
        assertTrue(manager.evaluate(connectedSnapshot(fuelLevelPercent = 11f)).isEmpty())

        val warn = manager.evaluate(connectedSnapshot(fuelLevelPercent = 10f))
        assertEquals(1, warn.size)
        assertEquals(VehicleAlertType.FUEL_LOW, warn[0].type)
        assertEquals(AlertSeverity.WARNING, warn[0].severity)
        assertEquals(VehicleAlertTarget.FUEL, warn[0].target)
        assertEquals("10%", warn[0].valueLabel)

        val crit = manager.evaluate(connectedSnapshot(fuelLevelPercent = 5f))
        assertEquals(1, crit.size)
        assertEquals(AlertSeverity.CRITICAL, crit[0].severity)
        assertEquals("5%", crit[0].valueLabel)

        // Histerese: em 12% ainda mantém aviso; acima de 13% normaliza
        assertEquals(1, manager.evaluate(connectedSnapshot(fuelLevelPercent = 12f)).size)
        assertTrue(manager.evaluate(connectedSnapshot(fuelLevelPercent = 14f)).isEmpty())

        // Preferência customizada via aba Alertas
        val customPrefs = AlertPreferences(fuelWarningPercent = 18, fuelCriticalPercent = 8)
        assertEquals(1, manager.evaluate(connectedSnapshot(fuelLevelPercent = 17f), customPrefs).size)
        assertEquals(
            AlertSeverity.CRITICAL,
            manager.evaluate(connectedSnapshot(fuelLevelPercent = 8f), customPrefs).single().severity
        )
    }

    @Test
    fun `battery alert defaults to critical running under 11_8V after 3 consecutive readings and ignores mild or off`() {
        val manager = CruzeHealthAlertManager()

        // Tensão moderada ou baixa com motor desligado NÃO gera alerta por padrão
        assertTrue(manager.evaluate(connectedSnapshot(engineRpm = 1500f, controlModuleVoltage = 12.3f)).isEmpty())
        assertTrue(manager.evaluate(connectedSnapshot(engineRpm = 0f, controlModuleVoltage = 11.2f)).isEmpty())

        // Sobretensão também desligada por padrão
        assertTrue(manager.evaluate(connectedSnapshot(engineRpm = 2000f, controlModuleVoltage = 15.5f)).isEmpty())

        // Falha crítica com motor ligado exige 3 leituras consecutivas < 11.8 V
        assertTrue(manager.evaluate(connectedSnapshot(engineRpm = 900f, controlModuleVoltage = 11.6f)).isEmpty())
        assertTrue(manager.evaluate(connectedSnapshot(engineRpm = 900f, controlModuleVoltage = 11.5f)).isEmpty())
        val confirmed = manager.evaluate(connectedSnapshot(engineRpm = 900f, controlModuleVoltage = 11.4f))
        assertEquals(1, confirmed.size)
        assertEquals(VehicleAlertType.BATTERY_VOLTAGE_LOW, confirmed[0].type)
        assertEquals(AlertSeverity.CRITICAL, confirmed[0].severity)

        // Quando habilita sobretensão nas configurações e confirma 3 leituras, passa a alertar
        manager.reset()
        val highEnabled = AlertPreferences(batteryHighEnabled = true)
        assertTrue(manager.evaluate(connectedSnapshot(engineRpm = 2000f, controlModuleVoltage = 15.4f), highEnabled).isEmpty())
        assertTrue(manager.evaluate(connectedSnapshot(engineRpm = 2000f, controlModuleVoltage = 15.4f), highEnabled).isEmpty())
        assertEquals(
            VehicleAlertType.BATTERY_VOLTAGE_HIGH,
            manager.evaluate(connectedSnapshot(engineRpm = 2000f, controlModuleVoltage = 15.4f), highEnabled).single().type
        )
    }

    @Test
    fun `pending DTCs never show on screen while MIL stays active and obeys toggle`() {
        val manager = CruzeHealthAlertManager()

        // Códigos DTC pendentes sem luz MIL acesa nunca aparecem na Home
        assertTrue(manager.evaluate(connectedSnapshot(milOn = false, dtcCount = 5)).isEmpty())

        // Com MIL acesa, alerta crítico aparece
        val alerts = manager.evaluate(
            connectedSnapshot(
                coolantTempCelsius = 78,
                engineRunTimeSeconds = 700,
                speedKmh = 45f,
                longTermFuelTrimPercent = 18f,
                milOn = true,
                dtcCount = 2
            )
        )
        assertEquals(3, alerts.size)
        assertEquals(VehicleAlertType.MIL_ON, alerts[0].type)
        assertEquals(AlertSeverity.CRITICAL, alerts[0].severity)
        assertTrue(alerts.any { it.type == VehicleAlertType.FUEL_TRIM_OUT_OF_RANGE && it.message.contains("PCV") })
        assertTrue(alerts.any { it.type == VehicleAlertType.COOLANT_COLD_THERMOSTAT })

        // Desligar chave geral de alertas oculta tudo imediatamente
        assertTrue(manager.updatePreferences(AlertPreferences(alertsEnabled = false)).isEmpty())
    }

    @Test
    fun `home alert banner cycles multiple alerts and dispatches dismiss and open callbacks`() {
        val fuelAlert = VehicleHealthAlert(
            type = VehicleAlertType.FUEL_LOW,
            severity = AlertSeverity.CRITICAL,
            title = "Reserva crítica de combustível",
            valueLabel = "5%",
            message = "Nível crítico (≤ 5%) — abasteça imediatamente",
            target = VehicleAlertTarget.FUEL,
            priority = 94
        )
        val tempAlert = VehicleHealthAlert(
            type = VehicleAlertType.COOLANT_OVERHEAT,
            severity = AlertSeverity.WARNING,
            title = "Temperatura do motor alta",
            valueLabel = "112 °C",
            message = "Acima da faixa normal do Cruze 1.8 — acompanhe",
            target = VehicleAlertTarget.TELEMETRY,
            priority = 80
        )

        var dismissedType: VehicleAlertType? = null
        var openedTarget: VehicleAlertTarget? = null

        composeRule.setContent {
            CruzeLauncherTheme(settings = LauncherSettings(), isNightHours = true) {
                HomeAlertBanner(
                    alerts = listOf(fuelAlert, tempAlert),
                    onDismiss = { dismissedType = it },
                    onOpenTarget = { openedTarget = it }
                )
            }
        }

        composeRule.onNodeWithTag("home_alert_card").assertIsDisplayed()
        composeRule.onNodeWithTag("home_alert_value", useUnmergedTree = true).assertTextEquals("5%")
        composeRule.onNodeWithText("1/2").assertIsDisplayed()

        // Alterna para o segundo aviso
        composeRule.onNodeWithTag("home_alert_cycle_button").performClick()
        composeRule.onNodeWithTag("home_alert_value", useUnmergedTree = true).assertTextEquals("112 °C")
        composeRule.onNodeWithText("2/2").assertIsDisplayed()

        // Tocar no corpo abre a tela relacionada ao segundo aviso (Telemetria)
        composeRule.onNodeWithTag("home_alert_content").performClick()
        assertEquals(VehicleAlertTarget.TELEMETRY, openedTarget)

        // Tocar no X fecha o aviso atual
        composeRule.onNodeWithTag("home_alert_dismiss_button").performClick()
        assertEquals(VehicleAlertType.COOLANT_OVERHEAT, dismissedType)
    }
}
