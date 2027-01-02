package io.github.labushuya.emberlight.feature.space

import io.github.labushuya.emberlight.share.space.retention.RetentionRules
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Löschdatum beendeter Spaces (ADR 0021): heute, morgen, ein Datum, Jahreswechsel, Zeitzone und Sprache. Die Frist kommt
 * aus derselben Rechnung wie das automatische Löschen ([RetentionRules.effectiveUntil]).
 */
@RunWith(RobolectricTestRunner::class)
class DeletionDateTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun millis(
        date: String,
        time: String,
        zone: ZoneId = berlin,
    ): Long = ZonedDateTime.of(LocalDate.parse(date), java.time.LocalTime.parse(time), zone).toInstant().toEpochMilli()

    @Test
    fun aDeadlineOnTheSameDayIsToday() {
        val now = millis("2027-01-02", "08:00")
        val until = millis("2027-01-02", "22:00")

        assertEquals(DeletionDay.Today, deletionDay(until, now, berlin))
    }

    @Test
    fun aDeadlineInThePastIsTodayBecauseTheDeletionIsDue() {
        val now = millis("2027-01-02", "08:00")
        val until = millis("2027-01-01", "09:00")

        assertEquals(DeletionDay.Today, deletionDay(until, now, berlin))
    }

    @Test
    fun theNextDayIsTomorrow() {
        val now = millis("2027-01-02", "23:30")
        val until = millis("2027-01-03", "00:10")

        assertEquals(DeletionDay.Tomorrow, deletionDay(until, now, berlin))
    }

    @Test
    fun aLaterDayCarriesItsDateWithoutYearInTheSameYear() {
        val now = millis("2027-01-02", "08:00")
        val until = millis("2027-01-09", "12:00")

        assertEquals(DeletionDay.On(LocalDate.of(2027, 1, 9), withYear = false), deletionDay(until, now, berlin))
    }

    @Test
    fun aDateAcrossTheNewYearKeepsTheYear() {
        val now = millis("2026-12-30", "08:00")
        val until = millis("2027-01-04", "12:00")

        assertEquals(DeletionDay.On(LocalDate.of(2027, 1, 4), withYear = true), deletionDay(until, now, berlin))
    }

    @Test
    fun newYearsEveIsTomorrowAcrossTheYearChange() {
        val now = millis("2026-12-31", "20:00")
        val until = millis("2027-01-01", "03:00")

        assertEquals(DeletionDay.Tomorrow, deletionDay(until, now, berlin))
    }

    @Test
    fun theDayIsTakenInTheDeviceZone() {
        // 23:30 UTC am 2. Januar ist in Berlin schon der 3. Januar. Ein Ende am 4. Januar ist dort „morgen“, in UTC noch zwei Tage.
        val now = millis("2027-01-02", "23:30", ZoneId.of("UTC"))
        val until = millis("2027-01-04", "12:00", berlin)

        assertEquals(DeletionDay.Tomorrow, deletionDay(until, now, berlin))
        assertEquals(
            DeletionDay.On(LocalDate.of(2027, 1, 4), withYear = false),
            deletionDay(until, now, ZoneId.of("UTC")),
        )
    }

    @Test
    fun theDateFollowsTheLanguageGermanAndEnglish() {
        val day = LocalDate.of(2027, 1, 9)

        assertEquals("9. Januar", formatDeletionDate(day, withYear = false, locale = Locale.GERMAN))
        assertEquals("January 9", formatDeletionDate(day, withYear = false, locale = Locale.US))
        assertEquals("9. Januar 2027", formatDeletionDate(day, withYear = true, locale = Locale.GERMAN))
    }

    @Test
    fun theDeletionDayMatchesTheAutomaticDeletionOfTheRetention() {
        // Dieselbe Frist wie beim automatischen Löschen: Ende plus Frist in Tagen, ohne Änderung des Gastgebers.
        val endedAt = millis("2027-01-01", "10:00")
        val until = RetentionRules.effectiveUntil(endedAt, retentionDays = 7, changedUntil = null)
        val now = millis("2027-01-02", "08:00")

        assertEquals(
            DeletionDay.On(LocalDate.of(2027, 1, 8), withYear = false),
            deletionDay(until, now, berlin),
        )
    }

    @Test
    fun immediateDeletionIsToday() {
        val endedAt = millis("2027-01-02", "10:00")
        val until = RetentionRules.effectiveUntil(endedAt, retentionDays = 0, changedUntil = null)

        assertEquals(DeletionDay.Today, deletionDay(until, millis("2027-01-02", "10:05"), berlin))
    }
}
