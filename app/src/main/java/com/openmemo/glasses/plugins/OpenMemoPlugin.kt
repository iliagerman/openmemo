package com.openmemo.glasses.plugins

import android.service.notification.StatusBarNotification
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.openmemo.glasses.OpenMemoApp

/**
 * An app shown on More, or in the bottom bar if the user puts it there. Each plugin is a folder in plugins/
 * (committed, every build) or local-plugins/ (git-ignored, personal build); Gradle lists them in the
 * generated `Plugins.all`.
 * See docs/PLUGINS.md.
 */
interface OpenMemoPlugin {
    val title: String
    /** Names the plugin in the saved bar layout. Defaults to [title]; keep the old title here when renaming one. */
    val id: String get() = title
    /** One line shown in Settings → App layout. */
    val subtitle: String
    val icon: ImageVector

    /** Called once from OpenMemoApp.onCreate. */
    fun start(app: OpenMemoApp) {}

    /** Every phone notification (needs notification access). Return true to keep it off the glasses. */
    fun onNotificationPosted(sbn: StatusBarNotification): Boolean = false

    /** Return true if this plugin handled the removal. */
    fun onNotificationRemoved(sbn: StatusBarNotification): Boolean = false

    /**
     * Something the user said after a glasses long-press (after recording commands, before the AI).
     * Return true to handle it as a command here; false lets it go on to the AI service.
     */
    fun onVoiceCommand(text: String): Boolean = false

    @Composable
    fun Screen(app: OpenMemoApp)
}
