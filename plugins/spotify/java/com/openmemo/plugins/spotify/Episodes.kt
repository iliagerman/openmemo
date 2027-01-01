package com.openmemo.plugins.spotify

/** How far into an episode the user got. [durationMs] is 0 until the player knows it. */
data class Progress(val positionMs: Long, val durationMs: Long, val played: Boolean = false)

/** The rules for resuming and finishing episodes, kept apart from the player so they can be tested. */
object Episodes {
    /** The last stretch counted as the end: outros and ads are often skipped. */
    const val END_MS = 30_000L

    /** [old] moved to [positionMs]; reaching the last [END_MS] marks it played, and it stays played. */
    fun moved(old: Progress?, positionMs: Long, durationMs: Long): Progress {
        val duration = durationMs.takeIf { it > 0 } ?: old?.durationMs ?: 0
        val ended = duration > 0 && positionMs >= duration - END_MS
        return Progress(positionMs.coerceAtLeast(0), duration, played = old?.played == true || ended)
    }

    /** Marked played by hand: kept where it was, so marking it unplayed again loses nothing. */
    fun markedPlayed(p: Progress?, feedDurationSec: Long) =
        (p ?: Progress(0, feedDurationSec * 1000)).copy(played = true)

    /** Marked unplayed: back to where it was, or to the start if it had reached the end. */
    fun unplayed(p: Progress) =
        p.copy(played = false, positionMs = if (p.durationMs > 0 && p.positionMs >= p.durationMs - END_MS) 0 else p.positionMs)

    /** Where playing starts: where the user stopped, or the beginning for a new or played episode. */
    fun startAt(p: Progress?): Long = if (p == null || p.played) 0 else p.positionMs

    /** The line under an episode: "Played", "12 min left", or its length. */
    fun label(p: Progress?, feedDurationSec: Long): String = when {
        p?.played == true -> "Played"
        p != null && p.positionMs > 0 && p.durationMs > 0 -> "${minutes(p.durationMs - p.positionMs)} left"
        feedDurationSec > 0 -> minutes(feedDurationSec * 1000)
        else -> ""
    }

    private fun minutes(ms: Long): String {
        val m = ((ms + 30_000) / 60_000).coerceAtLeast(1)
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }
}
