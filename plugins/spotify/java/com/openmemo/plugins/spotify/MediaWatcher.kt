package com.openmemo.plugins.spotify

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.openmemo.glasses.bluetooth.ConnectionState
import com.openmemo.glasses.bluetooth.GlassesTransport
import com.openmemo.glasses.service.MemoNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * What the followed player reports. [positionMs] was true at [updatedMs] (elapsed realtime); [nowMs] moves it on.
 * [durationMs] is 0 when the player doesn't say.
 */
data class NowPlaying(
    val title: String,
    val artist: String,
    val album: String,
    val playing: Boolean,
    val packageName: String,
    val appName: String,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val updatedMs: Long = 0,
    val speed: Float = 1f,
    val canSeek: Boolean = false
) {
    fun positionAt(nowMs: Long) = MediaMath.position(positionMs, updatedMs, speed, playing, nowMs, durationMs)
}

/** An installed app that plays media, for the Media page's Open menu. */
data class MediaApp(val packageName: String, val name: String)

/**
 * Follows the phone's media sessions (Android MediaSessionManager; works with the notification access
 * OpenMemo already has): whichever app is playing, Spotify or any other. Shows each new track on the
 * glasses and exposes play/pause/skip/seek.
 */
class MediaWatcher(private val context: Context, private val transport: GlassesTransport) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val listenerComponent = ComponentName(context, MemoNotificationListener::class.java)
    // The settings file keeps its old name, so the song pop-up switch survives the rename.
    private val prefs = context.getSharedPreferences("plugin_spotify", Context.MODE_PRIVATE)
    private var controller: MediaController? = null
    /** Every active session, each with a callback so another app starting to play is noticed. */
    private var watched: List<MediaController> = emptyList()
    private var attached = false
    private var lastTrack: MediaMath.Track? = null

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _hasAccess = MutableStateFlow(false)
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    private val _showOnGlasses = MutableStateFlow(prefs.getBoolean("show_on_glasses", true))
    val showOnGlasses: StateFlow<Boolean> = _showOnGlasses.asStateFlow()

    fun setShowOnGlasses(value: Boolean) {
        _showOnGlasses.value = value
        prefs.edit().putBoolean("show_on_glasses", value).apply()
    }

    /** Subscribes to media sessions once notification access is granted. Safe to call repeatedly. */
    fun attach() {
        if (attached) return
        try {
            sessions.addOnActiveSessionsChangedListener({ list -> watch(list.orEmpty()) }, listenerComponent)
            watch(sessions.getActiveSessions(listenerComponent))
            attached = true
            _hasAccess.value = true
        } catch (e: SecurityException) {
            // Notification access not granted yet; retried when the listener receives a notification.
            _hasAccess.value = false
            Log.i(TAG, "no notification access yet: ${e.message}")
        }
    }

    fun playPause() = controller?.transportControls?.let { if (_nowPlaying.value?.playing == true) it.pause() else it.play() }
    fun next() = controller?.transportControls?.skipToNext()
    fun previous() = controller?.transportControls?.skipToPrevious()

    /** Jumps [deltaMs] from where playback is now, kept inside the track. */
    fun seekBy(deltaMs: Long) {
        val now = _nowPlaying.value ?: return
        seekTo(now.positionAt(SystemClock.elapsedRealtime()) + deltaMs)
    }

    fun seekTo(ms: Long) {
        val now = _nowPlaying.value ?: return
        if (now.canSeek) controller?.transportControls?.seekTo(MediaMath.clamp(ms, now.durationMs))
    }

    /** Runs a voice command and confirms it on the glasses (a new track also pops up by itself). */
    fun run(command: MediaCommand) {
        val controls = controller?.transportControls
        if (controls == null && command == MediaCommand.PLAY) {
            // Nothing to follow: a media "play" key starts the last music app (as a headset button does).
            val audio = context.getSystemService(AudioManager::class.java)
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
            Log.i(TAG, "no media session: sent a media play key")
            showOnGlasses("Playing")
            return
        }
        if (controls == null) {
            showOnGlasses("Nothing is playing")
            return
        }
        when (command) {
            MediaCommand.NEXT -> controls.skipToNext()
            MediaCommand.PREVIOUS -> controls.skipToPrevious()
            MediaCommand.PAUSE -> { controls.pause(); showOnGlasses("Paused") }
            MediaCommand.PLAY -> { controls.play(); showOnGlasses("Playing") }
        }
    }

    /**
     * Opens the screen that's playing: the session's own activity, which for a page in an in-app browser tab
     * (Feeder opening Vanadium, say) is that tab and not the browser's main window. Falls back to launching the app.
     */
    fun openPlaying() {
        val c = controller ?: return
        val shown = c.sessionActivity?.let { pi ->
            runCatching {
                if (Build.VERSION.SDK_INT >= 34) {
                    // The page's app made the intent; let OpenMemo, in front, be the one that starts it.
                    val options = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    pi.send(context, 0, null, null, null, null, options.toBundle())
                } else pi.send()
            }.onFailure { Log.i(TAG, "session activity didn't open: ${it.message}") }.isSuccess
        } ?: false
        if (!shown) open(c.packageName)
    }

    /** Opens [packageName]'s main screen. */
    fun open(packageName: String) {
        context.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?.let(context::startActivity)
    }

    /** Installed apps that offer their media to other apps (Spotify, podcast and music players), by name. */
    fun mediaApps(): List<MediaApp> {
        val pm = context.packageManager
        return pm.queryIntentServices(Intent(MEDIA_BROWSER), PackageManager.GET_META_DATA)
            .map { it.serviceInfo.packageName }
            .distinct()
            .filter { it != context.packageName && pm.getLaunchIntentForPackage(it) != null }
            .map { MediaApp(it, appName(it)) }
            .sortedBy { it.name.lowercase() }
    }

    private fun showOnGlasses(text: String) {
        if (transport.status.value.state != ConnectionState.CONNECTED) return
        val from = _nowPlaying.value?.appName ?: "Media"
        scope.launch { transport.showTextOnGlasses(text, from, useNotificationChannel = true) }
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = update()
        // Another app starting or stopping can change which one to follow.
        override fun onPlaybackStateChanged(state: PlaybackState?) = choose()
        override fun onSessionDestroyed() = choose()
    }

    private fun watch(list: List<MediaController>) {
        watched.forEach { it.unregisterCallback(callback) }
        watched = list
        list.forEach { it.registerCallback(callback) }
        choose()
    }

    private fun choose() {
        val info = watched.map { SessionInfo(it.packageName, it.playbackState?.state == PlaybackState.STATE_PLAYING) }
        val chosen = MediaMath.pick(info, controller?.packageName)
        controller = watched.firstOrNull { it.packageName == chosen?.packageName }
        update()
    }

    private fun update() {
        val c = controller
        val meta = c?.metadata
        if (c == null || meta == null) {
            _nowPlaying.value = null
            return
        }
        val state = c.playbackState
        val now = NowPlaying(
            title = meta.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            album = meta.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            playing = state?.state == PlaybackState.STATE_PLAYING,
            packageName = c.packageName,
            appName = appName(c.packageName),
            durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
            positionMs = state?.position?.coerceAtLeast(0) ?: 0,
            updatedMs = state?.lastPositionUpdateTime ?: 0,
            speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            canSeek = (state?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L
        )
        _nowPlaying.value = now
        val track = MediaMath.Track(now.title, now.artist, now.album, now.durationMs)
        if (now.playing && now.title.isNotBlank() && track != lastTrack) {
            val fresh = MediaMath.isNewTrack(lastTrack, track, now.positionAt(SystemClock.elapsedRealtime()))
            lastTrack = track
            if (fresh) announce(now)
        }
    }

    private fun appName(packageName: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    private fun announce(now: NowPlaying) {
        if (_showOnGlasses.value) showOnGlasses("${now.title}\n${now.artist}")
    }

    companion object {
        const val SPOTIFY_PACKAGE = "com.spotify.music"
        private const val MEDIA_BROWSER = "android.media.browse.MediaBrowserService"
        private const val TAG = "OpenMemoMedia"
    }
}
