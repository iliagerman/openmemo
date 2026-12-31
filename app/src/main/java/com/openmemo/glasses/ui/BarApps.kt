package com.openmemo.glasses.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.ui.graphics.vector.ImageVector
import com.openmemo.glasses.data.AppTab
import com.openmemo.glasses.data.BarLayout
import com.openmemo.glasses.plugins.OpenMemoPlugin
import com.openmemo.glasses.plugins.Plugins

/** Something that opens from the bottom bar or from More: one of the app's own pages, or a plugin. */
data class BarApp(val id: String, val label: String, val icon: ImageVector, val plugin: OpenMemoPlugin? = null)

private fun AppTab.icon(): ImageVector = when (this) {
    AppTab.HOME -> Icons.Default.Visibility
    AppTab.DAY -> Icons.Default.Today
    AppTab.AI -> Icons.Default.AutoAwesome
    AppTab.RECORD -> Icons.Default.FiberManualRecord
    AppTab.PROMPTER -> Icons.Default.Subtitles
    AppTab.NOTIFICATIONS -> Icons.Default.Notifications
    AppTab.MORE -> Icons.Default.Apps
}

fun AppTab.asBarApp() = BarApp(name, label, icon())

private fun OpenMemoPlugin.asBarApp() = BarApp(BarLayout.pluginId(title), title, icon, plugin = this)

/** Every app that can sit in the bar or on More: the movable pages, then the plugins. */
fun movableApps(): List<BarApp> = BarLayout.MOVABLE_TABS.map { it.asBarApp() } + Plugins.all.map { it.asBarApp() }

/** The app with [id], or null if there is none (a plugin missing from this build). */
fun barApp(id: String): BarApp? =
    AppTab.entries.firstOrNull { it.name == id }?.asBarApp() ?: Plugins.all.firstOrNull { BarLayout.pluginId(it.title) == id }?.asBarApp()
