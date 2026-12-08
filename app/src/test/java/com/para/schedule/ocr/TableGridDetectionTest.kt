package com.para.schedule.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

class TableGridDetectionTest {

    private data class GrayImage(
        val width: Int,
        val height: Int,
        val luma: IntArray
    )

    private fun loadSampleImage(): GrayImage {
        val rawStream = javaClass.classLoader?.getResourceAsStream("sample_schedule.pgm.gz")
            ?: File("src/test/resources/sample_schedule.pgm.gz").takeIf { it.exists() }?.inputStream()
        assertNotNull("sample_schedule.pgm.gz test resource must exist", rawStream)

        return GZIPInputStream(BufferedInputStream(rawStream!!)).use { input ->
            val magic = readNextToken(input)
            assertEquals("P5", magic)
            val width = readNextToken(input).toInt()
            val height = readNextToken(input).toInt()
            val maxVal = readNextToken(input).toInt()
            assertTrue("Expected 8-bit PGM", maxVal in 1..255)

            val expectedSize = width * height
            val bytes = ByteArray(expectedSize)
            var offset = 0
            while (offset < expectedSize) {
                val read = input.read(bytes, offset, expectedSize - offset)
                if (read <= 0) break
                offset += read
            }
            assertEquals("Truncated PGM image data", expectedSize, offset)

            val luma = IntArray(expectedSize) { idx -> bytes[idx].toInt() and 0xFF }
            GrayImage(width = width, height = height, luma = luma)
        }
    }

    private fun readNextToken(input: InputStream): String {
        val sb = StringBuilder()
        var ch = input.read()
        while (ch != -1) {
            if (ch == '#'.code) {
                // Skip PGM comment line
                while (ch != -1 && ch != '\n'.code) {
                    ch = input.read()
                }
            } else if (ch <= ' '.code) {
                if (sb.isNotEmpty()) break
            } else {
                sb.append(ch.toChar())
            }
            ch = input.read()
        }
        return sb.toString()
    }

    private fun scaleBilinear(src: GrayImage, newW: Int, newH: Int): GrayImage {
        val out = IntArray(newW * newH)
        val xRatio = (src.width - 1).toDouble() / (newW - 1).coerceAtLeast(1)
        val yRatio = (src.height - 1).toDouble() / (newH - 1).coerceAtLeast(1)

        for (y in 0 until newH) {
            val sy = y * yRatio
            val y0 = floor(sy).toInt().coerceIn(0, src.height - 1)
            val y1 = (y0 + 1).coerceAtMost(src.height - 1)
            val wy = sy - y0
            val row0 = y0 * src.width
            val row1 = y1 * src.width
            val outRow = y * newW

            for (x in 0 until newW) {
                val sx = x * xRatio
                val x0 = floor(sx).toInt().coerceIn(0, src.width - 1)
                val x1 = (x0 + 1).coerceAtMost(src.width - 1)
                val wx = sx - x0

                val p00 = src.luma[row0 + x0]
                val p10 = src.luma[row0 + x1]
                val p01 = src.luma[row1 + x0]
                val p11 = src.luma[row1 + x1]

                val top = p00 + (p10 - p00) * wx
                val bot = p01 + (p11 - p01) * wx
                out[outRow + x] = (top + (bot - top) * wy).roundToInt().coerceIn(0, 255)
            }
        }
        return GrayImage(width = newW, height = newH, luma = out)
    }

    private fun rotateBilinear(src: GrayImage, angleDeg: Double): GrayImage {
        val out = IntArray(src.width * src.height) { 255 }
        val rad = Math.toRadians(angleDeg)
        val cosA = cos(rad)
        val sinA = sin(rad)
        val cx = src.width / 2.0
        val cy = src.height / 2.0

        for (y in 0 until src.height) {
            val dy = y - cy
            val outRow = y * src.width
            for (x in 0 until src.width) {
                val dx = x - cx
                val sx = dx * cosA + dy * sinA + cx
                val sy = -dx * sinA + dy * cosA + cy

                if (sx >= 0.0 && sx < src.width - 1 && sy >= 0.0 && sy < src.height - 1) {
                    val x0 = floor(sx).toInt()
                    val y0 = floor(sy).toInt()
                    val wx = sx - x0
                    val wy = sy - y0

                    val row0 = y0 * src.width
                    val row1 = (y0 + 1) * src.width
                    val p00 = src.luma[row0 + x0]
                    val p10 = src.luma[row0 + x0 + 1]
                    val p01 = src.luma[row1 + x0]
                    val p11 = src.luma[row1 + x0 + 1]

                    val top = p00 + (p10 - p00) * wx
                    val bot = p01 + (p11 - p01) * wx
                    out[outRow + x] = (top + (bot - top) * wy).roundToInt().coerceIn(0, 255)
                }
            }
        }
        return GrayImage(width = src.width, height = src.height, luma = out)
    }

    @Test
    fun `detects exact 12 group columns and 6 day blocks on sample schedule`() {
        val img = loadSampleImage()
        val grid = GridGeometryDetector.detectTableGrid(img.width, img.height, img.luma)
        assertNotNull("Table grid must be detected", grid)
        grid!!

        assertTrue("Date column should be detected", grid.hasDateColumn)
        assertEquals(12, grid.groupColumns.size)
        assertEquals(6, grid.dayBlocks.size)

        // Expected rows per day on week 13: Mon-Fri 7 slots, Sat 6 slots
        assertEquals(listOf(7, 7, 7, 7, 7, 6), grid.dayBlocks.map { it.rowTops.size })

        // Column index 4 is ВР-1-26; verify exact populated slot indices per day match all 22 lessons!
        val binary = GridGeometryDetector.computeAdaptiveBinary(img.width, img.height, img.luma)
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
        val scaledW = (orig.width * 0.75).roundToInt()
        val scaledH = (orig.height * 0.75).roundToInt()
        val scaled = scaleBilinear(orig, scaledW, scaledH)

        // Compress contrast by 35%
        val luma = scaled.luma.copyOf()
        for (i in luma.indices) {
            luma[i] = (128 + (luma[i] - 128) * 0.65).roundToInt().coerceIn(0, 255)
        }

        val grid = GridGeometryDetector.detectTableGrid(scaledW, scaledH, luma)
        assertNotNull("Grid must remain detectable on 75% resolution + reduced contrast", grid)
        assertEquals(12, grid!!.groupColumns.size)
        assertEquals(6, grid.dayBlocks.size)
    }

    @Test
    fun `estimates skew and detects grid after deskewing tilted image`() {
        val orig = loadSampleImage()
        // Tilt image by +2.0 degrees
        val tilted = rotateBilinear(orig, 2.0)
        val estimatedCorrection = GridGeometryDetector.estimateSkewAngle(tilted.width, tilted.height, tilted.luma)
        assertTrue(
            "Expected skew correction around -2.0 deg, got $estimatedCorrection",
            estimatedCorrection in -2.5f..-1.5f
        )

        // Apply clockwise correction returned by estimateSkewAngle
        val deskewed = rotateBilinear(tilted, estimatedCorrection.toDouble())
        val grid = GridGeometryDetector.detectTableGrid(deskewed.width, deskewed.height, deskewed.luma)
        assertNotNull("Grid must be detected after deskewing", grid)
        assertEquals(12, grid!!.groupColumns.size)
        assertEquals(6, grid.dayBlocks.size)
    }
}
