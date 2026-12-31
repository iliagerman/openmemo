package com.openmemo.plugins.spotify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.Build

/**
 * The media notification for one of OpenMemo's players (podcasts, read aloud): it puts the player on the
 * lock screen and in the notification shade. Android 13 and later draw the buttons from the media session;
 * older versions use the three actions here.
 */
class MediaNotifier(
    private val context: Context,
    private val session: MediaSession,
    private val id: Int,
    private val onBack: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onForward: () -> Unit
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val prefix = "${context.packageName}.media.$id."
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                prefix + BACK -> onBack()
                prefix + PLAY_PAUSE -> onPlayPause()
                prefix + FORWARD -> onForward()
            }
        }
    }

    /** Shows or updates the notification; it can be swiped away only while paused. */
    fun show(title: String, subtitle: String, playing: Boolean) {
        ensure()
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_IMMUTABLE)
            })
            .addAction(action(android.R.drawable.ic_media_rew, "Back", BACK))
            .addAction(if (playing) action(android.R.drawable.ic_media_pause, "Pause", PLAY_PAUSE) else action(android.R.drawable.ic_media_play, "Play", PLAY_PAUSE))
            .addAction(action(android.R.drawable.ic_media_ff, "Forward", FORWARD))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
        runCatching { manager.notify(id, n) }
    }

    fun hide() = manager.cancel(id)

    private fun action(icon: Int, label: String, what: String): Notification.Action {
        val intent = Intent(prefix + what).setPackage(context.packageName)
        val pi = PendingIntent.getBroadcast(context, what.hashCode() + id, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(context, icon), label, pi).build()
    }

    private fun ensure() {
        if (registered) return
        registered = true
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Media playback", NotificationManager.IMPORTANCE_LOW))
        val filter = IntentFilter().apply { listOf(BACK, PLAY_PAUSE, FORWARD).forEach { addAction(prefix + it) } }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(receiver, filter)
    }

    private companion object {
        const val CHANNEL = "media_playback"
        const val BACK = "BACK"
        const val PLAY_PAUSE = "PLAY_PAUSE"
        const val FORWARD = "FORWARD"
    }
}
