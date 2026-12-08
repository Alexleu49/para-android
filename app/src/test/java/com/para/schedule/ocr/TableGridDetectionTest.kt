package com.para.schedule.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.geom.AffineTransform
import java.awt.image.AffineTransformOp
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class TableGridDetectionTest {

    private fun loadSampleImage(): BufferedImage {
        val stream = javaClass.classLoader?.getResourceAsStream("sample_schedule.jpeg")
            ?: File("src/test/resources/sample_schedule.jpeg").takeIf { it.exists() }?.inputStream()
        assertNotNull("sample_schedule.jpeg test resource must exist", stream)
        return ImageIO.read(stream!!)
    }

    private fun toLuma(img: BufferedImage): IntArray {
        val w = img.width
        val h = img.height
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val rgb = img.getRGB(x, y)
                val r = (rgb ushr 16) and 0xFF
                val g = (rgb ushr 8) and 0xFF
                val b = rgb and 0xFF
                out[y * w + x] = (r * 77 + g * 150 + b * 29) ushr 8
            }
        }
        return out
    }

    @Test
    fun `detects exact 12 group columns and 6 day blocks on sample schedule`() {
        val img = loadSampleImage()
        val luma = toLuma(img)
        val grid = GridGeometryDetector.detectTableGrid(img.width, img.height, luma)
        assertNotNull("Table grid must be detected", grid)
        grid!!

        assertTrue("Date column should be detected", grid.hasDateColumn)
        assertEquals(12, grid.groupColumns.size)
        assertEquals(6, grid.dayBlocks.size)

        // Expected rows per day on week 13: Mon-Fri 7 slots, Sat 6 slots
        assertEquals(listOf(7, 7, 7, 7, 7, 6), grid.dayBlocks.map { it.rowTops.size })

        // Column index 4 is ВР-1-26; verify exact populated slot indices per day match all 22 lessons!
        val binary = GridGeometryDetector.computeAdaptiveBinary(img.width, img.height, luma)
        val vrCol = grid.groupColumns[4]
        val populatedSlotsByDay = grid.dayBlocks.map { day ->
            day.rowTops.indices.filter { r ->
                val ink = GridGeometryDetector.cellInkRatio(
                    binary = binary,
                    width = img.width,
                    height = img.height,
                    left = vrCol.first,
                    top = day.rowTops[r],
                    right = vrCol.second,
                    bottom = day.rowBottoms[r]
                )
                ink >= 0.015f
            }
        }
        val expectedSlotsByDay = listOf(
            listOf(0, 1, 2, 3), // Mon, 7 Dec: 4 lessons (П/О x3, Курсы КГ)
            listOf(0, 1, 2, 3), // Tue, 8 Dec: 4 lessons (ЗОЖ, Физ-ра x2, Физика)
            listOf(0, 1, 2, 3), // Wed, 9 Dec: 4 lessons (Химия, Техн.Соб.Java x2, Курсы КГ)
            listOf(0, 1, 2),    // Thu, 10 Dec: 3 lessons (Физика, Русс.литер. x2)
            listOf(0, 1, 2, 3), // Fri, 11 Dec: 4 lessons (Техн.Соб.Java x2, Физика x2)
            listOf(0, 1, 2)     // Sat, 12 Dec: 3 lessons (П/О x3)
        )
        assertEquals(expectedSlotsByDay, populatedSlotsByDay)
        assertEquals(22, populatedSlotsByDay.sumOf { it.size })
    }

    @Test
    fun `detects table structure under reduced resolution and reduced contrast`() {
        val orig = loadSampleImage()
        val scaledW = (orig.width * 0.75).toInt()
        val scaledH = (orig.height * 0.75).toInt()
        val scaled = BufferedImage(scaledW, scaledH, BufferedImage.TYPE_INT_RGB)
        val g = scaled.createGraphics()
        g.drawImage(orig, 0, 0, scaledW, scaledH, null)
        g.dispose()

        // Compress contrast by 35%
        val luma = toLuma(scaled)
        for (i in luma.indices) {
            luma[i] = (128 + (luma[i] - 128) * 0.65).toInt().coerceIn(0, 255)
        }

        val grid = GridGeometryDetector.detectTableGrid(scaledW, scaledH, luma)
        assertNotNull("Grid must remain detectable on 75% resolution + reduced contrast", grid)
        assertEquals(12, grid!!.groupColumns.size)
        assertEquals(6, grid.dayBlocks.size)
    }

    @Test
    fun `detects grid after deskew rotation tolerance`() {
        val orig = loadSampleImage()
        // Slight 0.6 deg tilt
        val tx = AffineTransform.getRotateInstance(Math.toRadians(0.6), orig.width / 2.0, orig.height / 2.0)
        val op = AffineTransformOp(tx, AffineTransformOp.TYPE_BILINEAR)
        val tilted = op.filter(orig, null)
        val luma = toLuma(tilted)
        val grid = GridGeometryDetector.detectTableGrid(tilted.width, tilted.height, luma)
        assertNotNull(grid)
        assertTrue(grid!!.groupColumns.size >= 10)
    }
}
