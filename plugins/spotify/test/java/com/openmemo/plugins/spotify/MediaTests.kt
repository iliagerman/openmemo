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

    @Test
    fun anEpisodeIsPlayedInItsLastThirtySeconds() {
        val hour = 3_600_000L
        assertEquals(false, Episodes.moved(null, hour - 31_000, hour).played)
        assertEquals(true, Episodes.moved(null, hour - 30_000, hour).played)
        // Played stays played, also when started again from the top.
        assertEquals(true, Episodes.moved(Progress(hour, hour, played = true), 5_000, hour).played)
        // Not knowing the length yet never counts as the end.
        assertEquals(false, Episodes.moved(null, 10_000, 0).played)
    }

    @Test
    fun playingStartsWhereTheUserStopped() {
        assertEquals(0L, Episodes.startAt(null))
        assertEquals(754_000L, Episodes.startAt(Progress(754_000, 3_600_000)))
        assertEquals(0L, Episodes.startAt(Progress(3_590_000, 3_600_000, played = true)))
    }

    @Test
    fun episodesSayHowMuchIsLeft() {
        assertEquals("Played", Episodes.label(Progress(1, 2, played = true), 0))
        assertEquals("12 min left", Episodes.label(Progress(48 * 60_000L, 60 * 60_000L), 0))
        assertEquals("1 h 2 min", Episodes.label(null, 3725))
        assertEquals("", Episodes.label(null, 0))
    }

    @Test
    fun markingPlayedAndUnplayedKeepsThePlace() {
        val halfway = Progress(1_800_000, 3_600_000)
        val marked = Episodes.markedPlayed(halfway, 0)
        assertEquals(true, marked.played)
        assertEquals(halfway, Episodes.unplayed(marked))
        // One that ran to the end starts over when marked unplayed.
        assertEquals(0L, Episodes.unplayed(Progress(3_600_000, 3_600_000, played = true)).positionMs)
        assertEquals(Progress(0, 754_000, played = true), Episodes.markedPlayed(null, 754))
    }

    @Test
    fun theSkipsAreTheOnesMaterialHasIconsFor() {
        assertEquals(listOf(5, 10, 30), MediaMath.SKIPS)
    }

    @Test
    fun theCardSaysWhatPreviousAndNextDo() {
        assert(MediaMath.buttonsHint(MediaMath.Kind.PODCAST, "OpenMemo").contains("episode"))
        assert(MediaMath.buttonsHint(MediaMath.Kind.READ_ALOUD, "OpenMemo").contains("paragraph"))
        assert(MediaMath.buttonsHint(MediaMath.Kind.OTHER, "Spotify").contains("track in Spotify"))
    }

    @Test
    fun aLyricLineInTheTitleIsNotANewTrack() {
        // Salt Player: the title is the lyric line, the artist carries the song.
        val line1 = MediaMath.Track("Eurus", "Enya - Caribbean Blue", "Shepherd Moons", 236_000)
        val line2 = line1.copy(title = "Afer Ventus")
        assertEquals(true, MediaMath.isNewTrack(null, line1, 0))
        assertEquals(false, MediaMath.isNewTrack(line1, line2, 40_000))
        val nextSong = MediaMath.Track("Angeles", "Enya - Angeles", "Shepherd Moons", 238_000)
        assertEquals(true, MediaMath.isNewTrack(line2, nextSong, 200))
    }

    @Test
    fun aNewTitleAtTheStartIsANewTrackEvenWithTheSameRest() {
        val a = MediaMath.Track("Part 1", "Show", "Album", 600_000)
        assertEquals(true, MediaMath.isNewTrack(a, a.copy(title = "Part 2"), 1_000))
        // Read aloud has no length and starts each sentence at position 0: still lines, not tracks.
        val sentence = MediaMath.Track("First sentence.", "Feed - Article", "Feed", 0)
        assertEquals(false, MediaMath.isNewTrack(sentence, sentence.copy(title = "Second sentence."), 0))
    }
}
