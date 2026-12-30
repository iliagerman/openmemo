package com.openmemo.glasses

import com.openmemo.glasses.service.glassesTimeLabel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

/** The time under an event's title on the glasses' Calendar card. */
class CalendarTimeLabelTests {
    private val la = TimeZone.getTimeZone("America/Los_Angeles")
    private val now = 1_798_667_400_000L // Wed 2026-12-30 13:50 in Los Angeles
    private fun at(h: Int, m: Int, days: Int = 0) = now + ((h - 13) * 60 + (m - 50)) * 60_000L + days * 86_400_000L

    @Test fun todayIsJustTheRange_asTheOfficialAppWritesIt() {
        // The official app sent "13:51 – 14:51" for a 13:51 to 14:51 event (HCI capture).
        assertEquals("13:51 – 14:51", glassesTimeLabel(at(13, 51), at(14, 51), false, now, la, true, Locale.US))
    }

    @Test fun anotherDayStartsWithItsWeekday() {
        assertEquals("Fri 09:00 – 10:00", glassesTimeLabel(at(9, 0, 2), at(10, 0, 2), false, now, la, true, Locale.US))
    }

    @Test fun followsTheTwelveHourClock() {
        assertEquals("1:51 PM – 2:51 PM", glassesTimeLabel(at(13, 51), at(14, 51), false, now, la, false, Locale.US))
    }

    @Test fun allDayEventsUseTheirOwnDate() {
        val utcMidnightFri = 1_798_761_600_000L // 2027-01-01 00:00 UTC
        assertEquals("Fri, all day", glassesTimeLabel(utcMidnightFri, utcMidnightFri + 86_400_000L, true, now, la, true, Locale.US))
        val utcMidnightWed = utcMidnightFri - 2 * 86_400_000L
        assertEquals("All day", glassesTimeLabel(utcMidnightWed, utcMidnightWed + 86_400_000L, true, now, la, true, Locale.US))
    }

    @Test fun anEventWithoutAnEndShowsItsStart() {
        assertEquals("13:51", glassesTimeLabel(at(13, 51), 0, false, now, la, true, Locale.US))
    }
}

/** The order of the Calendar card's events on the wire. */
class CalendarOrderTests {
    @Test fun theNextEventGoesLast_withTheHighestId_soTheGlassesShowItOnTop() {
        fun ev(title: String, start: Long) = com.openmemo.glasses.service.CalendarEventItem(1, title, start, start + 1, "", false, "t")
        val sent = com.openmemo.glasses.service.glassesCalendarPayloads(listOf(ev("next", 1), ev("later", 2), ev("last", 3))) { it }
        assertEquals(listOf("last", "later", "next"), sent.map { it.title })
        assertEquals(listOf(1, 2, 3), sent.map { it.id })
    }
}
