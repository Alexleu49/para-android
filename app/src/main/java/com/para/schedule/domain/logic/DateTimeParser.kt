package com.para.schedule.domain.logic

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TimeRange(
    val start: LocalTime,
    val end: LocalTime
)

data class HeaderMetadata(
    val academicYear: String?,
    val weekNumber: Int?
)

object DateTimeParser {

    private val russianMonths = mapOf(
        "января" to 1, "февраля" to 2, "марта" to 3, "апреля" to 4,
        "мая" to 5, "июня" to 6, "июля" to 7, "августа" to 8,
        "сентября" to 9, "октября" to 10, "ноября" to 11, "декабря" to 12,
        "январь" to 1, "февраль" to 2, "март" to 3, "апрель" to 4,
        "май" to 5, "июнь" to 6, "июль" to 7, "август" to 8,
        "сентябрь" to 9, "октябрь" to 10, "ноябрь" to 11, "декабрь" to 12
    )

    private val shortRuDays = mapOf(
        DayOfWeek.MONDAY to "Пн",
        DayOfWeek.TUESDAY to "Вт",
        DayOfWeek.WEDNESDAY to "Ср",
        DayOfWeek.THURSDAY to "Чт",
        DayOfWeek.FRIDAY to "Пт",
        DayOfWeek.SATURDAY to "Сб",
        DayOfWeek.SUNDAY to "Вс"
    )

    private val fullRuDays = mapOf(
        DayOfWeek.MONDAY to "Понедельник",
        DayOfWeek.TUESDAY to "Вторник",
        DayOfWeek.WEDNESDAY to "Среда",
        DayOfWeek.THURSDAY to "Четверг",
        DayOfWeek.FRIDAY to "Пятница",
        DayOfWeek.SATURDAY to "Суббота",
        DayOfWeek.SUNDAY to "Воскресенье"
    )

    private val genitiveRuMonths = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря"
    )

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun formatTime(time: LocalTime): String = time.format(timeFormatter)

    fun formatTimeRange(start: LocalTime, end: LocalTime): String =
        "${formatTime(start)}–${formatTime(end)}"

    fun shortDayName(dayOfWeek: DayOfWeek): String = shortRuDays[dayOfWeek] ?: ""

    fun fullDayName(dayOfWeek: DayOfWeek): String = fullRuDays[dayOfWeek] ?: ""

    fun formatDateRussian(date: LocalDate): String =
        "${date.dayOfMonth} ${genitiveRuMonths[date.monthValue - 1]}"

    fun formatDayWithDateRussian(date: LocalDate): String =
        "${fullDayName(date.dayOfWeek)}, ${formatDateRussian(date)}"

    fun formatDateRange(start: LocalDate, end: LocalDate): String {
        return if (start.month == end.month && start.year == end.year) {
            "${start.dayOfMonth}–${end.dayOfMonth} ${genitiveRuMonths[end.monthValue - 1]} ${end.year}"
        } else if (start.year == end.year) {
            "${formatDateRussian(start)} – ${formatDateRussian(end)} ${end.year}"
        } else {
            "${formatDateRussian(start)} ${start.year} – ${formatDateRussian(end)} ${end.year}"
        }
    }

    /**
     * Parses header text such as "Расписание занятий 2026-2027 учебный год 13-я неделя".
     */
    fun parseHeaderMetadata(rawHeader: String): HeaderMetadata {
        val cleaned = normalizeOcrDigitsInNumbers(rawHeader)
            .replace('—', '-')
            .replace('–', '-')

        val yearMatch = Regex("(20\\d{2})\\s*[-/]\\s*(20\\d{2})").find(cleaned)
        val academicYear = yearMatch?.let { "${it.groupValues[1]}–${it.groupValues[2]}" }

        val weekMatch = Regex("(\\d{1,2})\\s*(?:-?\\s*[яйе]|нед\\w*)").find(cleaned.lowercase())
            ?: Regex("неделя\\s*№?\\s*(\\d{1,2})").find(cleaned.lowercase())
        val weekNumber = weekMatch?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..53 }

        return HeaderMetadata(academicYear = academicYear, weekNumber = weekNumber)
    }

    /**
     * Parses date formats like "07.12.26", "07.12.2026", "7/12/26", "7 декабря 2026", "07 12 26".
     */
    fun parseDate(raw: String, fallbackYear: Int = LocalDate.now().year): LocalDate? {
        if (raw.isBlank()) return null
        val normalized = normalizeOcrDigitsInNumbers(raw)
            .replace(',', '.')
            .replace(':', '.')
            .replace('/', '.')
            .replace('-', '.')
            .trim()

        // Numeric dd.MM.yy or dd.MM.yyyy
        val numericMatch = Regex("(\\d{1,2})\\s*[.\\s]\\s*(\\d{1,2})\\s*[.\\s]\\s*(\\d{2,4})").find(normalized)
        if (numericMatch != null) {
            val day = numericMatch.groupValues[1].toIntOrNull()
            val month = numericMatch.groupValues[2].toIntOrNull()
            val yearRaw = numericMatch.groupValues[3].toIntOrNull()
            if (day != null && month != null && yearRaw != null) {
                val year = if (yearRaw < 100) 2000 + yearRaw else yearRaw
                if (month in 1..12 && day in 1..31 && year in 2020..2099) {
                    return runCatching { LocalDate.of(year, month, day) }.getOrNull()
                }
            }
        }

        // Compact 6 digits from vertical OCR without dots, e.g. "071226"
        val compactDigits = normalized.filter { it.isDigit() }
        if (compactDigits.length == 6 || compactDigits.length == 8) {
            val day = compactDigits.substring(0, 2).toIntOrNull()
            val month = compactDigits.substring(2, 4).toIntOrNull()
            val yearRaw = compactDigits.substring(4).toIntOrNull()
            if (day != null && month != null && yearRaw != null) {
                val year = if (yearRaw < 100) 2000 + yearRaw else yearRaw
                if (month in 1..12 && day in 1..31 && year in 2020..2099) {
                    return runCatching { LocalDate.of(year, month, day) }.getOrNull()
                }
            }
        }

        // Textual Russian date e.g. "7 декабря" or "7 декабря 2026"
        val lower = raw.lowercase().trim()
        val textMatch = Regex("(\\d{1,2})\\s+([а-яё]+)(?:\\s+(20\\d{2}))?").find(lower)
        if (textMatch != null) {
            val day = textMatch.groupValues[1].toIntOrNull()
            val monthWord = textMatch.groupValues[2]
            val year = textMatch.groupValues[3].toIntOrNull() ?: fallbackYear
            val month = russianMonths[monthWord]
            if (day != null && month != null) {
                return runCatching { LocalDate.of(year, month, day) }.getOrNull()
            }
        }

        return null
    }

    /**
     * Parses time intervals like "8.00 - 9.20", "08:00–09:20", "9.30-10.50", "13.00 - 14.20".
     */
    fun parseTimeRange(raw: String): TimeRange? {
        if (raw.isBlank()) return null
        val normalized = normalizeOcrDigitsInNumbers(raw)
            .replace('—', '-')
            .replace('–', '-')
            .replace('−', '-')
            .replace(',', '.')
            .replace(':', '.')
            .trim()

        val match = Regex("(\\d{1,2})\\s*[.:;]\\s*(\\d{2})\\s*-\\s*(\\d{1,2})\\s*[.:;]\\s*(\\d{2})")
            .find(normalized)
            ?: Regex("(\\d{1,2})\\s*(\\d{2})\\s*-\\s*(\\d{1,2})\\s*(\\d{2})").find(normalized)
            ?: return null

        val sh = match.groupValues[1].toIntOrNull() ?: return null
        val sm = match.groupValues[2].toIntOrNull() ?: return null
        val eh = match.groupValues[3].toIntOrNull() ?: return null
        val em = match.groupValues[4].toIntOrNull() ?: return null

        if (sh !in 6..22 || eh !in 6..23 || sm !in 0..59 || em !in 0..59) return null
        val start = runCatching { LocalTime.of(sh, sm) }.getOrNull() ?: return null
        val end = runCatching { LocalTime.of(eh, em) }.getOrNull() ?: return null
        if (!end.isAfter(start)) return null
        return TimeRange(start = start, end = end)
    }

    /**
     * Repairs common single-digit OCR confusions inside date/time/number strings.
     */
    fun normalizeOcrDigitsInNumbers(input: String): String {
        val sb = StringBuilder(input.length)
        for (i in input.indices) {
            val ch = input[i]
            val nearDigit = (i > 0 && (input[i - 1].isDigit() || input[i - 1] in ".:-/")) ||
                (i + 1 < input.length && (input[i + 1].isDigit() || input[i + 1] in ".:-/"))
            sb.append(
                if (nearDigit) {
                    when (ch) {
                        'О', 'O', 'о', 'o' -> '0'
                        'I', 'l', '|' -> '1'
                        'З', 'з' -> '3'
                        'Б', 'б' -> '6'
                        'S' -> '5'
                        else -> ch
                    }
                } else {
                    ch
                }
            )
        }
        return sb.toString()
    }
}
