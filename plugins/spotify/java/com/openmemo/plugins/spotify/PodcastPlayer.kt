package com.openmemo.plugins.spotify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import com.openmemo.glasses.R
import com.openmemo.glasses.media.MediaNotifier
import android.util.Log
import com.openmemo.plugins.news.NewsItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * OpenMemo's own podcast player. It streams an episode and shows up as a media session like any other
 * player, with a media notification, so the Media page, the glasses' Play/Pause, Previous and Next shortcuts,
 * the notification shade and the lock screen all control it. Headset buttons (the glasses' Previous and Next)
 * skip back and forward 30 seconds; nobody wants another episode mid-way. On screen, as in VLC, circled
 * buttons skip 30 seconds and Previous and Next go to the older and newer episode in the feed.
 * Remembers how far each episode got, keyed by its audio address.
 */
class PodcastPlayer(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = context.getSharedPreferences("plugin_media_episodes", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var prepared = false
    private var saver: Job? = null
    private var resumeOnFocus = false
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "OpenMemo:podcast")

    private val _episode = MutableStateFlow<NewsItem?>(null)
    /** The episode loaded in the player, playing or paused. */
    val episode: StateFlow<NewsItem?> = _episode.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _speed = MutableStateFlow(prefs.getFloat("speed", 1f))
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _sleep = MutableStateFlow<Sleep?>(null)
    /** The sleep timer, if set. */
    val sleep: StateFlow<Sleep?> = _sleep.asStateFlow()
    private var sleepJob: Job? = null

    private val _progress = MutableStateFlow(loadProgress())
    /** Every episode's progress, by audio address. */
    val progress: StateFlow<Map<String, Progress>> = _progress.asStateFlow()

    private val session = MediaSession(context, "OpenMemo podcasts").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = resume()
            override fun onPause() = pause()
            override fun onStop() = pause()
            override fun onSeekTo(pos: Long) = seekTo(pos)
            override fun onSkipToNext() = step(newer = true)
            override fun onSkipToPrevious() = step(newer = false)
            override fun onFastForward() = seekBy(SKIP_MS)
            override fun onRewind() = seekBy(-SKIP_MS)
            override fun onCustomAction(action: String, extras: android.os.Bundle?) = button(action)

            // Headset buttons, the glasses' among them, skip within the episode instead of changing it.
            override fun onMediaButtonEvent(intent: Intent): Boolean {
                val key = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return super.onMediaButtonEvent(intent)
                val delta = when (key.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> SKIP_MS
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> -SKIP_MS
                    else -> return super.onMediaButtonEvent(intent)
                }
                if (key.action == KeyEvent.ACTION_DOWN) {
                    Log.i(TAG, "headset ${KeyEvent.keyCodeToString(key.keyCode)}: skip ${delta / 1000} s")
                    seekBy(delta)
                }
                return true
            }
        })
    }

    private val notifier = MediaNotifier(context, session, NOTIFICATION_ID, ::button)

    /** The list the episode was played from, newest first, for Previous (older) and Next (newer). */
    private var queue: List<NewsItem> = emptyList()

    private fun button(what: String) {
        Log.i(TAG, "button $what")
        when (what) {
            BACK_30 -> seekBy(-SKIP_MS)
            FORWARD_30 -> seekBy(SKIP_MS)
            OLDER -> step(newer = false)
            NEWER -> step(newer = true)
            MediaNotifier.PLAY_PAUSE -> if (_playing.value) pause() else resume()
        }
    }

    private fun neighbour(newer: Boolean): NewsItem? {
        val i = queue.indexOfFirst { it.audioUrl == _episode.value?.audioUrl }
        if (i < 0) return null
        return queue.getOrNull(if (newer) i - 1 else i + 1)
    }

    /** Goes to the newer or older episode in the list, from where it was left. */
    private fun step(newer: Boolean) {
        val next = neighbour(newer) ?: return
        save()
        play(next, queue)
    }

    /**
     * Plays [item] from where it was left, or carries on if it's already loaded. [queue] is the list it was
     * picked from, newest first, for Previous and Next.
     */
    fun play(item: NewsItem, queue: List<NewsItem> = listOf(item)) {
        this.queue = queue.takeIf { list -> list.any { it.audioUrl == item.audioUrl } } ?: listOf(item)
        if (_episode.value?.audioUrl == item.audioUrl && player != null) { resume(); publish(currentState()); return }
        release()
        _episode.value = item
        val p = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            // Keeps streaming with the screen off.
            setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            setOnPreparedListener {
                prepared = true
                val start = Episodes.startAt(_progress.value[item.audioUrl])
                if (start > 0) it.seekTo(start, MediaPlayer.SEEK_CLOSEST)
                resume()
            }
            setOnCompletionListener { finished() }
            setOnErrorListener { _, what, extra ->
                Log.w(TAG, "player error $what/$extra for ${item.audioUrl}")
                release(); true
            }
            setDataSource(item.audioUrl)
            prepareAsync()
        }
        player = p
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, item.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, item.source)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, item.durationSec * 1000)
                .build()
        )
        session.isActive = true
        publish(PlaybackState.STATE_BUFFERING)
    }

    fun resume() {
        val p = player ?: return
        if (!prepared || p.isPlaying) return
        resumeOnFocus = false
        if (!focus()) return
        p.start()
        applySpeed(p)
        wifi.takeIf { !it.isHeld }?.acquire()
        context.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        _playing.value = true
        // The feed's length is a guess; the stream's own is right.
        session.setMetadata(MediaMetadata.Builder(session.controller.metadata).putLong(MediaMetadata.METADATA_KEY_DURATION, p.duration.toLong()).build())
        publish(PlaybackState.STATE_PLAYING)
        saver?.cancel()
        saver = scope.launch { while (isActive) { delay(5_000); save() } }
    }

    /** [keepFocus] for a pause that should end by itself, when a call or an AI answer is over. */
    fun pause(keepFocus: Boolean = false) {
        val p = player ?: return
        if (prepared && p.isPlaying) p.pause()
        stopped(keepFocus)
        publish(PlaybackState.STATE_PAUSED)
    }

    fun seekBy(deltaMs: Long) {
        val p = player?.takeIf { prepared } ?: return
        seekTo(p.currentPosition + deltaMs)
    }

    fun seekTo(ms: Long) {
        val p = player?.takeIf { prepared } ?: return
        // Exactly there, not at the nearest keyframe: a 10-second skip should move 10 seconds.
        p.seekTo(MediaMath.clamp(ms, p.duration.toLong()), MediaPlayer.SEEK_CLOSEST)
        save(); publish(if (p.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED)
    }

    /** Sets the speed for every episode; a paused one takes it when it plays again. */
    fun setSpeed(speed: Float) {
        _speed.value = speed
        prefs.edit().putFloat("speed", speed).apply()
        player?.takeIf { prepared && it.isPlaying }?.let { applySpeed(it); publish(PlaybackState.STATE_PLAYING) }
    }

    // Setting the speed on a paused player starts it, so this is only done while playing.
    private fun applySpeed(p: MediaPlayer) {
        runCatching { p.playbackParams = p.playbackParams.setSpeed(_speed.value) }
            .onFailure { Log.w(TAG, "speed ${_speed.value} refused: ${it.message}") }
    }

    /** Pauses after [minutes]; [Sleep.OFF] cancels. (An episode's end needs no timer: nothing plays after it.) */
    fun setSleep(minutes: Int) {
        sleepJob?.cancel()
        if (minutes == Sleep.OFF) { _sleep.value = null; return }
        _sleep.value = Sleep(SystemClock.elapsedRealtime() + minutes * 60_000L)
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            _sleep.value = null
            pause()
        }
    }

    private fun finished() {
        val item = _episode.value ?: return
        val p = player
        record(item.audioUrl, Episodes.moved(_progress.value[item.audioUrl], p?.duration?.toLong() ?: 0, p?.duration?.toLong() ?: 0))
        stopped()
        publish(PlaybackState.STATE_STOPPED)
    }

    /** Paused or done: lets go of what playing holds and remembers the place. */
    private fun stopped(keepFocus: Boolean = false) {
        save()
        saver?.cancel()
        _playing.value = false
        if (wifi.isHeld) wifi.release()
        runCatching { context.unregisterReceiver(noisy) }
        if (!keepFocus) audio.abandonAudioFocusRequest(focusRequest)
    }

    private fun release() {
        if (player != null) stopped()
        player?.release()
        player = null
        prepared = false
        _episode.value = null
        session.isActive = false
        notifier.hide()
    }

    private fun save() {
        val p = player?.takeIf { prepared } ?: return
        val item = _episode.value ?: return
        record(item.audioUrl, Episodes.moved(_progress.value[item.audioUrl], p.currentPosition.toLong(), p.duration.toLong()))
    }

    /** Sets an episode's progress, or forgets it with null (unplayed and from the start). */
    fun record(audioUrl: String, progress: Progress?) {
        _progress.value = if (progress == null) _progress.value - audioUrl else _progress.value + (audioUrl to progress)
        val json = JSONObject()
        _progress.value.forEach { (url, pr) ->
            json.put(url, JSONObject().put("pos", pr.positionMs).put("dur", pr.durationMs).put("played", pr.played))
        }
        prefs.edit().putString("progress", json.toString()).apply()
    }

    private fun loadProgress(): Map<String, Progress> = runCatching {
        val json = JSONObject(prefs.getString("progress", "{}")!!)
        json.keys().asSequence().associateWith { url ->
            json.getJSONObject(url).let { Progress(it.getLong("pos"), it.getLong("dur"), it.getBoolean("played")) }
        }
    }.getOrDefault(emptyMap())

    private fun currentState() = when {
        player == null -> PlaybackState.STATE_NONE
        !prepared -> PlaybackState.STATE_BUFFERING
        _playing.value -> PlaybackState.STATE_PLAYING
        else -> PlaybackState.STATE_PAUSED
    }

    private fun publish(state: Int) {
        val older = neighbour(newer = false) != null
        val newer = neighbour(newer = true) != null
        val playing = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        _episode.value?.let { item ->
            // As VLC lays it out: Previous, back 30, play/pause, forward 30, Next; folded, the middle three.
            val buttons = listOfNotNull(
                if (older) MediaNotifier.Button(OLDER, android.R.drawable.ic_media_previous, "Older episode") else null,
                MediaNotifier.Button(BACK_30, R.drawable.ic_media_replay_30, "Back 30 seconds"),
                MediaNotifier.playPause(playing),
                MediaNotifier.Button(FORWARD_30, R.drawable.ic_media_forward_30, "Forward 30 seconds"),
                if (newer) MediaNotifier.Button(NEWER, android.R.drawable.ic_media_next, "Newer episode") else null
            )
            val first = if (older) 1 else 0
            notifier.show(item.title, item.source, playing, buttons, compact = listOf(first, first + 1, first + 2))
        }
        val position = player?.takeIf { prepared }?.currentPosition?.toLong() ?: 0
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_STOP
        if (older) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (newer) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(state, position, if (state == PlaybackState.STATE_PLAYING) _speed.value else 0f, SystemClock.elapsedRealtime())
                .setActions(actions)
                // Android 13+ draws these as the circled buttons beside Previous and Next.
                .addCustomAction(PlaybackState.CustomAction.Builder(BACK_30, "Back 30 seconds", R.drawable.ic_media_replay_30).build())
                .addCustomAction(PlaybackState.CustomAction.Builder(FORWARD_30, "Forward 30 seconds", R.drawable.ic_media_forward_30).build())
                .build()
        )
    }

    // The glasses (or headphones) going away would move the sound to the phone's speaker: pause instead.
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause() }
    }

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) { resumeOnFocus = false; resume() }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    // A call or an AI answer: pick up again after it.
                    if (_playing.value) { resumeOnFocus = true; pause(keepFocus = true) }
                }
                AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocus = false; pause() }
            }
        }
        .build()

    private fun focus() = audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    /** A sleep timer: pause at [untilMs] (elapsed realtime). */
    data class Sleep(val untilMs: Long) {
        companion object {
            const val OFF = 0
            val MINUTES = listOf(15, 30, 45, 60)
        }
    }

    companion object {
        val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f)
        const val SKIP_MS = 30_000L
        private const val BACK_30 = "back30"
        private const val FORWARD_30 = "forward30"
        private const val OLDER = "older"
        private const val NEWER = "newer"
        private const val NOTIFICATION_ID = 7301
        private const val TAG = "OpenMemoPodcast"
    }
}
