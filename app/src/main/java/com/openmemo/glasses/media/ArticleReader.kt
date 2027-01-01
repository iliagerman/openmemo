package com.openmemo.glasses.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** Something to read aloud: [key] names it (a news item's), [text] is paragraphs, one per line. */
data class Article(val key: String, val title: String, val source: String, val text: String)

/**
 * Reads an article aloud with the phone's text-to-speech, as a media session with a notification like
 * OpenMemo's podcast player: the Media page, the glasses' shortcuts, the lock screen and the notification
 * shade control it. Previous and Next move a paragraph; pausing and playing again carries on from the
 * paragraph it was in.
 *
 * Like Salt Player does with lyrics, the session's title is the sentence being spoken and its artist is
 * "source - article": Android passes the track details to the glasses, whose Lyrics card shows each new
 * title as the next line, so the article scrolls by on the card as it's read.
 */
class ArticleReader(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var tts: TextToSpeech? = null
    private var ready = false
    private var chunks: List<String> = emptyList()
    private var index = 0
    private var rate = 1f

    private val _article = MutableStateFlow<Article?>(null)
    val article: StateFlow<Article?> = _article.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val session = MediaSession(context, "OpenMemo read aloud").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = resume()
            override fun onPause() = pause()
            override fun onStop() = pause()
            override fun onSkipToNext() = jump(1)
            override fun onSkipToPrevious() = jump(-1)
            override fun onFastForward() = jump(1)
            override fun onRewind() = jump(-1)
        })
    }

    private val notifier = MediaNotifier(context, session, NOTIFICATION_ID) { what ->
        when (what) {
            BACK -> jump(-1)
            FORWARD -> jump(1)
            MediaNotifier.PLAY_PAUSE -> if (_playing.value) pause() else resume()
        }
    }

    /** Starts reading [article] from its title at [speed], or carries on if it's the one loaded. */
    fun read(article: Article, speed: Float = 1f) {
        rate = speed
        if (_article.value?.key == article.key) { resume(); return }
        stopSpeaking()
        _article.value = article
        chunks = Reading.chunks(article.title, article.text, TextToSpeech.getMaxSpeechInputLength())
        index = 0
        line = ""
        showLine(article.title)
        session.isActive = true
        resume()
    }

    fun resume() {
        if (_article.value == null || _playing.value) return
        if (index >= chunks.size) index = 0
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        _playing.value = true
        context.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        publish()
        engine { speakFrom(index) }
    }

    fun pause() {
        if (!_playing.value) return
        stopSpeaking()
        publish()
    }

    /** Moves [by] paragraphs (chunks) and reads on from there if it was reading. */
    fun jump(by: Int) {
        if (_article.value == null) return
        index = (index + by).coerceIn(0, (chunks.size - 1).coerceAtLeast(0))
        if (_playing.value) tts?.let { speakFrom(index) }
    }

    /** Stops and unloads the article. */
    fun close() {
        stopSpeaking()
        _article.value = null
        session.isActive = false
        notifier.hide()
    }

    private fun speakFrom(from: Int) {
        val engine = tts ?: return
        engine.setSpeechRate(rate)
        engine.setLanguage(Reading.locale(_article.value?.text.orEmpty()))
        engine.stop()
        chunks.drop(from).forEachIndexed { i, chunk ->
            engine.speak(chunk, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, (from + i).toString())
        }
    }

    private fun stopSpeaking() {
        val wasPlaying = _playing.value
        _playing.value = false
        tts?.stop()
        if (wasPlaying) {
            runCatching { context.unregisterReceiver(noisy) }
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private fun engine(then: () -> Unit) {
        tts?.takeIf { ready }?.let { then(); return }
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Log.w(TAG, "no text-to-speech engine ($status)")
                tts = null; stopSpeaking(); publish(); return@TextToSpeech
            }
            ready = true
            tts?.setAudioAttributes(ATTRIBUTES)
            tts?.setOnUtteranceProgressListener(progress)
            if (_playing.value) speakFrom(index)
        }
    }

    private var line = ""

    /** Puts [text] in the session's title, for the glasses' Lyrics card (and the system's media controls). */
    private fun showLine(text: String) {
        val a = _article.value ?: return
        if (text.isBlank() || text == line) return
        line = text
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, text)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "${a.source} - ${a.title}")
            .putString(MediaMetadata.METADATA_KEY_ALBUM, a.source)
            .build())
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {
            val i = id?.toIntOrNull() ?: return
            index = i
            // Engines that don't report words still show each paragraph's first sentence.
            chunks.getOrNull(i)?.let { showLine(Reading.sentenceAt(it, 0)) }
        }

        // The word being spoken: show its sentence when that changes.
        override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) {
            val i = id?.toIntOrNull() ?: return
            chunks.getOrNull(i)?.let { showLine(Reading.sentenceAt(it, start)) }
        }
        override fun onDone(id: String?) {
            val i = id?.toIntOrNull() ?: return
            if (i == chunks.size - 1) {
                // The end: next time it starts again from the title.
                index = chunks.size
                stopSpeaking(); publish()
            }
        }
        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) { Log.w(TAG, "speech error at $id"); stopSpeaking(); publish() }
    }

    private fun publish() {
        val a = _article.value ?: return
        val playing = _playing.value
        session.setPlaybackState(PlaybackState.Builder()
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f, SystemClock.elapsedRealtime())
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP)
            .build())
        notifier.show(a.title, "Read aloud by paragraph · ${a.source}", playing, listOf(
            MediaNotifier.Button(BACK, android.R.drawable.ic_media_previous, "Previous paragraph"),
            MediaNotifier.playPause(playing),
            MediaNotifier.Button(FORWARD, android.R.drawable.ic_media_next, "Next paragraph")
        ), compact = listOf(0, 1, 2))
    }

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause() }
    }

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(ATTRIBUTES)
        .setOnAudioFocusChangeListener { if (it != AudioManager.AUDIOFOCUS_GAIN) pause() }
        .build()

    private companion object {
        const val NOTIFICATION_ID = 7302
        const val BACK = "back"
        const val FORWARD = "forward"
        const val TAG = "OpenMemoReader"
        // USAGE_ASSISTANT was inaudible on Bluetooth glasses (see PhoneVoice).
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}

/** Splitting and language for reading aloud, kept apart from Android's speech so they can be tested. */
object Reading {
    /** The title, then each paragraph; one longer than [max] is cut at sentence ends, or words if it must. */
    fun chunks(title: String, text: String, max: Int): List<String> =
        (listOf(title) + text.lines()).map { it.trim() }.filter { it.isNotEmpty() }
            .distinct().flatMap { split(it, max) }

    private fun split(paragraph: String, max: Int): List<String> {
        if (paragraph.length <= max) return listOf(paragraph)
        val out = mutableListOf<String>()
        var current = StringBuilder()
        for (piece in paragraph.split(Regex("(?<=[.!?])\\s+")).flatMap { s -> if (s.length <= max) listOf(s) else s.chunked(max) }) {
            if (current.isNotEmpty() && current.length + 1 + piece.length > max) { out += current.toString(); current = StringBuilder() }
            if (current.isNotEmpty()) current.append(' ')
            current.append(piece)
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }

    /** The sentence of [text] that [offset] falls in, trimmed. */
    fun sentenceAt(text: String, offset: Int): String {
        var start = 0
        for (m in SENTENCE_END.findAll(text)) {
            if (m.range.last >= offset) return text.substring(start, m.range.first).trim().ifEmpty { text.trim() }
            start = m.range.last + 1
        }
        return text.substring(start.coerceAtMost(text.length)).trim()
    }

    private val SENTENCE_END = Regex("(?<=[.!?…])\\s+")

    /** Hebrew for text in Hebrew script, else the phone's language. */
    fun locale(text: String): Locale =
        if (text.any { it in '֐'..'׿' }) Locale.forLanguageTag("he-IL") else Locale.getDefault()
}
