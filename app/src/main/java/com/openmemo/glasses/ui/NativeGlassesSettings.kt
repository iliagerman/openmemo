package com.openmemo.glasses.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.bluetooth.ConnectionState
import com.openmemo.glasses.bluetooth.GlassesStatus
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.Eye
import com.openmemo.glasses.data.GlassesShortcut
import com.openmemo.glasses.protocol.*
import kotlinx.coroutines.launch

/** Receipt is not a device readback, much less proof of flash persistence. */
internal fun settingReply(reply: DataPackage?): String {
    if (reply == null) return "Not confirmed (no reply)"
    if (reply.bodyFields.isEmpty()) return "Acknowledged by glasses"
    val field = reply.bodyFields.singleOrNull()
    if (field == null || field.type != TlvType.STATUS.code || field.length != 1) return "Not confirmed (unexpected reply)"
    return if (field.asUint8() == 0) "Acknowledged by glasses" else "Rejected by glasses (code ${field.asUint8()})"
}

internal suspend fun changeQuickMenuSlot(
    current: List<Int>, slot: Int, choice: GlassesShortcut, send: suspend (DataPackage) -> DataPackage?
): String {
    val wanted = current.toMutableList().apply { this[slot] = choice.id }
    val ack = send(MemoProtocol.setShortcutsPanel(wanted[0], wanted[1], wanted[2]))
    val status = ack?.bodyFields?.singleOrNull()
    // Refresh even after rejection or timeout. Never retry the write automatically.
    val reported = send(MemoProtocol.queryDeviceStatus())?.reportedShortcutSlots()
    if (status?.type == TlvType.STATUS.code && status.length == 1 && status.asUint8() != 0) return settingReply(ack)
    return when (reported) {
        wanted -> "Slot IDs confirmed by readback"
        null -> "Not confirmed (no slot readback)"
        else -> "Not confirmed (glasses reported different slots)"
    }
}

@Composable
internal fun QuickMenuSettings(app: OpenMemoApp, link: GlassesStatus) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val slots = link.shortcutSlots
    SectionLabel("Quick Launch")
    GroupCard {
        Text("The glasses' shortcuts panel: turn your head left, keep it centered or turn it right to pick one.",
            color = TextMuted, fontSize = 13.sp)
        if (slots != null) listOf("Turn left", "Center", "Turn right").forEachIndexed { index, name ->
            if (index > 0) RowDivider()
            ChoiceRow(name, GlassesShortcut.entries.map { it.id }, slots[index], GlassesShortcut::slotLabel, enabled = !busy) { id ->
                val latest = app.transport.status.value.shortcutSlots ?: return@ChoiceRow
                busy = true
                result = "Writing and reading back…"
                scope.launch {
                    result = changeQuickMenuSlot(latest, index, GlassesShortcut.entries.first { it.id == id }) { app.transport.sendAckTracked(it) }
                    busy = false
                }
            }
        } else Text("No slots read from these glasses yet.", color = TextMuted, fontSize = 13.sp)
        HeadSensitivity(app)
        TextButton(enabled = !busy && link.state == ConnectionState.CONNECTED, onClick = {
            busy = true
            result = "Reading…"
            scope.launch {
                val reply = app.transport.sendAckTracked(MemoProtocol.queryDeviceStatus())
                result = if (reply?.reportedShortcutSlots() != null) "Read from glasses" else "Not confirmed (no slot readback)"
                busy = false
            }
        }) { Text("Read from glasses") }
        if (result.isNotEmpty()) Text(result, color = TextMuted, fontSize = 12.sp)
    }
}

@Composable
internal fun DashboardSettings(app: OpenMemoApp, connected: Boolean, draft: DashboardLayout) {
    val apply = rememberGlassesApply(app)
    val scope = rememberCoroutineScope()
    // Each change goes to the glasses at once, as in the official app.
    fun edit(layout: DashboardLayout) {
        app.settingsStore.update { it.copy(dashboardDraft = layout) }
        apply.send(MemoProtocol.setDashboardCards(layout))
    }
    SectionLabel("Component area")
    GroupCard {
        ChoiceRow("Wake card", draft.order, draft.selected, { it.label }, enabled = connected) { edit(draft.copy(selected = it)) }
        val cards = draft.order + DashboardCard.entries.filterNot { it in draft.order }
        cards.forEach { card ->
            RowDivider()
            val index = draft.order.indexOf(card)
            SettingRow(card.label, if (index >= 0) "Position ${index + 1}" else "Hidden") {
                if (index > 0) IconButton(enabled = connected, onClick = { edit(draft.move(card, -1)) }) {
                    Icon(Icons.Default.ArrowUpward, "Move ${card.label} up")
                }
                if (index in 0 until draft.order.lastIndex) IconButton(enabled = connected, onClick = { edit(draft.move(card, 1)) }) {
                    Icon(Icons.Default.ArrowDownward, "Move ${card.label} down")
                }
                Switch(checked = index >= 0, enabled = connected && (if (index >= 0) draft.order.size > 1 else draft.order.size < 4),
                    onCheckedChange = { show -> edit(if (show) draft.show(card) else draft.hide(card)) })
            }
        }
        if (DashboardCard.CALENDAR in draft.order) {
            RowDivider()
            ChoiceRow("Calendar card", listOf(false, true), draft.calendarCompact,
                { if (it) "Compact" else "Detailed" }, enabled = connected) { compact ->
                edit(draft.copy(calendarCompact = compact))
                // The card's id changed with it: fill it again, as the official app does.
                scope.launch { app.calendarSync.syncToGlasses() }
            }
        }
        if (DashboardCard.MEDIA in draft.order) {
            val dynamic = app.settingsStore.settings.collectAsState().value.mediaDynamicDashboard
            RowDivider()
            SwitchRow("Media card: dynamic dashboard", dynamic,
                subtitle = "The official app's Lyrics setting of the same name.", enabled = connected) { on ->
                app.settingsStore.update { it.copy(mediaDynamicDashboard = on) }
                apply.send(MemoProtocol.setMediaDynamicDashboard(on))
            }
        }
        RowDivider()
        SwitchRow(
            "Show function menu entry", draft.menuEntry,
            subtitle = "After the cards. When off, a triple-click on Home still opens the menu.", enabled = connected
        ) { on -> edit(draft.copy(menuEntry = on)) }
        Text(
            if (connected) "The glasses don't report their cards, so the first change here replaces them with this list."
            else "Connect the glasses to change the cards.",
            color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp)
        )
        ApplyResult(apply)
    }
}

/** How far a head turn picks a slot. Sent as the slider moves, like the display sliders. */
@Composable
private fun HeadSensitivity(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val control = remember { DeviceDisplayControl(app, scope) }
    RowDivider()
    SliderRow("Head movement sensitivity", s.headSensitivity, 1..5) { v ->
        app.settingsStore.update { it.copy(headSensitivity = v) }
        control.send(MemoProtocol.setHeadSensitivity(v))
    }
    Text("1 needs a wide turn, 5 a slight one.", color = TextMuted, fontSize = 12.sp)
}

/** Status area: the clock and date at the side of the glasses' Home screen. */
@Composable
internal fun StatusAreaSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val apply = rememberGlassesApply(app)
    fun syncTime(next: AppSettings) =
        apply.send(MemoProtocol.syncTime(System.currentTimeMillis(), java.util.TimeZone.getDefault(), next.clock24h, next.dateDayFirst))
    SectionLabel("Status area")
    GroupCard {
        // The glasses don't report their clock style, so until one is picked here it isn't shown.
        ChoiceRow<ClockStyle?>("Clock style", ClockStyle.entries, ClockStyle.byId(s.dashboardTimeStyle), label = { it?.label ?: "Not set here" }) { v ->
            if (v == null) return@ChoiceRow
            app.settingsStore.update { it.copy(dashboardTimeStyle = v.id) }
            apply.send(*MemoProtocol.setDashboardTimeStyle(v.id).toTypedArray())
        }
        RowDivider()
        ChoiceRow("Date format", listOf(false, true), s.dateDayFirst, label = { if (it) "DD/MM" else "MM/DD" }) { v ->
            app.settingsStore.update { it.copy(dateDayFirst = v) }
            syncTime(s.copy(dateDayFirst = v))
        }
        RowDivider()
        ChoiceRow("Time format", listOf(true, false), s.clock24h, label = { if (it) "24-hour" else "12-hour" }) { v ->
            app.settingsStore.update { it.copy(clock24h = v) }
            syncTime(s.copy(clock24h = v))
        }
        Text("Date and time format go out with the time, which OpenMemo also sets on connect.",
            color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        ApplyResult(apply)
    }
}

/** Display: waking the screen, brightness, where the image sits and how long it stays on. */
@Composable
internal fun DeviceDisplaySettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val apply = rememberGlassesApply(app)
    SectionLabel("Display")
    GroupCard {
        SwitchRow("Wake on head-up", s.headUpWake) { v ->
            app.settingsStore.update { it.copy(headUpWake = v) }
            apply.send(MemoProtocol.setHeadUpWake(v))
        }
        RowDivider()
        DisplaySliders(app)
        RowDivider()
        EcoSettings(app, apply)
        ApplyResult(apply)
    }
}

/** Eco mode and, within it, monocular display, sent as the official app sends them. */
@Composable
private fun EcoSettings(app: OpenMemoApp, apply: GlassesApply) {
    val s by app.settingsStore.settings.collectAsState()
    SwitchRow("Eco mode", s.ecoMode, subtitle = "Dims the display and turns off the wake word to save battery") { on ->
        app.settingsStore.update { it.copy(ecoMode = on, monocular = it.monocular && on) }
        // Back off, the wake word returns to its own setting (Settings → Glasses), not simply on.
        if (on) apply.send(MemoProtocol.setEcoMode(true), MemoProtocol.setKwsWakeupEnabled(false))
        else apply.send(MemoProtocol.setEcoMode(false), MemoProtocol.setKwsWakeupEnabled(s.kwsWakeup), MemoProtocol.setMonocular(null))
    }
    if (!s.ecoMode) return
    RowDivider()
    SwitchRow("Monocular display", s.monocular, subtitle = "Turns one side off to save more") { on ->
        app.settingsStore.update { it.copy(monocular = on) }
        apply.send(MemoProtocol.setMonocular(if (on) s.monocularEye else null))
    }
    if (!s.monocular) return
    RowDivider()
    ChoiceRow("Side that stays on", Eye.entries, s.monocularEye, label = { it.label }) { eye ->
        app.settingsStore.update { it.copy(monocularEye = eye) }
        apply.send(MemoProtocol.setMonocular(eye))
    }
}

@Composable
private fun DisplaySliders(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val control = remember { DeviceDisplayControl(app, scope) }
    Text("Changes apply on the glasses as you move the slider.", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    SwitchRow("Auto brightness", s.autoBrightness) { v ->
        app.settingsStore.update { it.copy(autoBrightness = v) }
        control.send(MemoProtocol.setAutoBrightness(v))
    }
    if (!s.autoBrightness) {
        SliderRow("Brightness", s.deviceBrightness, 1..10) { v ->
            app.settingsStore.update { it.copy(deviceBrightness = v) }
            control.send(MemoProtocol.setDeviceBrightness(v))
        }
    }
    SliderRow("Image height", s.screenHeight, 0..8) { v ->
        app.settingsStore.update { it.copy(screenHeight = v) }
        control.send(MemoProtocol.setScreenHeight(v))
    }
    SliderRow("Image distance (${"%.1f".format(1 + 0.5 * s.screenDistance)} m)", s.screenDistance, 0..8) { v ->
        app.settingsStore.update { it.copy(screenDistance = v) }
        control.send(MemoProtocol.setScreenDistance(v))
    }
    ChoiceRow("Screen stays on", listOf(5, 10, 15, 20), s.screenOnTimeSec, label = { "$it s" }) { v ->
        app.settingsStore.update { it.copy(screenOnTimeSec = v) }
        control.send(MemoProtocol.setScreenOnTime(v))
    }
}
