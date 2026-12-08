package com.para.schedule.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubjectCleanerTest {

    @Test
    fun `treats service notes as non-subject cells`() {
        val c1 = SubjectCleaner.cleanCellText("с 09:30")
        assertNull(c1.subjectName)
        assertTrue(c1.isServiceNoteOnly)
        assertEquals("с 09:30", c1.extraInfo)

        val c2 = SubjectCleaner.cleanCellText("с 13:00")
        assertNull(c2.subjectName)
        assertTrue(c2.isServiceNoteOnly)

        val c3 = SubjectCleaner.cleanCellText("2 кабинет")
        assertNull(c3.subjectName)
        assertTrue(c3.isServiceNoteOnly)
        assertEquals("2 кабинет", c3.room)
    }

    @Test
    fun `preserves Cyrillic Latin and mixed subjects`() {
        assertEquals("Техн.Соб.Java", SubjectCleaner.cleanCellText("Техн.Соб.Java").subjectName)
        assertEquals("П/О", SubjectCleaner.cleanCellText("П/0").subjectName)
        assertEquals("ЗОЖ", SubjectCleaner.cleanCellText("3ОЖ").subjectName)
        assertEquals("Русс.литер.", SubjectCleaner.cleanCellText("Русс.литер.").subjectName)
        assertEquals("Курсы КГ", SubjectCleaner.cleanCellText("Курсы КГ").subjectName)
        assertFalse(SubjectCleaner.cleanCellText("Физика").isServiceNoteOnly)
    }

    @Test
    fun `handles empty cells cleanly`() {
        val empty = SubjectCleaner.cleanCellText("   \n  | ")
        assertNull(empty.subjectName)
        assertFalse(empty.isServiceNoteOnly)
    }

    @Test
    fun `expands abbreviations only when confirmed`() {
        val confirmed = mapOf("физ-ра" to "Физкультура")
        assertEquals("Физкультура", SubjectCleaner.applyConfirmedAbbreviation("Физ-ра", confirmed))
        assertEquals("П/О", SubjectCleaner.applyConfirmedAbbreviation("П/О", confirmed))
    }

    @Test
    fun `normalizes explicit slash variants of PO`() {
        val explicitVariants = listOf(
            "П/О",
            "п/о",
            "П/0",
            "П\\О",
            "П / О",
            "P/O",
            "P/0",
            "П/O",
            "P\\О",
            "П\\0",
            "П/О."
        )
        explicitVariants.forEach { raw ->
            assertEquals("Failed on '$raw'", "П/О", SubjectCleaner.cleanCellText(raw).subjectName)
        }
    }

    @Test
    fun `normalizes fused and space-separated PO using known dictionary and confidence`() {
        val dictionaryVariants = listOf(
            "ПО",
            "По",
            "по",
            "П О",
            "P O",
            "П.О",
            "PO",
            "Po",
            "П0",
            "P0"
        )
        dictionaryVariants.forEach { raw ->
            val cleaned = SubjectCleaner.cleanCellText(
                rawOcr = raw,
                knownAbbreviations = SubjectCleaner.DEFAULT_KNOWN_ABBREVIATIONS,
                ocrConfidence = 0.78f
            )
            assertEquals("Expected П/О for '$raw'", "П/О", cleaned.subjectName)
        }
    }

    @Test
    fun `gates fused PO normalization on dictionary presence and confidence`() {
        // Without "п/о" in dictionary, fused or separated variants are not altered
        assertEquals(
            "По",
            SubjectCleaner.cleanCellText(
                rawOcr = "По",
                knownAbbreviations = emptySet(),
                ocrConfidence = 0.70f
            ).subjectName
        )
        assertEquals(
            "ПО",
            SubjectCleaner.cleanCellText(
                rawOcr = "ПО",
                knownAbbreviations = setOf("физ-ра", "зож"),
                ocrConfidence = 0.70f
            ).subjectName
        )

        // Near-perfect confidence prevents altering standalone "По", while explicit slash always normalizes
        assertEquals(
            "По",
            SubjectCleaner.cleanCellText(
                rawOcr = "По",
                knownAbbreviations = SubjectCleaner.DEFAULT_KNOWN_ABBREVIATIONS,
                ocrConfidence = 0.99f
            ).subjectName
        )
        assertEquals(
            "П/О",
            SubjectCleaner.cleanCellText(
                rawOcr = "П/0",
                knownAbbreviations = emptySet(),
                ocrConfidence = 0.99f
            ).subjectName
        )
    }

    @Test
    fun `prevents false positives on full words and multi-word subjects`() {
        val protectedSubjects = listOf(
            "Понедельник",
            "Основы комп.",
            "Полный курс",
            "П/О по графику",
            "Опер.,баз.дан.",
            "Техн.Соб.Java",
            "Русс.литер.",
            "Физ-ра",
            "Курсы КГ",
            "ЗОЖ",
            "Физика",
            "Химия"
        )
        protectedSubjects.forEach { raw ->
            assertEquals(
                "Must preserve '$raw'",
                raw,
                SubjectCleaner.cleanCellText(raw, ocrConfidence = 0.75f).subjectName
            )
        }

        val withRoom = SubjectCleaner.cleanCellText("П/О (2 каб)")
        assertEquals("П/О", withRoom.subjectName)
        assertEquals("2 каб", withRoom.room)
        assertFalse(withRoom.isServiceNoteOnly)
    }

    @Test
    fun `repairs mixed Cyrillic-Latin OCR variants of known subjects`() {
        val variants = listOf(
            "Техн.Соб.Тауа" to 0.00f,
            "Техн.Соб.]ауа" to 0.13f,
            "Text.Co6 Java" to 0.68f,
            "Техн. Соб. Java" to 0.85f,
            "Техн.Соб.Jаvа" to 0.80f
        )
        variants.forEach { (raw, conf) ->
            assertEquals(
                "Failed mixed-script normalization on '$raw'",
                "Техн.Соб.Java",
                SubjectCleaner.cleanCellText(rawOcr = raw, ocrConfidence = conf).subjectName
            )
        }
    }

    @Test
    fun `restores dropped punctuation and spaces in known abbreviations`() {
        val variants = listOf(
            "Русслитер." to 0.87f,
            "Русс литер" to 0.86f,
            "Русс. литер." to 0.90f,
            "Русс.литер" to 0.85f,
            "Физ ра" to 0.82f,
            "Физ.ра" to 0.82f
        )
        assertEquals("Русс.литер.", SubjectCleaner.cleanCellText("Русслитер.", ocrConfidence = 0.87f).subjectName)
        assertEquals("Русс.литер.", SubjectCleaner.cleanCellText("Русс литер", ocrConfidence = 0.86f).subjectName)
        assertEquals("Русс.литер.", SubjectCleaner.cleanCellText("Русс. литер.", ocrConfidence = 0.90f).subjectName)
        assertEquals("Русс.литер.", SubjectCleaner.cleanCellText("Русс.литер", ocrConfidence = 0.85f).subjectName)
        assertEquals("Физ-ра", SubjectCleaner.cleanCellText("Физ ра", ocrConfidence = 0.82f).subjectName)
        assertEquals("Физ-ра", SubjectCleaner.cleanCellText("Физ.ра", ocrConfidence = 0.82f).subjectName)
        assertEquals(6, variants.size)
    }

    @Test
    fun `preserves unknown subjects and rejects global transliteration or distant dictionary snapping`() {
        val unknownSubjects = listOf(
            "Прогр.Python",
            "Техн.Соб.C++",
            "Техн.Соб.Ruby",
            "Базы данных SQL",
            "Курсы PHP",
            "Математика",
            "Квантовая механика",
            "История дизайна"
        )
        unknownSubjects.forEach { raw ->
            assertEquals(
                "Unknown subject '$raw' must not be overwritten",
                raw,
                SubjectCleaner.cleanCellText(rawOcr = raw, ocrConfidence = 0.65f).subjectName
            )
        }

        // Without dictionary entry, OCR variants stay untouched (no hardcoded magic)
        assertEquals(
            "Техн.Соб.Тауа",
            SubjectCleaner.cleanCellText(
                rawOcr = "Техн.Соб.Тауа",
                knownAbbreviations = emptySet(),
                ocrConfidence = 0.10f
            ).subjectName
        )
        assertEquals(
            "Русслитер.",
            SubjectCleaner.cleanCellText(
                rawOcr = "Русслитер.",
                knownAbbreviations = emptySet(),
                ocrConfidence = 0.87f
            ).subjectName
        )
    }
}
