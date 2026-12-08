package com.para.schedule.domain.logic

/**
 * Normalizes and matches student group codes (e.g. "ВР-1-26", "СИТ-К-26", "ГД-2-26")
 * resiliently against typical OCR errors while strictly preventing false positives
 * between similar groups (e.g. ВР-1-26 vs ВР-2-26 vs ВР-1-25).
 */
object GroupNormalizer {

    private val latinToCyrillic = mapOf(
        'A' to 'А', 'a' to 'А',
        'B' to 'В', 'b' to 'В',
        'E' to 'Е', 'e' to 'Е',
        'K' to 'К', 'k' to 'К',
        'M' to 'М', 'm' to 'М',
        'H' to 'Н', 'h' to 'Н',
        'O' to 'О', 'o' to 'О',
        'P' to 'Р', 'p' to 'Р',
        'C' to 'С', 'c' to 'С',
        'T' to 'Т', 't' to 'Т',
        'X' to 'Х', 'x' to 'Х',
        'Y' to 'У', 'y' to 'У'
    )

    private val dashRegex = Regex("[\\u2010\\u2011\\u2012\\u2013\\u2014\\u2015\\u2212_]+")
    private val whitespaceRegex = Regex("\\s+")

    data class GroupMatchResult(
        val matchedColumnIndex: Int,
        val normalizedHeader: String,
        val score: Float,
        val isConfident: Boolean
    )

    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        val unifiedDashes = raw.trim()
            .replace(dashRegex, "-")
            .replace("—", "-")
            .replace("–", "-")
            .replace("−", "-")

        // Remove spaces around hyphens and collapse spaces inside
        val compact = unifiedDashes
            .replace(Regex("\\s*-\\s*"), "-")
            .replace(whitespaceRegex, "-")
            .uppercase()

        val sb = StringBuilder(compact.length)
        for (ch in compact) {
            sb.append(latinToCyrillic[ch] ?: ch)
        }

        // Clean stray punctuation at edges (dots, commas, pipes from table borders)
        val cleaned = sb.toString()
            .replace(Regex("[^А-ЯЁA-Z0-9-]"), "")
            .trim('-')

        // Split by '-' and fix digit/letter OCR confusions contextually per segment:
        // First segment is always letters (e.g., ВР, П, СА, ГД, СИТ), except if OCR read 0->О
        // Last segment (and middle numeric subgroup segment) are digits (e.g., 1, 2, 25, 26)
        val parts = cleaned.split('-').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""

        val normalizedParts = parts.mapIndexed { index, part ->
            when {
                index == 0 -> fixAlphaSegment(part)
                index == parts.lastIndex -> fixNumericSegment(part)
                part.any { it.isDigit() } -> fixNumericSegment(part)
                else -> fixAlphaSegment(part) // e.g., "К" in "СИТ-К-26"
            }
        }
        return normalizedParts.joinToString("-")
    }

    private fun fixAlphaSegment(segment: String): String {
        val sb = StringBuilder(segment.length)
        for (ch in segment) {
            sb.append(
                when (ch) {
                    '0' -> 'О'
                    '3' -> 'З'
                    '6' -> 'Б'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    private fun fixNumericSegment(segment: String): String {
        val sb = StringBuilder(segment.length)
        for (ch in segment) {
            sb.append(
                when (ch) {
                    'О', 'O', 'о', 'o' -> '0'
                    'З', 'з' -> '3'
                    'Б', 'б' -> '6'
                    'I', 'l', '|' -> '1'
                    'S', 's' -> '5'
                    'B' -> '8'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    /**
     * Scores candidate OCR header against target group.
     * Strict rule: all numeric segments (subgroup & year) MUST match identically;
     * otherwise score is capped well below confidence threshold so ВР-2-26 or ВР-1-25
     * are never falsely accepted as ВР-1-26.
     */
    fun matchScore(rawCandidate: String, targetGroup: String): Float {
        val cand = normalize(rawCandidate)
        val target = normalize(targetGroup)
        if (cand.isEmpty() || target.isEmpty()) return 0f
        if (cand == target) return 1.0f

        val candParts = cand.split('-')
        val targetParts = target.split('-')

        // Numeric segments must match strictly!
        val candNums = candParts.filter { it.all { c -> c.isDigit() } }
        val targetNums = targetParts.filter { it.all { c -> c.isDigit() } }
        if (candNums != targetNums) {
            // Different subgroup or year (e.g. ВР-2-26 vs ВР-1-26, or ВР-1-25 vs ВР-1-26)
            return 0.15f
        }

        // Segment count must match (prevents П-26 matching ГД-1-26 etc.)
        if (candParts.size != targetParts.size) {
            return 0.25f
        }

        // Compare alpha prefixes with Levenshtein
        val candPrefix = candParts.filter { !it.all { c -> c.isDigit() } }.joinToString("-")
        val targetPrefix = targetParts.filter { !it.all { c -> c.isDigit() } }.joinToString("-")
        if (candPrefix == targetPrefix) return 0.98f

        val dist = levenshtein(candPrefix, targetPrefix)
        val maxLen = maxOf(candPrefix.length, targetPrefix.length).coerceAtLeast(1)
        val sim = 1f - dist.toFloat() / maxLen
        // Allow minor 1-char OCR glitch in >=2-char prefix only if high similarity
        return if (dist <= 1 && maxLen >= 2) (0.75f + sim * 0.2f).coerceAtMost(0.92f) else sim * 0.5f
    }

    fun findBestMatch(headers: List<String>, targetGroup: String): GroupMatchResult? {
        if (headers.isEmpty()) return null
        val scored = headers.mapIndexed { idx, raw ->
            val norm = normalize(raw)
            val score = matchScore(raw, targetGroup)
            GroupMatchResult(
                matchedColumnIndex = idx,
                normalizedHeader = norm,
                score = score,
                isConfident = score >= 0.85f
            )
        }.sortedByDescending { it.score }

        val best = scored.firstOrNull() ?: return null
        val second = scored.getOrNull(1)
        // Ensure clear margin if not exact
        val clearMargin = best.score >= 0.98f || (best.score >= 0.85f && (second == null || best.score - second.score >= 0.15f))
        return best.copy(isConfident = best.isConfident && clearMargin)
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[a.length][b.length]
    }
}
