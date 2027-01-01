package com.openmemo.glasses.media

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
 * lock screen and in the notification shade. Android 13 and later draw the buttons from the media session
 * (its actions and custom actions); older versions use the [Button]s given here, which call [onButton].
 */
class MediaNotifier(
    private val context: Context,
    private val session: MediaSession,
    private val id: Int,
    private val onButton: (String) -> Unit
) {
    /** A notification button: [what] is passed to onButton when it's tapped. */
    data class Button(val what: String, val icon: Int, val label: String)

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val action = "${context.packageName}.media.$id"
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == action) i.getStringExtra(EXTRA)?.let(onButton)
        }
    }

    /**
     * Shows or updates the notification with [buttons], [compact] naming those shown when it's folded (at most
     * three). It can be swiped away only while paused.
     */
    fun show(title: String, subtitle: String, playing: Boolean, buttons: List<Button>, compact: List<Int>) {
        ensure()
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_IMMUTABLE)
            })
        buttons.forEach { builder.addAction(action(it)) }
        builder.setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(*compact.take(3).toIntArray()))
        runCatching { manager.notify(id, builder.build()) }
    }

    fun hide() = manager.cancel(id)

    private fun action(b: Button): Notification.Action {
        val intent = Intent(action).setPackage(context.packageName).putExtra(EXTRA, b.what)
        val pi = PendingIntent.getBroadcast(context, (id * 31 + b.what.hashCode()), intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(context, b.icon), b.label, pi).build()
    }

    private fun ensure() {
        if (registered) return
        registered = true
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Media playback", NotificationManager.IMPORTANCE_LOW))
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(receiver, filter)
    }

    companion object {
        private const val CHANNEL = "media_playback"
        private const val EXTRA = "what"
        const val PLAY_PAUSE = "play_pause"
        fun playPause(playing: Boolean) =
            if (playing) Button(PLAY_PAUSE, android.R.drawable.ic_media_pause, "Pause") else Button(PLAY_PAUSE, android.R.drawable.ic_media_play, "Play")
    }
}
