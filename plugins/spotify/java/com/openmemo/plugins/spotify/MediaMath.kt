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

    /** The skips on the Media page, in seconds. */
    val SKIPS = listOf(10, 20, 30)
}
