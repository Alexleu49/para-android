package com.para.schedule.domain.logic

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Cleans recognized cell text, preserves valid Cyrillic/Latin/mixed subject names,
 * filters out administrative/service notes (e.g., "с 09:30", "с 13:00", "2 кабинет"),
 * repairs unambiguous OCR artifacts & dropped punctuation via contextual dictionary matching,
 * and applies abbreviation expansion ONLY when confirmed by the user.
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

    val DEFAULT_KNOWN_ABBREVIATIONS: Set<String> = setOf(
        "П/О",
        "Физ-ра",
        "ЗОЖ",
        "Русс.литер.",
        "Русс.язык",
        "Кырг.язык",
        "Кырг.литерат.",
        "Англ.язык",
        "Техн.Соб.Java",
        "Курсы КГ",
        "Техн.граф.диз",
        "Опер.,баз.дан.",
        "Адм.лок.сетей",
        "Библ.яз.програм",
        "Рекл.и диз.",
        "Сан./гигиена",
        "Основы комп.",
        "Осн.право",
        "Курсы ОПСиВ",
        "Курсы МРПК",
        "Проф.англ."
    )

    private val CANONICAL_DISPLAY_BY_KEY: Map<String, String> =
        DEFAULT_KNOWN_ABBREVIATIONS.associateBy { normalizeKey(it) }

    private val poExplicitSlashRegex = Regex("^[ПпPp]\\s*[/\\\\]\\s*[ОоOo0]\\.?$")
    private val poSeparatedRegex = Regex("^[ПпPp](?:\\s+|\\.)[ОоOo0]\\.?$")
    private val poFusedRegex = Regex("^[ПпPp][ОоOo0]$")

    fun cleanCellText(
        rawOcr: String,
        knownAbbreviations: Set<String> = DEFAULT_KNOWN_ABBREVIATIONS,
        ocrConfidence: Float = 0.85f
    ): CleanedCell {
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

        subject = normalizeCommonOcrSubjectArtifacts(
            text = subject,
            knownAbbreviations = knownAbbreviations,
            ocrConfidence = ocrConfidence
        )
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
     * Fixes unambiguous slash/dot/Cyrillic-Latin OCR mixups and missing separator punctuation
     * in subject cell tokens using known abbreviation context and OCR confidence without
     * altering unrelated or unknown words.
     */
    fun normalizeCommonOcrSubjectArtifacts(
        text: String,
        knownAbbreviations: Set<String> = DEFAULT_KNOWN_ABBREVIATIONS,
        ocrConfidence: Float = 0.85f
    ): String {
        var result = text
            .replace(" ,", ",")
            .replace(" .", ".")
            .replace(Regex("\\s+/\\s+"), "/")
            .trim()

        // Explicit slash/backslash variants for "П/О" (always unambiguous when entire cell matches)
        if (poExplicitSlashRegex.matches(result)) {
            return "П/О"
        }

        val knownNormalized = knownAbbreviations.map { normalizeKey(it) }.toSet()
        val hasPoInDictionary = "п/о" in knownNormalized

        // Dropped-slash variants ("П О", "П.О", "ПО", "По", "по", mixed Latin/Cyrillic)
        // Applied ONLY to standalone subject cell text when "п/о" is in knownAbbreviations.
        if (hasPoInDictionary) {
            if (poSeparatedRegex.matches(result)) {
                return "П/О"
            }
            if (poFusedRegex.matches(result) && ocrConfidence < 0.98f) {
                return "П/О"
            }
        }

        // "3ОЖ" / "30Ж" -> "ЗОЖ"
        if (Regex("^[Зз3][ОоO0][Жж]$").matches(result)) {
            return "ЗОЖ"
        }

        // Exact normalized match -> return canonical display form
        val resultKey = normalizeKey(result)
        if (resultKey in knownNormalized) {
            val matchedRaw = knownAbbreviations.firstOrNull { normalizeKey(it) == resultKey } ?: result
            return resolveCanonicalDisplay(matchedRaw, result)
        }

        // Contextual matching against known abbreviations (missing dots/spaces + visual homoglyphs)
        val contextualMatch = matchKnownSubjectContextually(
            raw = result,
            knownAbbreviations = knownAbbreviations,
            ocrConfidence = ocrConfidence
        )
        if (contextualMatch != null) {
            return contextualMatch
        }

        return result
    }

    private fun matchKnownSubjectContextually(
        raw: String,
        knownAbbreviations: Set<String>,
        ocrConfidence: Float
    ): String? {
        if (knownAbbreviations.isEmpty()) return null
        val rawCompact = stripSeparators(raw)
        if (rawCompact.length < 4) return null
        val rawSkel = visualSkeleton(rawCompact)

        data class CandidateMatch(val display: String, val dist: Int)

        val candidates = mutableListOf<CandidateMatch>()
        for (entry in knownAbbreviations) {
            val display = resolveCanonicalDisplay(entry, entry)
            val entryCompact = stripSeparators(display)
            if (entryCompact.length < 4) continue
            val entrySkel = visualSkeleton(entryCompact)

            val lenDiff = abs(rawSkel.length - entrySkel.length)
            if (lenDiff > 1) continue

            val dist = levenshtein(rawSkel, entrySkel)
            val maxLen = max(rawSkel.length, entrySkel.length)

            val allowed = when {
                // Exact letter-skeleton match (only spaces, dots, hyphens, or visual homoglyphs differ)
                dist == 0 -> true
                // Single-char visual mismatch on longer multi-part names (e.g. "Text.Co6 Java")
                dist == 1 -> entrySkel.length >= 7 && ocrConfidence < 0.95f
                // Two-char confusable mismatch only on long multi-part names with strong evidence
                dist == 2 -> entrySkel.length >= 10 &&
                    ocrConfidence < 0.92f &&
                    dist.toFloat() / maxLen.toFloat() <= 0.20f
                else -> false
            }

            if (allowed) {
                candidates.add(CandidateMatch(display, dist))
            }
        }

        if (candidates.isEmpty()) return null
        candidates.sortBy { it.dist }
        val best = candidates.first()
        // Reject ambiguous matches if a second distinct candidate is almost equally close
        if (candidates.size > 1 && candidates[1].dist <= best.dist + 1) {
            return null
        }
        return best.display
    }

    private fun resolveCanonicalDisplay(entry: String, fallback: String): String {
        val trimmed = entry.trim()
        val key = normalizeKey(trimmed)
        if (trimmed.any { it.isUpperCase() }) return trimmed
        return CANONICAL_DISPLAY_BY_KEY[key] ?: fallback
    }

    private fun stripSeparators(text: String): String =
        text.lowercase().filter { !it.isWhitespace() && it != '.' && it != '-' && it != '/' && it != ',' }

    /**
     * Maps cross-script visually confusable characters (e.g. Cyrillic 'а','с','о','р','х','т','н','у','к','м','е','б','з'
     * vs Latin/digit lookalikes) to a neutral skeleton ONLY for bounded similarity comparison,
     * never for blindly rewriting output text.
     */
    private fun visualSkeleton(compactLower: String): String {
        val sb = StringBuilder(compactLower.length)
        for (ch in compactLower) {
            val mapped = when (ch) {
                'а', 'a' -> 'a'
                'б', '6' -> '6'
                'е', 'ё', 'e' -> 'e'
                'з', '3' -> '3'
                'к', 'k' -> 'k'
                'м', 'm' -> 'm'
                'н', 'h' -> 'h'
                'о', 'o', '0' -> 'o'
                'р', 'p' -> 'p'
                'с', 'c' -> 'c'
                'т', 't' -> 't'
                'у', 'y' -> 'y'
                'х', 'x' -> 'x'
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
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
