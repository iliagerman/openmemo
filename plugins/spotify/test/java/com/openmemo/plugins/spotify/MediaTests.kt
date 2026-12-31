package com.openmemo.plugins.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTests {
    private val spotify = SessionInfo("com.spotify.music", playing = false)
    private val podcasts = SessionInfo("de.danoeh.antennapod", playing = true)

    @Test
    fun followsWhicheverAppIsPlaying() {
        assertEquals(podcasts, MediaMath.pick(listOf(spotify, podcasts), current = spotify.packageName))
    }

    @Test
    fun keepsThePausedAppWhenNothingPlays() {
        val paused = podcasts.copy(playing = false)
        assertEquals(paused, MediaMath.pick(listOf(spotify, paused), current = paused.packageName))
        assertEquals(spotify, MediaMath.pick(listOf(spotify, paused), current = null))
        assertNull(MediaMath.pick(emptyList(), current = null))
    }

    @Test
    fun staysWithTheCurrentAppWhenTwoArePlaying() {
        val both = listOf(spotify.copy(playing = true), podcasts)
        assertEquals(podcasts, MediaMath.pick(both, current = podcasts.packageName))
    }

    @Test
    fun positionMovesOnlyWhilePlaying() {
        assertEquals(13_000L, MediaMath.position(10_000, updatedMs = 1_000, speed = 1.5f, playing = true, nowMs = 3_000, durationMs = 60_000))
        assertEquals(10_000L, MediaMath.position(10_000, updatedMs = 1_000, speed = 1f, playing = false, nowMs = 3_000, durationMs = 60_000))
        assertEquals(60_000L, MediaMath.position(59_000, updatedMs = 0 + 1, speed = 1f, playing = true, nowMs = 10_001, durationMs = 60_000))
    }

    @Test
    fun seeksStayInsideTheTrack() {
        assertEquals(0L, MediaMath.clamp(-20_000, 60_000))
        assertEquals(60_000L, MediaMath.clamp(90_000, 60_000))
        assertEquals(90_000L, MediaMath.clamp(90_000, 0))
    }

    @Test
    fun timesReadAsClockTimes() {
        assertEquals("1:15", MediaMath.time(75_000))
        assertEquals("1:02:05", MediaMath.time(3_725_000))
        assertEquals("0:00", MediaMath.time(-5))
    }
}
