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
     * local mean thresholding, resilient to uneven lighting and low contrast.
     */
    fun computeAdaptiveBinary(
        width: Int,
        height: Int,
        luma: IntArray,
        windowRadius: Int = max(8, min(width, height) / 48),
        darkDelta: Int = 22
    ): BooleanArray {
        val binary = BooleanArray(width * height)
        // Compute global Otsu-like threshold as baseline for crisp scans
        var sumGlobal = 0L
        for (v in luma) sumGlobal += v
        val meanGlobal = (sumGlobal / luma.size.coerceAtLeast(1)).toInt()
        val globalCutoff = min(195, max(95, (meanGlobal * 0.72f).roundToInt()))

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
                binary[rowOff + x] = px < (localMean - darkDelta) || px < min(globalCutoff, 145)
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

        // 1. Find candidate horizontal lines via dark pixel ratio + continuous run check
        val hRows = mutableListOf<Pair<Int, Float>>()
        for (y in 0 until height) {
            val rowOff = y * width
            var darkCount = 0
            for (x in 0 until width) {
                if (binary[rowOff + x]) darkCount++
            }
            val ratio = darkCount.toFloat() / width.toFloat()
            if (ratio >= 0.45f) {
                hRows.add(y to ratio)
            }
        }

        val hClusters = clusterIndices(hRows, maxGap = max(2, height / 350))
        if (hClusters.size < 4) return null

        val tableTop = hClusters.first().center
        val tableBottom = hClusters.last().center
        val tableHeight = tableBottom - tableTop
        if (tableHeight < height * 0.25f) return null

        // 2. Find candidate vertical lines inside [tableTop..tableBottom]
        val vCols = mutableListOf<Pair<Int, Float>>()
        for (x in 0 until width) {
            var darkCount = 0
            for (y in tableTop..tableBottom) {
                if (binary[y * width + x]) darkCount++
            }
            val ratio = darkCount.toFloat() / tableHeight.toFloat()
            if (ratio >= 0.50f) {
                vCols.add(x to ratio)
            }
        }

        var vClusters = clusterIndices(vCols, maxGap = max(2, width / 400)).toMutableList()
        if (vClusters.size < 3) return null

        // Ensure left and right outer edges exist (sometimes outer border at x=0 is 1px or cropped)
        val firstV = vClusters.first().center
        if (firstV > max(8, width / 120)) {
            // Check if horizontal lines start near x=0 (meaning left border at x=0 is slightly thin/cropped)
            val leftEdgeSpan = countLeftSpanStart(binary, width, hClusters.map { it.center })
            if (leftEdgeSpan < firstV - max(6, width / 120)) {
                vClusters.add(0, LineCluster(leftEdgeSpan, leftEdgeSpan, leftEdgeSpan, 0.8f))
            }
        }

        val tableLeft = vClusters.first().center
        val tableRight = vClusters.last().center
        val minColWidth = max(12, width / 80)

        // Merge overly close vertical clusters (e.g. double-line borders)
        val mergedV = mutableListOf<Int>()
        for (cluster in vClusters) {
            if (mergedV.isEmpty() || cluster.center - mergedV.last() >= minColWidth) {
                mergedV.add(cluster.center)
            } else {
                // Keep average
                mergedV[mergedV.lastIndex] = (mergedV.last() + cluster.center) / 2
            }
        }
        if (mergedV.size < 3) return null

        // 3. Merge close horizontal clusters into row boundaries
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

        // Header row is the first horizontal band inside the table
        val headerTopY = mergedH[0].center
        val headerBottomY = mergedH[1].center

        // 4. Identify whether column 0 is a narrow vertical date column
        // Clue A: column 0 is notably narrower than column 1 ("Время") or regular group columns
        // Clue B: inner horizontal lines do NOT cross column 0, whereas day dividers DO cross column 0!
        val col0Width = mergedV[1] - mergedV[0]
        val col1Width = mergedV[2] - mergedV[1]
        val hasDateColumn = col0Width < col1Width * 0.65f ||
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

        // 5. Group horizontal rows into day blocks!
        // For every horizontal boundary hLines[i] (i >= 2), check if the line spans across the date column [dateColLeft..dateColRight]
        val bodyLines = mergedH.drop(1).map { it.center } // starts at headerBottomY
        val dayDividerIndices = mutableListOf<Int>()
        dayDividerIndices.add(0) // headerBottomY always starts day 1

        if (hasDateColumn) {
            val spanThreshold = 0.45f
            for (i in 1 until bodyLines.lastIndex) {
                val y = bodyLines[i]
                val crossesDateCol = lineDarkRatioInBand(
                    binary = binary,
                    width = width,
                    height = height,
                    yCenter = y,
                    xStart = dateColLeft + 2,
                    xEnd = dateColRight - 2
                ) >= spanThreshold
                if (crossesDateCol) {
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
     * Iterates all rows of a downsampled grid to avoid row-striding aliasing at 0 degrees.
     */
    fun estimateSkewAngle(width: Int, height: Int, luma: IntArray): Float {
        if (width < 64 || height < 64 || luma.size != width * height) return 0f
        val step = max(1, min(width, height) / 480)
        val sw = (width / step).coerceAtLeast(32)
        val sh = (height / step).coerceAtLeast(32)
        val dark = BooleanArray(sw * sh)
        for (sy in 0 until sh) {
            val srcRow = (sy * step) * width
            val dstRow = sy * sw
            for (sx in 0 until sw) {
                dark[dstRow + sx] = luma[srcRow + sx * step] < 150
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
            val r = lineDarkRatioInBand(binary, width, height, y, colLeft + 2, colRight - 2)
            if (r >= 0.45f) crossedCount++ else uncrossedCount++
        }
        return crossedCount >= 2 && uncrossedCount >= 4
    }

    private fun countLeftSpanStart(binary: BooleanArray, width: Int, hLines: List<Int>): Int {
        var minStart = width
        for (y in hLines.take(5)) {
            var x = 0
            while (x < width / 4 && !binary[y * width + x]) x++
            minStart = min(minStart, x)
        }
        return minStart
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
