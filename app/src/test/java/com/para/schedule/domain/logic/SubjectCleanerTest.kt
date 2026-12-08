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
}
