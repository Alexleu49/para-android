package com.para.schedule.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin table structure detector operating on grayscale luminance arrays.
 * Completely independent of Android framework classes and fixed pixel coordinates,
 * enabling deterministic JVM testing on varied resolutions, scales, and contrast levels.
 */
object GridGeometryDetector {

    data class LineCluster(
        val start: Int,
        val end: Int,
        val center: Int,
        val coverage: Float
    )

    data class DayBlockGeometry(
        val topY: Int,
        val bottomY: Int,
        val rowTops: List<Int>,
        val rowBottoms: List<Int>
    )

    data class TableGrid(
        val tableLeft: Int,
        val tableTop: Int,
        val tableRight: Int,
        val tableBottom: Int,
        val titleBottomY: Int,
        val headerTopY: Int,
        val headerBottomY: Int,
        val hasDateColumn: Boolean,
        val dateColLeft: Int,
        val dateColRight: Int,
        val timeColLeft: Int,
        val timeColRight: Int,
        val groupColumns: List<Pair<Int, Int>>,
        val dayBlocks: List<DayBlockGeometry>,
        val allVerticalLines: List<Int>,
        val allHorizontalLines: List<Int>
    )

    /**
     * Computes adaptive binary mask (true = dark ink/grid pixel) using integral image
     * local mean thresholding plus contrast-scaled percentile bounds, resilient to
     * uneven lighting, reduced contrast, and JPEG edge shading.
     */
    fun computeAdaptiveBinary(
        width: Int,
        height: Int,
        luma: IntArray,
        windowRadius: Int = max(8, min(width, height) / 48),
        darkDelta: Int? = null
    ): BooleanArray {
        val binary = BooleanArray(width * height)
        if (luma.isEmpty()) return binary

        val hist = IntArray(256)
        for (v in luma) {
            hist[v.coerceIn(0, 255)]++
        }
        val pLow = percentileFromHist(hist, luma.size, 0.08f)
        val pHigh = percentileFromHist(hist, luma.size, 0.90f)
        val contrast = max(24, pHigh - pLow)

        val effectiveDelta = darkDelta ?: max(12, min(28, (contrast * 0.16f).roundToInt()))
        val paperCeiling = min(200, max(115, pHigh - max(24, (contrast * 0.18f).roundToInt())))
        val globalCutoff = min(180, max(80, (pLow + contrast * 0.36f).roundToInt()))

        // Build integral image (width+1) x (height+1)
        val iw = width + 1
        val integral = LongArray(iw * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0L
            val yOff = y * width
            val iRow = (y + 1) * iw
            val iPrev = y * iw
            for (x in 0 until width) {
                rowSum += luma[yOff + x]
                integral[iRow + x + 1] = integral[iPrev + x + 1] + rowSum
            }
        }

        for (y in 0 until height) {
            val y1 = max(0, y - windowRadius)
            val y2 = min(height - 1, y + windowRadius)
            val rowOff = y * width
            for (x in 0 until width) {
                val x1 = max(0, x - windowRadius)
                val x2 = min(width - 1, x + windowRadius)
                val count = (x2 - x1 + 1) * (y2 - y1 + 1)
                val sum = integral[(y2 + 1) * iw + (x2 + 1)] -
                    integral[y1 * iw + (x2 + 1)] -
                    integral[(y2 + 1) * iw + x1] +
                    integral[y1 * iw + x1]
                val localMean = (sum / count).toInt()
                val px = luma[rowOff + x]
                binary[rowOff + x] = (px < paperCeiling && px < (localMean - effectiveDelta)) || px < globalCutoff
            }
        }
        return binary
    }

    fun detectTableGrid(
        width: Int,
        height: Int,
        luma: IntArray
    ): TableGrid? {
        if (width < 120 || height < 120 || luma.size != width * height) return null
        val binary = computeAdaptiveBinary(width, height, luma)

        // 1. Find candidate horizontal lines requiring both coverage AND continuous horizontal runs
        val minHRun = max(10, width / 50)
        val hRows = mutableListOf<Pair<Int, Float>>()
        for (y in 0 until height) {
            val rowOff = y * width
            var darkCount = 0
            var run = 0
            var longRunSum = 0
            for (x in 0 until width) {
                if (binary[rowOff + x]) {
                    darkCount++
                    run++
                } else {
                    if (run >= minHRun) longRunSum += run
                    run = 0
                }
            }
            if (run >= minHRun) longRunSum += run

            val ratio = darkCount.toFloat() / width.toFloat()
            val longRatio = longRunSum.toFloat() / width.toFloat()
            if (ratio >= 0.42f && longRatio >= 0.32f) {
                hRows.add(y to ratio)
            }
        }

        val hClusters = clusterIndices(hRows, maxGap = max(2, height / 350))
        if (hClusters.size < 4) return null

        // Merge close horizontal clusters into clean row boundaries
        val minRowHeight = max(8, height / 110)
        val mergedH = mutableListOf<LineCluster>()
        for (cluster in hClusters) {
            if (mergedH.isEmpty() || cluster.center - mergedH.last().center >= minRowHeight) {
                mergedH.add(cluster)
            } else {
                val prev = mergedH.last()
                mergedH[mergedH.lastIndex] = LineCluster(
                    start = prev.start,
                    end = cluster.end,
                    center = (prev.center + cluster.center) / 2,
                    coverage = max(prev.coverage, cluster.coverage)
                )
            }
        }
        if (mergedH.size < 4) return null

        // 2. Scan core interior vertically using run-continuity filter (rejects stacked time digits)
        val coreTop = if (mergedH.size >= 5) mergedH[1].center else mergedH.first().center
        val coreBottom = if (mergedH.size >= 5) mergedH[mergedH.lastIndex - 1].center else mergedH.last().center
        val coreHeight = (coreBottom - coreTop).coerceAtLeast(1)
        if (coreHeight < height * 0.20f) return null

        val prelimV = findVerticalClusters(
            binary = binary,
            width = width,
            yTop = coreTop,
            yBottom = coreBottom,
            minRatio = 0.42f,
            minLongRatio = 0.30f
        )
        if (prelimV.size < 3) return null

        // Strip any spurious outer edge lines (e.g. y=0 JPEG border above title) lacking vertical columns
        while (mergedH.size >= 5 && !bandHasVerticalColumns(binary, width, mergedH[0].center, mergedH[1].center, prelimV)) {
            mergedH.removeAt(0)
        }
        while (mergedH.size >= 5 && !bandHasVerticalColumns(binary, width, mergedH[mergedH.lastIndex - 1].center, mergedH.last().center, prelimV)) {
            mergedH.removeAt(mergedH.lastIndex)
        }
        if (mergedH.size < 4) return null

        val tableTop = mergedH.first().center
        val tableBottom = mergedH.last().center
        val tableHeight = tableBottom - tableTop
        if (tableHeight < height * 0.25f) return null

        // Re-detect vertical clusters over final [tableTop..tableBottom]
        val vClusters = findVerticalClusters(
            binary = binary,
            width = width,
            yTop = tableTop,
            yBottom = tableBottom,
            minRatio = 0.42f,
            minLongRatio = 0.30f
        ).toMutableList()
        if (vClusters.size < 3) return null

        // Restore outer left or outer right borders if 1px edge was clipped at image margin
        val firstV = vClusters.first().center
        if (firstV > max(6, width / 140)) {
            val leftEdgeSpan = findOuterLeftSpan(binary, width, height, mergedH, firstV)
            if (leftEdgeSpan != null && leftEdgeSpan < firstV - max(5, width / 160)) {
                vClusters.add(0, LineCluster(leftEdgeSpan, leftEdgeSpan, leftEdgeSpan, 0.8f))
            }
        }

        val lastV = vClusters.last().center
        if (lastV < width - 1 - max(6, width / 140)) {
            val rightEdgeSpan = findOuterRightSpan(binary, width, height, mergedH, lastV)
            if (rightEdgeSpan != null && rightEdgeSpan > lastV + max(5, width / 160)) {
                vClusters.add(LineCluster(rightEdgeSpan, rightEdgeSpan, rightEdgeSpan, 0.8f))
            }
        }

        val tableLeft = vClusters.first().center
        val tableRight = vClusters.last().center
        val minColWidth = max(6, width / 95)

        // Merge overly close vertical clusters (e.g. double-line borders)
        val mergedV = mutableListOf<Int>()
        for (cluster in vClusters) {
            if (mergedV.isEmpty() || cluster.center - mergedV.last() >= minColWidth) {
                mergedV.add(cluster.center)
            } else {
                mergedV[mergedV.lastIndex] = (mergedV.last() + cluster.center) / 2
            }
        }
        if (mergedV.size < 3) return null

        // Header row is the first horizontal band inside the table
        val headerTopY = mergedH[0].center
        val headerBottomY = mergedH[1].center

        // 4. Identify whether column 0 is a vertical date column
        val col0Width = mergedV[1] - mergedV[0]
        val col1Width = mergedV[2] - mergedV[1]
        val hasDateColumn = col0Width < col1Width * 0.45f ||
            hasUnbrokenVerticalDayCells(binary, width, mergedV[0], mergedV[1], mergedH)

        val dateColLeft: Int
        val dateColRight: Int
        val timeColLeft: Int
        val timeColRight: Int
        val groupStartIdx: Int

        if (hasDateColumn && mergedV.size >= 4) {
            dateColLeft = mergedV[0]
            dateColRight = mergedV[1]
            timeColLeft = mergedV[1]
            timeColRight = mergedV[2]
            groupStartIdx = 2
        } else {
            dateColLeft = mergedV[0]
            dateColRight = mergedV[0]
            timeColLeft = mergedV[0]
            timeColRight = mergedV[1]
            groupStartIdx = 1
        }

        val groupColumns = mutableListOf<Pair<Int, Int>>()
        for (i in groupStartIdx until mergedV.lastIndex) {
            groupColumns.add(mergedV[i] to mergedV[i + 1])
        }
        if (groupColumns.isEmpty()) return null

        // 5. Group horizontal rows into day blocks using continuous divider lines across date column
        val bodyLines = mergedH.drop(1).map { it.center } // starts at headerBottomY
        val dayDividerIndices = mutableListOf<Int>()
        dayDividerIndices.add(0) // headerBottomY always starts day 1

        if (hasDateColumn) {
            for (i in 1 until bodyLines.lastIndex) {
                val y = bodyLines[i]
                if (isDateColDivider(binary, width, height, y, dateColLeft, dateColRight)) {
                    dayDividerIndices.add(i)
                }
            }
        }
        dayDividerIndices.add(bodyLines.lastIndex)

        val dayBlocks = mutableListOf<DayBlockGeometry>()
        for (d in 0 until dayDividerIndices.lastIndex) {
            val startIdx = dayDividerIndices[d]
            val endIdx = dayDividerIndices[d + 1]
            if (endIdx <= startIdx) continue
            val rowTops = mutableListOf<Int>()
            val rowBottoms = mutableListOf<Int>()
            for (r in startIdx until endIdx) {
                rowTops.add(bodyLines[r])
                rowBottoms.add(bodyLines[r + 1])
            }
            dayBlocks.add(
                DayBlockGeometry(
                    topY = bodyLines[startIdx],
                    bottomY = bodyLines[endIdx],
                    rowTops = rowTops,
                    rowBottoms = rowBottoms
                )
            )
        }

        return TableGrid(
            tableLeft = tableLeft,
            tableTop = tableTop,
            tableRight = tableRight,
            tableBottom = tableBottom,
            titleBottomY = headerTopY,
            headerTopY = headerTopY,
            headerBottomY = headerBottomY,
            hasDateColumn = hasDateColumn,
            dateColLeft = dateColLeft,
            dateColRight = dateColRight,
            timeColLeft = timeColLeft,
            timeColRight = timeColRight,
            groupColumns = groupColumns,
            dayBlocks = dayBlocks,
            allVerticalLines = mergedV,
            allHorizontalLines = mergedH.map { it.center }
        )
    }

    /**
     * Estimates the clockwise rotation angle (in degrees, range [-4.5, +4.5]) needed to deskew
     * a slightly tilted table image so horizontal grid lines become level.
     * Uses histogram-adaptive thresholding and iterates all downsampled rows without aliasing.
     */
    fun estimateSkewAngle(width: Int, height: Int, luma: IntArray): Float {
        if (width < 64 || height < 64 || luma.size != width * height) return 0f

        val hist = IntArray(256)
        for (v in luma) hist[v.coerceIn(0, 255)]++
        val pLow = percentileFromHist(hist, luma.size, 0.08f)
        val pHigh = percentileFromHist(hist, luma.size, 0.90f)
        val contrast = max(24, pHigh - pLow)
        val cutoff = min(185, max(85, (pLow + contrast * 0.46f).roundToInt()))

        val step = max(1, min(width, height) / 480)
        val sw = (width / step).coerceAtLeast(32)
        val sh = (height / step).coerceAtLeast(32)
        val dark = BooleanArray(sw * sh)
        for (sy in 0 until sh) {
            val srcRow = (sy * step) * width
            val dstRow = sy * sw
            for (sx in 0 until sw) {
                dark[dstRow + sx] = luma[srcRow + sx * step] < cutoff
            }
        }

        val cx = sw / 2f
        val cy = sh / 2f
        var bestAngle = 0f
        var bestScore = -1.0

        var angle = -4.5f
        while (angle <= 4.5f) {
            val rad = Math.toRadians(angle.toDouble())
            val sinA = kotlin.math.sin(rad).toFloat()
            val cosA = kotlin.math.cos(rad).toFloat()
            val proj = IntArray(sh)

            for (y in 0 until sh) {
                val dy = y - cy
                val rowOff = y * sw
                for (x in 0 until sw) {
                    if (dark[rowOff + x]) {
                        val ny = ((x - cx) * sinA + dy * cosA + cy).roundToInt()
                        if (ny in 0 until sh) proj[ny]++
                    }
                }
            }
            var variance = 0.0
            for (v in proj) variance += v.toDouble() * v.toDouble()
            if (variance > bestScore) {
                bestScore = variance
                bestAngle = angle
            }
            angle += 0.25f
        }
        return bestAngle
    }

    /**
     * Checks if there is NO horizontal line separating rowBottomY between colLeft and colRight,
     * indicating a vertically merged cell.
     */
    fun isBorderAbsentBetweenRows(
        binary: BooleanArray,
        width: Int,
        height: Int,
        yBoundary: Int,
        colLeft: Int,
        colRight: Int
    ): Boolean {
        val ratio = lineDarkRatioInBand(
            binary = binary,
            width = width,
            height = height,
            yCenter = yBoundary,
            xStart = colLeft + 4,
            xEnd = colRight - 4
        )
        return ratio < 0.35f
    }

    /**
     * Measures dark ink ratio inside the padded interior of a cell to detect empty cells reliably.
     */
    fun cellInkRatio(
        binary: BooleanArray,
        width: Int,
        height: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Float {
        val padX = max(3, (right - left) / 10)
        val padY = max(2, (bottom - top) / 6)
        val x1 = (left + padX).coerceIn(0, width - 1)
        val x2 = (right - padX).coerceIn(x1 + 1, width)
        val y1 = (top + padY).coerceIn(0, height - 1)
        val y2 = (bottom - padY).coerceIn(y1 + 1, height)

        var dark = 0
        var total = 0
        for (y in y1 until y2) {
            val rowOff = y * width
            for (x in x1 until x2) {
                if (binary[rowOff + x]) dark++
                total++
            }
        }
        return if (total == 0) 0f else dark.toFloat() / total.toFloat()
    }

    private fun findVerticalClusters(
        binary: BooleanArray,
        width: Int,
        yTop: Int,
        yBottom: Int,
        minRatio: Float,
        minLongRatio: Float
    ): List<LineCluster> {
        val spanHeight = (yBottom - yTop).coerceAtLeast(1)
        val minVRun = max(10, spanHeight / 55)
        val vCols = mutableListOf<Pair<Int, Float>>()
        for (x in 0 until width) {
            var darkCount = 0
            var run = 0
            var longRunSum = 0
            for (y in yTop..yBottom) {
                if (binary[y * width + x]) {
                    darkCount++
                    run++
                } else {
                    if (run >= minVRun) longRunSum += run
                    run = 0
                }
            }
            if (run >= minVRun) longRunSum += run
            val ratio = darkCount.toFloat() / spanHeight.toFloat()
            val longRatio = longRunSum.toFloat() / spanHeight.toFloat()
            if (ratio >= minRatio && longRatio >= minLongRatio) {
                vCols.add(x to ratio)
            }
        }
        return clusterIndices(vCols, maxGap = max(2, width / 400))
    }

    private fun bandHasVerticalColumns(
        binary: BooleanArray,
        width: Int,
        yTop: Int,
        yBottom: Int,
        vClusters: List<LineCluster>
    ): Boolean {
        val innerRows = yBottom - yTop - 1
        if (innerRows < 3) return false
        var hits = 0
        for (vc in vClusters) {
            val x = vc.center
            var darkRows = 0
            for (y in (yTop + 1) until yBottom) {
                val xMin = max(0, x - 1)
                val xMax = min(width - 1, x + 1)
                var anyDark = false
                for (xx in xMin..xMax) {
                    if (binary[y * width + xx]) {
                        anyDark = true
                        break
                    }
                }
                if (anyDark) darkRows++
            }
            if (darkRows >= innerRows * 0.65f) hits++
        }
        return hits >= max(2, vClusters.size / 3)
    }

    private fun findOuterLeftSpan(
        binary: BooleanArray,
        width: Int,
        height: Int,
        hClusters: List<LineCluster>,
        firstV: Int
    ): Int? {
        val minWidth = max(5, width / 160)
        val starts = mutableListOf<Int>()
        for (hc in hClusters) {
            val y = hc.center
            var x = 0
            while (x < firstV && !hasDarkInVerticalBand(binary, width, height, x, y)) {
                x++
            }
            if (x < firstV - minWidth) {
                starts.add(x)
            }
        }
        if (starts.size < 3) return null
        starts.sort()
        return starts[starts.size / 4]
    }

    private fun findOuterRightSpan(
        binary: BooleanArray,
        width: Int,
        height: Int,
        hClusters: List<LineCluster>,
        lastV: Int
    ): Int? {
        val minWidth = max(5, width / 160)
        val ends = mutableListOf<Int>()
        for (hc in hClusters) {
            val y = hc.center
            var x = width - 1
            while (x > lastV && !hasDarkInVerticalBand(binary, width, height, x, y)) {
                x--
            }
            if (x > lastV + minWidth) {
                ends.add(x)
            }
        }
        if (ends.size < 3) return null
        ends.sort()
        return ends[(ends.size * 3) / 4]
    }

    private fun hasDarkInVerticalBand(
        binary: BooleanArray,
        width: Int,
        height: Int,
        x: Int,
        yCenter: Int
    ): Boolean {
        val y1 = max(0, yCenter - 1)
        val y2 = min(height - 1, yCenter + 1)
        for (y in y1..y2) {
            if (binary[y * width + x]) return true
        }
        return false
    }

    private fun isDateColDivider(
        binary: BooleanArray,
        width: Int,
        height: Int,
        yCenter: Int,
        colLeft: Int,
        colRight: Int
    ): Boolean {
        val colWidth = (colRight - colLeft).coerceAtLeast(1)
        val pad = max(1, colWidth / 12)
        val xStart = (colLeft + pad).coerceIn(0, width - 1)
        val xEnd = (colRight - pad).coerceIn(xStart + 1, width)
        val span = (xEnd - xStart).coerceAtLeast(1)

        val y1 = (yCenter - 2).coerceIn(0, height - 1)
        val y2 = (yCenter + 2).coerceIn(0, height - 1)

        var bestOverallRatio = 0f
        var bestRightAnchoredRatio = 0f

        for (y in y1..y2) {
            val rowOff = y * width
            var dark = 0
            for (x in xStart until xEnd) {
                if (binary[rowOff + x]) dark++
            }
            val ratio = dark.toFloat() / span.toFloat()
            if (ratio > bestOverallRatio) bestOverallRatio = ratio

            // Walk left from the divider edge at xEnd-1 (tolerating 1px anti-alias gap)
            var x = xEnd - 1
            var gaps = 0
            while (x >= xStart) {
                if (binary[rowOff + x]) {
                    gaps = 0
                } else {
                    gaps++
                    if (gaps > 1) break
                }
                x--
            }
            val anchoredLen = (xEnd - 1) - x
            val anchoredRatio = anchoredLen.toFloat() / span.toFloat()
            if (anchoredRatio > bestRightAnchoredRatio) bestRightAnchoredRatio = anchoredRatio
        }
        return bestOverallRatio >= 0.45f && bestRightAnchoredRatio >= 0.55f
    }

    private fun lineDarkRatioInBand(
        binary: BooleanArray,
        width: Int,
        height: Int,
        yCenter: Int,
        xStart: Int,
        xEnd: Int
    ): Float {
        val x1 = xStart.coerceIn(0, width - 1)
        val x2 = xEnd.coerceIn(x1 + 1, width)
        val y1 = (yCenter - 2).coerceIn(0, height - 1)
        val y2 = (yCenter + 2).coerceIn(0, height - 1)
        var maxRatio = 0f
        for (y in y1..y2) {
            var dark = 0
            val rowOff = y * width
            for (x in x1 until x2) {
                if (binary[rowOff + x]) dark++
            }
            val r = dark.toFloat() / (x2 - x1).toFloat()
            if (r > maxRatio) maxRatio = r
        }
        return maxRatio
    }

    private fun hasUnbrokenVerticalDayCells(
        binary: BooleanArray,
        width: Int,
        colLeft: Int,
        colRight: Int,
        hLines: List<LineCluster>
    ): Boolean {
        if (hLines.size < 6) return false
        val height = binary.size / width.coerceAtLeast(1)
        var crossedCount = 0
        var uncrossedCount = 0
        for (i in 2 until hLines.lastIndex) {
            val y = hLines[i].center
            if (isDateColDivider(binary, width, height, y, colLeft, colRight)) {
                crossedCount++
            } else {
                uncrossedCount++
            }
        }
        return crossedCount >= 2 && uncrossedCount >= 4
    }

    private fun percentileFromHist(hist: IntArray, total: Int, p: Float): Int {
        val target = (total * p).roundToInt()
        var acc = 0
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 255
    }

    private fun clusterIndices(items: List<Pair<Int, Float>>, maxGap: Int): List<LineCluster> {
        if (items.isEmpty()) return emptyList()
        val result = mutableListOf<LineCluster>()
        var start = items[0].first
        var end = items[0].first
        var maxCov = items[0].second
        var weightedSum = items[0].first * items[0].second
        var weightSum = items[0].second

        for (i in 1 until items.size) {
            val (idx, cov) = items[i]
            if (idx - end <= maxGap) {
                end = idx
                if (cov > maxCov) maxCov = cov
                weightedSum += idx * cov
                weightSum += cov
            } else {
                result.add(
                    LineCluster(
                        start = start,
                        end = end,
                        center = (weightedSum / weightSum).roundToInt(),
                        coverage = maxCov
                    )
                )
                start = idx
                end = idx
                maxCov = cov
                weightedSum = idx * cov
                weightSum = cov
            }
        }
        result.add(
            LineCluster(
                start = start,
                end = end,
                center = (weightedSum / weightSum).roundToInt(),
                coverage = maxCov
            )
        )
        return result
    }
}
