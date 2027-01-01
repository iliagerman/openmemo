package com.openmemo.plugins.spotify

/** A media session as far as choosing one goes. */
data class SessionInfo(val packageName: String, val playing: Boolean)

/** The arithmetic behind the Media page, kept apart from Android so it can be tested. */
object MediaMath {
    /**
     * The session the Media page follows: one that's playing (the current one if it still is), else the current one
     * if it's still there, else the system's first (its most recent).
     */
    fun pick(sessions: List<SessionInfo>, current: String?): SessionInfo? =
        sessions.firstOrNull { it.playing && it.packageName == current }
            ?: sessions.firstOrNull { it.playing }
            ?: sessions.firstOrNull { it.packageName == current }
            ?: sessions.firstOrNull()

    /** Where playback is [nowMs] after the player last reported [positionMs] at [updatedMs], moving at [speed]. */
    fun position(positionMs: Long, updatedMs: Long, speed: Float, playing: Boolean, nowMs: Long, durationMs: Long): Long {
        val moved = if (playing && updatedMs > 0) ((nowMs - updatedMs) * speed).toLong() else 0L
        return clamp(positionMs + moved, durationMs)
    }

    /** A seek target kept inside the track; [durationMs] of 0 or less means unknown, so only the start bounds it. */
    fun clamp(targetMs: Long, durationMs: Long): Long =
        if (durationMs > 0) targetMs.coerceIn(0, durationMs) else targetMs.coerceAtLeast(0)

    /** 75_000 → "1:15", 3_725_000 → "1:02:05". */
    fun time(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val (h, m, sec) = Triple(s / 3600, s / 60 % 60, s % 60)
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** What identifies a track, beyond its title. */
    data class Track(val title: String, val artist: String, val album: String, val durationMs: Long)

    /**
     * Whether [next] is a new track, worth a pop-up on the glasses. Some players (Salt Player) put the current lyric
     * line in the title as the song plays, keeping the rest: a title that changes mid-song with the same artist,
     * album and length is a lyric line. A new title near the start ([START_MS]) of a track with a known length is a
     * new track even so; without a length (OpenMemo's read aloud, whose title is the sentence) it's a line.
     */
    fun isNewTrack(previous: Track?, next: Track, positionMs: Long): Boolean = when {
        previous == null -> true
        previous.artist != next.artist || previous.album != next.album || previous.durationMs != next.durationMs -> true
        previous.title != next.title -> next.durationMs > 0 && positionMs < START_MS
        else -> false
    }

    private const val START_MS = 5_000L

    /** The skips on the Media page, in seconds: the ones Material has circled icons for. */
    val SKIPS = listOf(5, 10, 30)

    /** What's on the player card: Previous and Next mean something different for each. */
    enum class Kind { PODCAST, READ_ALOUD, OTHER }

    /** One line under the player card saying what Previous and Next do here, on the phone and on the glasses. */
    fun buttonsHint(kind: Kind, appName: String): String = when (kind) {
        Kind.PODCAST -> "⏮ ⏭ go to the older or newer episode; the circled buttons skip within it. " +
            "The glasses' Previous and Next skip 30 seconds."
        Kind.READ_ALOUD -> "Read aloud is text, so there's no position bar: ⏮ ⏭, and the glasses' Previous and Next, " +
            "go back or on a paragraph."
        Kind.OTHER -> "⏮ ⏭, and the glasses' Previous and Next, change the track in $appName."
    }
}
