package de.viva.training.util

import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

object BerlinTime {
    val zone: ZoneId = ZoneId.of("Europe/Berlin")
    private val dateFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT)
    private val germanDateFormatter = DateTimeFormatter.ofPattern("EEEE, d. MMMM uuuu", Locale.GERMAN)

    fun today(clock: Clock = Clock.system(zone)): LocalDate = LocalDate.now(clock.withZone(zone))

    fun parseDate(value: String): LocalDate {
        val parsed = LocalDate.parse(value, dateFormatter)
        require(dateFormatter.format(parsed) == value) { "Datum muss genau das Format JJJJ-MM-TT haben." }
        return parsed
    }

    fun nowIso(clock: Clock = Clock.system(zone)): String = OffsetDateTime.now(clock.withZone(zone))
        .truncatedTo(ChronoUnit.SECONDS)
        .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    fun parseTimestamp(value: String): OffsetDateTime = OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    fun durationSeconds(startedAt: String, endedAt: String): Int {
        val seconds = Duration.between(parseTimestamp(startedAt), parseTimestamp(endedAt)).seconds
        require(seconds >= 0 && seconds <= Int.MAX_VALUE) { "Die Trainingsdauer ist ungültig." }
        return seconds.toInt()
    }

    fun formatGerman(date: LocalDate): String = germanDateFormatter.format(date)
}
