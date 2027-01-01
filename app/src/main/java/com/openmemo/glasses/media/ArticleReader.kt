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
import android.media.MediaPlayer
import android.os.Bundle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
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
 * shade control it. Previous and Next move a paragraph; pause and play carry on mid-sentence.
 *
 * The engine renders each sentence to a file (a couple ahead) and OpenMemo plays them itself. Android follows
 * the app that's making the sound, so this makes read aloud the phone's playing media, whose track details
 * Android passes to the glasses. Like Salt Player with lyrics, the title is the sentence being spoken and the
 * artist is "source - article", so the glasses' Lyrics card shows the article line by line as it's read.
 */
class ArticleReader(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val dir = File(context.cacheDir, "read-aloud")
    private var tts: TextToSpeech? = null
    private var engineReady: CompletableDeferred<TextToSpeech?>? = null
    private var pieces: List<Reading.Piece> = emptyList()
    private var index = 0
    private var rate = 1f
    private var job: Job? = null
    private var player: MediaPlayer? = null
    private val resumed = MutableStateFlow(true)
    /** Counts articles, so a sentence still rendering for an earlier one isn't taken for this one's. */
    private var generation = 0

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
        if (_article.value?.key == article.key) { resume(); return }
        close()
        generation++
        rate = speed
        _article.value = article
        pieces = Reading.pieces(article.title, article.text, TextToSpeech.getMaxSpeechInputLength())
        index = 0
        line = ""
        showLine(article.title)
        session.isActive = true
        resume()
    }

    fun resume() {
        if (_article.value == null || _playing.value) return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        _playing.value = true
        context.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        publish()
        if (job?.isActive == true) { player?.start(); resumed.value = true }
        else playFrom(if (index >= pieces.size) 0 else index)
    }

    fun pause() {
        if (!_playing.value) return
        resumed.value = false
        runCatching { player?.takeIf { it.isPlaying }?.pause() }
        stopped()
        publish()
    }

    /** Moves [by] paragraphs and reads on from there if it was reading. */
    fun jump(by: Int) {
        if (_article.value == null || pieces.isEmpty()) return
        index = Reading.paragraphStart(pieces, index, by)
        chunkLine(index)
        if (_playing.value) playFrom(index) else { tts?.stop(); waiting.clear(); job?.cancel(); releasePlayer() }
    }

    /** Stops and unloads the article. */
    fun close() {
        if (_playing.value) stopped()
        job?.cancel(); job = null
        releasePlayer()
        waiting.clear()
        tts?.stop()
        dir.deleteRecursively()
        _article.value = null
        session.isActive = false
        notifier.hide()
    }

    /**
     * Plays each piece from [from], showing each as it starts. The engine renders them one at a time (SherpaTTS cut
     * sentences short when asked for the next, or given its voice again, mid-render), at most [AHEAD] ahead.
     */
    private fun playFrom(from: Int) {
        if (job?.isActive == true) {
            // Whatever the engine is still rendering for the old place must not overlap the new.
            tts?.stop(); waiting.clear()
        }
        job?.cancel()
        releasePlayer()
        resumed.value = true
        job = scope.launch {
            val ready = Channel<Pair<Int, File?>>(AHEAD)
            launch {
                val engine = engine()
                engine?.setSpeechRate(rate)
                engine?.setLanguage(Reading.locale(_article.value?.text.orEmpty()))
                for (j in from until pieces.size) ready.send(j to render(j))
                ready.close()
            }
            for ((i, file) in ready) {
                index = i
                file ?: continue
                resumed.first { it }
                playFile(file, Reading.displayLines(pieces[i].text))
                runCatching { file.delete() }
            }
            // The end: next time it starts again from the title.
            index = pieces.size
            if (_playing.value) stopped()
            publish()
        }
    }

    private fun chunkLine(i: Int) = pieces.getOrNull(i)?.let { showLine(it.text) }

    /**
     * Plays [file], showing [lines] in turn: the glasses show 63 characters of a title, so a longer sentence goes by
     * in parts, each for its share of the sentence's length.
     */
    private suspend fun playFile(file: File, lines: List<String>) = coroutineScope {
        lines.firstOrNull()?.let(::showLine)
        val follow = if (lines.size < 2) null else launch {
            val total = lines.sumOf { it.length }.toDouble()
            var shownUpTo = lines[0].length
            for (next in lines.drop(1)) {
                // Wait until playback reaches the next part's share (paused time doesn't count).
                while (true) {
                    val mp = player
                    if (mp != null && runCatching { mp.duration > 0 && mp.currentPosition >= mp.duration * (shownUpTo / total) }.getOrDefault(false)) break
                    delay(100)
                }
                showLine(next)
                shownUpTo += next.length
            }
        }
        playSound(file)
        follow?.cancel()
    }

    private suspend fun playSound(file: File) = suspendCancellableCoroutine { cont ->
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(ATTRIBUTES)
        // A finished player is let go at once: starting it again (on resume) would replay its sentence.
        mp.setOnCompletionListener { if (player === mp) releasePlayer(); if (cont.isActive) cont.resume(Unit) }
        mp.setOnErrorListener { _, what, _ -> Log.w(TAG, "playing a sentence failed ($what)"); if (cont.isActive) cont.resume(Unit); true }
        runCatching { mp.setDataSource(file.path); mp.prepare(); mp.start() }
            .onFailure { Log.w(TAG, "sentence file: ${it.message}"); if (cont.isActive) cont.resume(Unit) }
        cont.invokeOnCancellation { scope.launch { if (player === mp) releasePlayer() } }
    }

    private fun releasePlayer() {
        runCatching { player?.release() }
        player = null
    }

    /** Renders piece [i] to a file and waits for it; null if the engine couldn't. */
    private suspend fun render(i: Int): File? {
        val engine = engine() ?: return null
        val done = CompletableDeferred<File?>()
        dir.mkdirs()
        val id = "$generation:$i"
        val file = File(dir, "$generation-$i.wav")
        waiting[id] = done to file
        if (engine.synthesizeToFile(pieces[i].text, Bundle(), file, id) != TextToSpeech.SUCCESS) {
            waiting.remove(id); return null
        }
        return done.await()
    }

    private val waiting = java.util.concurrent.ConcurrentHashMap<String, Pair<CompletableDeferred<File?>, File>>()

    private suspend fun engine(): TextToSpeech? {
        val pending = engineReady ?: CompletableDeferred<TextToSpeech?>().also { d ->
            engineReady = d
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status != TextToSpeech.SUCCESS) { Log.w(TAG, "no text-to-speech engine ($status)"); d.complete(null) }
                else { tts?.setOnUtteranceProgressListener(progress); d.complete(tts) }
            }
        }
        return pending.await()
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {}
        override fun onDone(id: String?) {
            val (done, file) = waiting.remove(id) ?: return
            // Some engines (SherpaTTS) report done before the file is whole, or with a header that undercounts the
            // sound: wait for the file to stop growing, then set the header's lengths from its size.
            scope.launch(Dispatchers.IO) {
                var size = -1L
                repeat(20) { if (file.length() == size) return@repeat; size = file.length(); kotlinx.coroutines.delay(50) }
                runCatching { Wav.fixLengths(file) }.onFailure { Log.w(TAG, "wav header: ${it.message}") }
                done.complete(file)
            }
        }
        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) { Log.w(TAG, "rendering $id failed"); waiting.remove(id)?.first?.complete(null) }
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

    /** Paused or done: lets go of focus and the unplug watch. */
    private fun stopped() {
        _playing.value = false
        runCatching { context.unregisterReceiver(noisy) }
        audio.abandonAudioFocusRequest(focus)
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
        .setOnAudioFocusChangeListener { if (it != AudioManager.AUDIOFOCUS_GAIN) scope.launch { pause() } }
        .build()

    private companion object {
        const val NOTIFICATION_ID = 7302
        const val BACK = "back"
        const val FORWARD = "forward"
        const val AHEAD = 2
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

    /** The longest title the glasses' Lyrics card shows in full (measured: longer ones are cut at 63). */
    const val LINE_MAX = 63

    /** [text] as lines of at most [max] characters, broken after a comma or other pause if there's one, else a space. */
    fun displayLines(text: String, max: Int = LINE_MAX): List<String> {
        val out = mutableListOf<String>()
        var rest = text.trim()
        while (rest.length > max) {
            val window = rest.substring(0, max + 1)
            val pause = Regex("[,;:—–)]\\s").findAll(window).lastOrNull()?.range?.first?.plus(1)
            val cut = pause?.takeIf { it >= max / 3 } ?: window.lastIndexOf(' ').takeIf { it > 0 } ?: max
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }

    /** A sentence to speak (or a cut of a long one), and the paragraph it's in (0 is the title). */
    data class Piece(val text: String, val paragraph: Int)

    /** The title, then each paragraph's sentences, each at most [max] long: spoken and shown one at a time. */
    fun pieces(title: String, text: String, max: Int): List<Piece> =
        chunks(title, text, max).flatMapIndexed { p, chunk ->
            chunk.split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }.map { Piece(it, p) }
        }

    /** The first piece of the paragraph [by] paragraphs from the one piece [at] is in. */
    fun paragraphStart(pieces: List<Piece>, at: Int, by: Int): Int {
        if (pieces.isEmpty()) return 0
        val here = pieces[at.coerceIn(0, pieces.size - 1)].paragraph
        val target = (here + by).coerceIn(0, pieces.last().paragraph)
        return pieces.indexOfFirst { it.paragraph == target }
    }

    private val SENTENCE_END = Regex("(?<=[.!?…])\\s+")

    /** Hebrew for text in Hebrew script, else the phone's language. */
    fun locale(text: String): Locale =
        if (text.any { it in '֐'..'׿' }) Locale.forLanguageTag("he-IL") else Locale.getDefault()
}

/** WAV files as speech engines write them. */
object Wav {
    /**
     * Sets the RIFF and data chunk lengths from the file's real size, for engines that write them before the
     * sound is all there. A file that isn't RIFF/WAVE, or has no data chunk, is left alone.
     */
    fun fixLengths(file: File) {
        java.io.RandomAccessFile(file, "rw").use { f ->
            if (f.length() < 12) return
            val head = ByteArray(12).also { f.readFully(it) }
            if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WAVE") return
            var pos = 12L
            while (pos + 8 <= f.length()) {
                f.seek(pos)
                val id = ByteArray(4).also { f.readFully(it) }
                val size = Integer.reverseBytes(f.readInt()).toLong() and 0xFFFFFFFFL
                if (String(id, Charsets.US_ASCII) == "data") {
                    f.seek(pos + 4); f.writeInt(Integer.reverseBytes((f.length() - pos - 8).toInt()))
                    f.seek(4); f.writeInt(Integer.reverseBytes((f.length() - 8).toInt()))
                    return
                }
                pos += 8 + size + (size and 1)
            }
        }
    }
}
