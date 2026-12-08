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
     * Parses time intervals like "8.00 - 9.20", "08:00–09:20", "8:00-9:20",
     * "08.00 — 09.20", "13.00 - 14.20", "17.30 - 18.50", including OCR noise.
     */
    fun parseTimeRange(raw: String): TimeRange? {
        if (raw.isBlank()) return null
        val preNormalized = raw
            .replace('—', '-')
            .replace('–', '-')
            .replace('−', '-')
            .replace('~', '-')
            .replace(',', '.')
            .replace(';', '.')
            .replace(':', '.')
            .replace(Regex("\\s*\\.\\s*"), ".")
            .trim()

        val normalized = normalizeOcrDigitsInNumbers(preNormalized)
            .replace(Regex("\\s*-\\s*"), "-")

        val match = Regex("(\\d{1,2})\\.(\\d{2})-(\\d{1,2})\\.(\\d{2})")
            .find(normalized)
            ?: Regex("\\b(\\d{1,2})\\s+(\\d{2})-(\\d{1,2})\\s+(\\d{2})\\b").find(normalized)
            ?: Regex("\\b(\\d{3,4})-(\\d{3,4})\\b").find(normalized)?.let { compact ->
                val left = compact.groupValues[1]
                val right = compact.groupValues[2]
                val splitLeft = if (left.length == 3) left.substring(0, 1) to left.substring(1) else left.substring(0, 2) to left.substring(2)
                val splitRight = if (right.length == 3) right.substring(0, 1) to right.substring(1) else right.substring(0, 2) to right.substring(2)
                return validateAndBuildTimeRange(
                    splitLeft.first.toIntOrNull(),
                    splitLeft.second.toIntOrNull(),
                    splitRight.first.toIntOrNull(),
                    splitRight.second.toIntOrNull()
                )
            }
            ?: return null

        val sh = match.groupValues[1].toIntOrNull()
        val sm = match.groupValues[2].toIntOrNull()
        val eh = match.groupValues[3].toIntOrNull()
        val em = match.groupValues[4].toIntOrNull()

        return validateAndBuildTimeRange(sh, sm, eh, em)
    }

    private fun validateAndBuildTimeRange(sh: Int?, sm: Int?, eh: Int?, em: Int?): TimeRange? {
        if (sh == null || sm == null || eh == null || em == null) return null
        if (sh !in 6..22 || eh !in 6..23 || sm !in 0..59 || em !in 0..59) return null
        val start = runCatching { LocalTime.of(sh, sm) }.getOrNull() ?: return null
        val end = runCatching { LocalTime.of(eh, em) }.getOrNull() ?: return null
        if (!end.isAfter(start)) return null
        return TimeRange(start = start, end = end)
    }

    /**
     * Repairs common OCR digit lookalikes (e.g. "13.OO", "O8:OO", "I7.3O") iteratively
     * in numeric contexts while leaving pure Cyrillic/Latin words untouched.
     */
    fun normalizeOcrDigitsInNumbers(input: String): String {
        if (input.isEmpty()) return input
        val chars = input.toCharArray()
        val separators = ".:-"

        fun mapOcrDigit(ch: Char): Char? = when (ch) {
            'О', 'O', 'о', 'o' -> '0'
            'I', 'l', '|' -> '1'
            'З', 'з' -> '3'
            'Б', 'б' -> '6'
            'S', 's' -> '5'
            else -> null
        }

        fun hasRealLetterNeighbor(idx: Int): Boolean {
            val leftReal = idx > 0 && chars[idx - 1].isLetter() && mapOcrDigit(chars[idx - 1]) == null
            val rightReal = idx + 1 < chars.size && chars[idx + 1].isLetter() && mapOcrDigit(chars[idx + 1]) == null
            return leftReal || rightReal
        }

        fun isNumericNeighbor(idx: Int): Boolean {
            val leftIsDigit = idx > 0 && chars[idx - 1].isDigit()
            val rightIsDigit = idx + 1 < chars.size && chars[idx + 1].isDigit()
            val leftViaSep = idx > 1 && chars[idx - 1] in separators && chars[idx - 2].isDigit()
            val rightViaSep = idx + 2 < chars.size && chars[idx + 1] in separators && chars[idx + 2].isDigit()
            val leftViaSlash = idx > 1 && chars[idx - 1] == '/' && chars[idx - 2].isDigit()
            val rightViaSlash = idx + 2 < chars.size && chars[idx + 1] == '/' && chars[idx + 2].isDigit()
            return leftIsDigit || rightIsDigit || leftViaSep || rightViaSep || leftViaSlash || rightViaSlash
        }

        repeat(6) {
            var changed = false
            for (i in chars.indices) {
                val mapped = mapOcrDigit(chars[i]) ?: continue
                if (!hasRealLetterNeighbor(i) && isNumericNeighbor(i)) {
                    chars[i] = mapped
                    changed = true
                }
            }
            if (!changed) return String(chars)
        }
        return String(chars)
    }
}
