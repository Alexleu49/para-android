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

                if (sx >= 0.0 && sx <= src.width - 1.0 && sy >= 0.0 && sy <= src.height - 1.0) {
                    val x0 = floor(sx).toInt().coerceIn(0, src.width - 2)
                    val y0 = floor(sy).toInt().coerceIn(0, src.height - 2)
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

    private fun describeGrid(width: Int, height: Int, grid: GridGeometryDetector.TableGrid): String {
        val daySummary = grid.dayBlocks.mapIndexed { idx, d ->
            "D${idx + 1}[${d.topY}..${d.bottomY}, rows=${d.rowTops.size}]"
        }.joinToString(", ")
        return "img=${width}x${height}, bounds=[${grid.tableLeft},${grid.tableTop}..${grid.tableRight},${grid.tableBottom}], " +
            "hdr=[${grid.headerTopY}..${grid.headerBottomY}], hasDate=${grid.hasDateColumn}, " +
            "dateCol=${grid.dateColLeft}..${grid.dateColRight}, timeCol=${grid.timeColLeft}..${grid.timeColRight}, " +
            "groups=${grid.groupColumns.size} (${grid.groupColumns}), " +
            "days=${grid.dayBlocks.size} ($daySummary), vLines=${grid.allVerticalLines}"
    }

    private fun extractPopulatedVr126Slots(
        img: GrayImage,
        grid: GridGeometryDetector.TableGrid
    ): List<List<Int>> {
        val binary = GridGeometryDetector.computeAdaptiveBinary(img.width, img.height, img.luma)
        val vrCol = grid.groupColumns[4]
        return grid.dayBlocks.map { day ->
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
    }

    private val expectedVr126SlotsByDay = listOf(
        listOf(0, 1, 2, 3), // Mon, 7 Dec: 4 lessons (П/О x3, Курсы КГ)
        listOf(0, 1, 2, 3), // Tue, 8 Dec: 4 lessons (ЗОЖ, Физ-ра x2, Физика)
        listOf(0, 1, 2, 3), // Wed, 9 Dec: 4 lessons (Химия, Техн.Соб.Java x2, Курсы КГ)
        listOf(0, 1, 2),    // Thu, 10 Dec: 3 lessons (Физика, Русс.литер. x2)
        listOf(0, 1, 2, 3), // Fri, 11 Dec: 4 lessons (Техн.Соб.Java x2, Физика x2)
        listOf(0, 1, 2)     // Sat, 12 Dec: 3 lessons (П/О x3)
    )

    @Test
    fun `detects exact 12 group columns and 6 day blocks on sample schedule`() {
        val img = loadSampleImage()
        val grid = GridGeometryDetector.detectTableGrid(img.width, img.height, img.luma)
        assertNotNull("Table grid must be detected on ${img.width}x${img.height} sample", grid)
        grid!!
        val diag = describeGrid(img.width, img.height, grid)

        assertTrue("Date column should be detected: $diag", grid.hasDateColumn)
        assertEquals("Expected 12 group columns: $diag", 12, grid.groupColumns.size)
        assertEquals("Expected 6 day blocks: $diag", 6, grid.dayBlocks.size)
        assertEquals("Expected rows [7,7,7,7,7,6] per day: $diag", listOf(7, 7, 7, 7, 7, 6), grid.dayBlocks.map { it.rowTops.size })

        val populatedSlotsByDay = extractPopulatedVr126Slots(img, grid)
        assertEquals("Slot distribution mismatch for ВР-1-26 ($diag)", expectedVr126SlotsByDay, populatedSlotsByDay)
        assertEquals("Total populated lesson slots mismatch ($diag)", 22, populatedSlotsByDay.sumOf { it.size })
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
        val lowContrastImg = GrayImage(scaledW, scaledH, luma)

        val grid = GridGeometryDetector.detectTableGrid(scaledW, scaledH, luma)
        assertNotNull("Grid must remain detectable on 75% resolution (${scaledW}x${scaledH}) + reduced contrast", grid)
        grid!!
        val diag = describeGrid(scaledW, scaledH, grid)

        assertTrue("Date column should be detected under reduced resolution/contrast: $diag", grid.hasDateColumn)
        assertEquals("Expected 12 group columns under 75% resolution + 65% contrast: $diag", 12, grid.groupColumns.size)
        assertEquals("Expected 6 day blocks under 75% resolution + 65% contrast: $diag", 6, grid.dayBlocks.size)
        assertEquals("Expected rows [7,7,7,7,7,6] under reduced resolution/contrast: $diag", listOf(7, 7, 7, 7, 7, 6), grid.dayBlocks.map { it.rowTops.size })

        val populated = extractPopulatedVr126Slots(lowContrastImg, grid)
        assertEquals("Expected exact 22 lesson slots for ВР-1-26 on scaled low-contrast image: $diag", expectedVr126SlotsByDay, populated)
    }

    @Test
    fun `estimates skew and detects grid after deskewing tilted image`() {
        val orig = loadSampleImage()

        for (tiltDeg in listOf(2.0, -2.0)) {
            val tilted = rotateBilinear(orig, tiltDeg)
            val estimatedCorrection = GridGeometryDetector.estimateSkewAngle(tilted.width, tilted.height, tilted.luma)
            val expectedCorrection = -tiltDeg.toFloat()
            assertTrue(
                "For tilt=$tiltDeg deg expected correction near $expectedCorrection deg, got $estimatedCorrection deg",
                estimatedCorrection in (expectedCorrection - 0.5f)..(expectedCorrection + 0.5f)
            )

            val deskewed = rotateBilinear(tilted, estimatedCorrection.toDouble())
            val grid = GridGeometryDetector.detectTableGrid(deskewed.width, deskewed.height, deskewed.luma)
            assertNotNull("Grid must be detected after deskewing tilt=$tiltDeg with correction=$estimatedCorrection", grid)
            grid!!
            val diag = describeGrid(deskewed.width, deskewed.height, grid)

            assertTrue("Date column should be detected after deskewing tilt=$tiltDeg: $diag", grid.hasDateColumn)
            assertEquals("Expected 12 group columns after deskewing tilt=$tiltDeg: $diag", 12, grid.groupColumns.size)
            assertEquals("Expected 6 day blocks after deskewing tilt=$tiltDeg: $diag", 6, grid.dayBlocks.size)

            val populated = extractPopulatedVr126Slots(deskewed, grid)
            assertEquals("Expected exact 22 lessons after deskewing tilt=$tiltDeg: $diag", expectedVr126SlotsByDay, populated)
        }
    }

    @Test
    fun `detects table without date column and recognizes merged vertical cell`() {
        val w = 720
        val h = 420
        val luma = IntArray(w * h) { 255 }

        fun drawH(y: Int, x1: Int, x2: Int) {
            for (yy in y..(y + 1).coerceAtMost(h - 1)) {
                for (x in x1..x2) luma[yy * w + x] = 15
            }
        }

        fun drawV(x: Int, y1: Int, y2: Int) {
            for (xx in x..(x + 1).coerceAtMost(w - 1)) {
                for (y in y1..y2) luma[y * w + xx] = 15
            }
        }

        // Columns: [Время: 40..130], [Г1: 130..310], [Г2: 310..490], [Г3: 490..680] (no date column)
        val vLines = listOf(40, 130, 310, 490, 680)
        // Rows: header + 6 lesson rows
        val hLines = listOf(40, 80, 130, 180, 230, 280, 330, 380)

        for (x in vLines) drawV(x, hLines.first(), hLines.last())
        for ((idx, y) in hLines.withIndex()) {
            if (idx == 3) {
                // Simulate a vertically merged cell in column Г2 (310..490) across rows 1..2 (skip border at y=180)
                drawH(y, 40, 310)
                drawH(y, 490, 680)
            } else {
                drawH(y, 40, 680)
            }
        }

        val grid = GridGeometryDetector.detectTableGrid(w, h, luma)
        assertNotNull("Synthetic table without date column must be detected", grid)
        grid!!
        val diag = describeGrid(w, h, grid)

        assertTrue("Table without date column should report hasDateColumn=false: $diag", !grid.hasDateColumn)
        assertEquals("Expected 3 group columns: $diag", 3, grid.groupColumns.size)
        assertEquals("Expected 1 block when no date column splits days: $diag", 1, grid.dayBlocks.size)
        assertEquals("Expected 6 body rows: $diag", 6, grid.dayBlocks.first().rowTops.size)

        val binary = GridGeometryDetector.computeAdaptiveBinary(w, h, luma)
        val g2Col = grid.groupColumns[1]
        assertTrue(
            "Merged boundary in Г2 at y=180 should be detected as absent",
            GridGeometryDetector.isBorderAbsentBetweenRows(binary, w, h, 180, g2Col.first, g2Col.second)
        )
    }
}
