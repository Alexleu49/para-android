package com.para.schedule.domain.logic

/**
 * Cleans recognized cell text, preserves valid Cyrillic/Latin/mixed subject names,
 * filters out administrative/service notes (e.g., "с 09:30", "с 13:00", "2 кабинет"),
 * and applies only user-confirmed abbreviation expansions.
 */
object SubjectCleaner {

    data class CleanedCell(
        val subjectName: String?,
        val room: String?,
        val extraInfo: String?,
        val isServiceNoteOnly: Boolean
    )

    private val startNoticeRegex = Regex(
        "^\\s*с\\s*\\d{1,2}\\s*[.:;]\\s*\\d{2}\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val cabinetOnlyRegex = Regex(
        "^\\s*(?:каб(?:инет)?\\.?\\s*№?\\s*\\d+[а-яa-z]?|\\d+[а-яa-z]?\\s*каб(?:инет)?\\.?)\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val inlineRoomRegex = Regex(
        "(?:\\(([^)]*каб[^)]*)\\)|(?:каб\\.?|ауд\\.?)\\s*№?\\s*([0-9]+[а-яa-z]?))",
        RegexOption.IGNORE_CASE
    )
    private val noiseEdgeRegex = Regex("^[|\\[\\]_~`\"']+|[|\\[\\]_~`\"']+$")

    fun cleanCellText(rawOcr: String): CleanedCell {
        val collapsed = rawOcr
            .replace('\n', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .replace(noiseEdgeRegex, "")
            .trim()

        if (collapsed.isBlank()) {
            return CleanedCell(
                subjectName = null,
                room = null,
                extraInfo = null,
                isServiceNoteOnly = false
            )
        }

        // Ignore single-character table line artifacts
        if (collapsed.length == 1 && !collapsed[0].isLetter()) {
            return CleanedCell(null, null, null, isServiceNoteOnly = false)
        }

        // Service notes like "с 09:30", "с 13:00"
        if (startNoticeRegex.matches(collapsed)) {
            return CleanedCell(
                subjectName = null,
                room = null,
                extraInfo = collapsed,
                isServiceNoteOnly = true
            )
        }

        // Pure room notes like "2 кабинет", "6 кабинет", "13 кабинет"
        if (cabinetOnlyRegex.matches(collapsed)) {
            return CleanedCell(
                subjectName = null,
                room = collapsed,
                extraInfo = null,
                isServiceNoteOnly = true
            )
        }

        // Extract inline room note if present alongside subject name
        var extractedRoom: String? = null
        var subject = collapsed
        val roomMatch = inlineRoomRegex.find(collapsed)
        if (roomMatch != null) {
            extractedRoom = (roomMatch.groupValues[1].ifBlank { roomMatch.groupValues[2] }).trim()
            subject = collapsed.removeRange(roomMatch.range).replace(Regex("\\s+"), " ").trim()
        }

        subject = normalizeCommonOcrSubjectArtifacts(subject)
        if (subject.isBlank()) {
            return CleanedCell(null, extractedRoom, null, isServiceNoteOnly = extractedRoom != null)
        }

        return CleanedCell(
            subjectName = subject,
            room = extractedRoom,
            extraInfo = null,
            isServiceNoteOnly = false
        )
    }

    /**
     * Fixes unambiguous slash/dot/Cyrillic-Latin OCR mixups in subject tokens without
     * altering real mixed names like "Техн.Соб.Java".
     */
    fun normalizeCommonOcrSubjectArtifacts(text: String): String {
        var result = text
            .replace(" ,", ",")
            .replace(" .", ".")
            .replace(Regex("\\s+/\\s+"), "/")
            .trim()

        // Common OCR glitches for "П/О" (e.g. "П/0", "П/О.", "1/0" when slash present)
        if (Regex("^[ПпPp]\\s*[/\\\\]\\s*[ОоO0]\\.?$").matches(result)) {
            result = "П/О"
        }
        // "3ОЖ" / "30Ж" -> "ЗОЖ"
        if (Regex("^[Зз3][ОоO0][Жж]$").matches(result)) {
            result = "ЗОЖ"
        }
        return result
    }

    /**
     * Applies abbreviation expansion ONLY when confirmed by the user.
     */
    fun applyConfirmedAbbreviation(
        originalSubject: String,
        confirmedAbbreviations: Map<String, String>
    ): String {
        val key = originalSubject.trim().lowercase()
        return confirmedAbbreviations[key]?.takeIf { it.isNotBlank() } ?: originalSubject
    }

    fun normalizeKey(subject: String): String =
        subject.trim().lowercase().replace(Regex("\\s+"), " ")
}
