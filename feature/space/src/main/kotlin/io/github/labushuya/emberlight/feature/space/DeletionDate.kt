package io.github.labushuya.emberlight.feature.space

import android.icu.text.DateTimePatternGenerator
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Wann ein beendeter Space gelöscht wird, relativ zu heute (Zeitzone des Geräts). */
internal sealed interface DeletionDay {
    /** Heute, oder das Datum liegt schon in der Vergangenheit und die Löschung läuft gleich. */
    data object Today : DeletionDay

    data object Tomorrow : DeletionDay

    /** Ein bestimmter Tag. [withYear] nur, wenn das Jahr von heute abweicht. */
    data class On(
        val date: LocalDate,
        val withYear: Boolean,
    ) : DeletionDay
}

/**
 * Ordnet den Zeitpunkt des Löschens einem Tag zu. Grundlage ist dieselbe Frist wie beim automatischen Löschen
 * (`RetentionRules.effectiveUntil`, siehe `RetentionReminderPlanner.purgeAt`). Der Tag wird in der Zeitzone des Geräts
 * bestimmt, damit „heute“ und „morgen“ zum Kalender des Nutzers passen.
 */
internal fun deletionDay(
    untilMillis: Long,
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): DeletionDay {
    val day = Instant.ofEpochMilli(untilMillis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    return when {
        !day.isAfter(today) -> DeletionDay.Today
        day == today.plusDays(1) -> DeletionDay.Tomorrow
        else -> DeletionDay.On(day, withYear = day.year != today.year)
    }
}

/**
 * Datum ohne Uhrzeit in der Form der Sprache, etwa „9. Januar“ auf Deutsch und „January 9“ auf Englisch. Das Jahr kommt
 * nur dazu, wenn [withYear] gilt. Das Muster liefert ICU, damit die Reihenfolge je Sprache stimmt.
 */
internal fun formatDeletionDate(
    date: LocalDate,
    withYear: Boolean,
    locale: Locale = Locale.getDefault(),
): String {
    val skeleton = if (withYear) "yMMMMd" else "MMMMd"
    val pattern = DateTimePatternGenerator.getInstance(locale).getBestPattern(skeleton)
    return DateTimeFormatter.ofPattern(pattern, locale).format(date)
}

/** Text „Wird heute / morgen / am … gelöscht“ für einen beendeten Space. Nutzertexte stehen in `strings.xml`. */
@Composable
internal fun deletionText(
    untilMillis: Long,
    nowMillis: Long,
): String =
    when (val day = deletionDay(untilMillis, nowMillis)) {
        DeletionDay.Today -> stringResource(R.string.space_deletion_today)
        DeletionDay.Tomorrow -> stringResource(R.string.space_deletion_tomorrow)
        is DeletionDay.On -> stringResource(R.string.space_deletion_on, formatDeletionDate(day.date, day.withYear))
    }
