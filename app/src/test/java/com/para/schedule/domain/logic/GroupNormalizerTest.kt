package com.para.schedule.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupNormalizerTest {

    @Test
    fun `normalizes Cyrillic and Latin lookalikes and dashes`() {
        assertEquals("ВР-1-26", GroupNormalizer.normalize("BP-1-26"))
        assertEquals("ВР-1-26", GroupNormalizer.normalize("ВР—1–26"))
        assertEquals("ВР-1-26", GroupNormalizer.normalize("  bp 1 26 "))
        assertEquals("СИТ-К-26", GroupNormalizer.normalize("CИT-K-26"))
        assertEquals("ГД-2-26", GroupNormalizer.normalize("ГД - 2 - 26"))
        assertEquals("П-26", GroupNormalizer.normalize("П-2б"))
    }

    @Test
    fun `never confuses ВР-1-26 with ВР-2-26 or ВР-1-25`() {
        val headers = listOf(
            "П-26", "СА-26", "ГД-1-26", "ГД-2-26",
            "ВР-1-26", "ВР-2-26", "СИТ-К-26",
            "П-25", "СА-25", "ГД-25", "ВР-1-25", "ВР-2-25"
        )
        val match = GroupNormalizer.findBestMatch(headers, "ВР-1-26")
        assertNotNull(match)
        assertEquals(4, match!!.matchedColumnIndex)
        assertTrue(match.isConfident)

        assertTrue(GroupNormalizer.matchScore("ВР-2-26", "ВР-1-26") < 0.3f)
        assertTrue(GroupNormalizer.matchScore("ВР-1-25", "ВР-1-26") < 0.3f)
    }

    @Test
    fun `rejects similar wrong group when target group is missing`() {
        val headersWithoutTarget = listOf("П-26", "СА-26", "ВР-2-26", "ВР-1-25")
        val match = GroupNormalizer.findBestMatch(headersWithoutTarget, "ВР-1-26")
        assertNotNull(match)
        assertFalse(match!!.isConfident)
    }
}
