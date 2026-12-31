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
 * the notification shade and the lock screen all control it. Previous and Next skip back and forward 30 seconds; nobody wants the next episode mid-way.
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
            override fun onSkipToNext() = seekBy(SKIP_MS)
            override fun onSkipToPrevious() = seekBy(-SKIP_MS)
            override fun onFastForward() = seekBy(SKIP_MS)
            override fun onRewind() = seekBy(-SKIP_MS)
        })
    }

    private val notifier = MediaNotifier(context, session, NOTIFICATION_ID,
        onBack = { seekBy(-SKIP_MS) }, onPlayPause = { if (_playing.value) pause() else resume() }, onForward = { seekBy(SKIP_MS) })

    /** Plays [item] from where it was left, or carries on if it's already loaded. */
    fun play(item: NewsItem) {
        if (_episode.value?.audioUrl == item.audioUrl && player != null) { resume(); return }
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

    private fun publish(state: Int) {
        _episode.value?.let { notifier.show(it.title, it.source, playing = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) }
        val position = player?.takeIf { prepared }?.currentPosition?.toLong() ?: 0
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(state, position, if (state == PlaybackState.STATE_PLAYING) _speed.value else 0f, SystemClock.elapsedRealtime())
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_STOP
                )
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
        private const val NOTIFICATION_ID = 7301
        private const val TAG = "OpenMemoPodcast"
    }
}
