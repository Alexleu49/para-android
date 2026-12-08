package com.para.schedule.ocr

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.googlecode.tesseract.android.TessBaseAPI
import com.para.schedule.domain.logic.DateTimeParser
import com.para.schedule.domain.logic.GroupNormalizer
import com.para.schedule.domain.logic.SubjectCleaner
import com.para.schedule.domain.logic.TimeRange
import com.para.schedule.domain.model.DetectedGroupColumn
import com.para.schedule.domain.model.DraftLesson
import com.para.schedule.domain.model.NormalizedRect
import com.para.schedule.domain.model.OcrErrorType
import com.para.schedule.domain.model.OcrOutcome
import com.para.schedule.domain.model.OcrProgress
import com.para.schedule.domain.model.OcrStage
import com.para.schedule.domain.model.ParsedScheduleDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Full on-device schedule recognition pipeline using Tesseract5 LSTM (rus + eng + optional kir)
 * and adaptive table geometry detection.
 */
class ScheduleOcrPipeline(
    private val context: Context,
    private val tessDataManager: TessDataManager
) {

    data class ManualOverrideParams(
        val cropRect: NormalizedRect? = null,
        val forcedColumnIndex: Int? = null,
        val existingLocalPath: String? = null
    )

    suspend fun processImage(
        imageUri: Uri?,
        targetGroup: String,
        override: ManualOverrideParams = ManualOverrideParams(),
        onProgress: (OcrProgress) -> Unit
    ): OcrOutcome = withContext(Dispatchers.Default) {
        var tess: TessBaseAPI? = null
        var engTess: TessBaseAPI? = null
        var prepared: PreparedImages? = null

        try {
            onProgress(OcrProgress(OcrStage.PREPARING_IMAGE, 0.05f, "Загрузка и выравнивание фото"))
            coroutineContext.ensureActive()

            val freeBytes = context.filesDir.usableSpace
            if (freeBytes < 25L * 1024L * 1024L) {
                return@withContext OcrOutcome.Failure(
                    type = OcrErrorType.INSUFFICIENT_STORAGE,
                    message = "Недостаточно свободного места во внутренней памяти устройства.",
                    suggestedAction = "Освободите хотя бы 25 МБ памяти и повторите импорт."
                )
            }

            val localPath = override.existingLocalPath
                ?: imageUri?.let { ImagePreprocessor.copyUriToInternalStorage(context, it) }
                ?: return@withContext OcrOutcome.Failure(
                    type = OcrErrorType.UNEXPECTED,
                    message = "Не выбрано изображение расписания.",
                    suggestedAction = "Выберите фото расписания из галереи."
                )

            val dataPath = tessDataManager.ensureTessDataReady().absolutePath
            prepared = ImagePreprocessor.prepareForAnalysis(localPath, override.cropRect)

            if (prepared.width < 320 || prepared.height < 240) {
                return@withContext OcrOutcome.Failure(
                    type = OcrErrorType.LOW_QUALITY_IMAGE,
                    message = "Изображение имеет слишком низкое разрешение (${prepared.width}×${prepared.height}).",
                    suggestedAction = "Загрузите более чёткую фотографию или оригинал изображения.",
                    localSourceImagePath = localPath
                )
            }

            coroutineContext.ensureActive()
            onProgress(OcrProgress(OcrStage.DETECTING_TABLE, 0.22f, "Анализ линий и ячеек таблицы"))

            val grid = GridGeometryDetector.detectTableGrid(
                width = prepared.width,
                height = prepared.height,
                luma = prepared.luma
            ) ?: return@withContext OcrOutcome.Failure(
                type = OcrErrorType.TABLE_NOT_FOUND,
                message = "Не удалось автоматически обнаружить сетку таблицы расписания.",
                suggestedAction = "Обрежьте изображение ближе к границам таблицы и повторите попытку.",
                localSourceImagePath = localPath
            )

            coroutineContext.ensureActive()
            onProgress(OcrProgress(OcrStage.DETECTING_GROUP, 0.35f, "Поиск заголовков и столбца $targetGroup"))

            val langs = if (tessDataManager.hasKyrgyzModel()) "rus+eng+kir" else "rus+eng"
            tess = TessBaseAPI().apply {
                val ok = init(dataPath, langs)
                if (!ok) {
                    throw IllegalStateException("Не удалось инициализировать локальный OCR-движок Tesseract.")
                }
                setVariable("preserve_interword_spaces", "1")
            }

            fun getEngTess(): TessBaseAPI {
                engTess?.let { return it }
                return TessBaseAPI().apply {
                    val ok = init(dataPath, "eng")
                    if (!ok) {
                        throw IllegalStateException("Не удалось инициализировать eng OCR-движок Tesseract.")
                    }
                    setVariable("preserve_interword_spaces", "1")
                }.also { engTess = it }
            }

            // 1. Read title band above table
            val titleBottom = grid.titleBottomY.coerceAtLeast(8)
            val titleRaw = if (titleBottom >= 14) {
                recognizeRegion(
                    tess = tess,
                    bitmap = prepared.colorBitmap,
                    left = grid.tableLeft,
                    top = 0,
                    right = grid.tableRight,
                    bottom = titleBottom,
                    pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK,
                    targetHeight = 110
                ).first
            } else {
                ""
            }
            val headerMeta = DateTimeParser.parseHeaderMetadata(titleRaw)

            // 2. Read group header row columns
            val detectedColumns = grid.groupColumns.mapIndexed { idx, (colL, colR) ->
                coroutineContext.ensureActive()
                val (rawHdr, _) = recognizeRegion(
                    tess = tess,
                    bitmap = prepared.colorBitmap,
                    left = colL,
                    top = grid.headerTopY,
                    right = colR,
                    bottom = grid.headerBottomY,
                    pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
                    targetHeight = 96
                )
                val norm = GroupNormalizer.normalize(rawHdr)
                val score = GroupNormalizer.matchScore(rawHdr, targetGroup)
                DetectedGroupColumn(
                    columnIndex = idx,
                    rawHeaderText = rawHdr.trim(),
                    normalizedName = norm.ifBlank { "Столбец ${idx + 1}" },
                    matchScore = score,
                    leftPx = colL,
                    rightPx = colR,
                    topPx = grid.headerTopY,
                    bottomPx = grid.headerBottomY
                )
            }

            val selectedColIndex = if (override.forcedColumnIndex != null &&
                override.forcedColumnIndex in detectedColumns.indices
            ) {
                override.forcedColumnIndex
            } else {
                val match = GroupNormalizer.findBestMatch(
                    detectedColumns.map { it.rawHeaderText },
                    targetGroup
                )
                if (match != null && match.isConfident) {
                    match.matchedColumnIndex
                } else {
                    return@withContext OcrOutcome.NeedsGroupSelection(
                        columns = detectedColumns,
                        targetGroup = targetGroup,
                        imageWidth = prepared.width,
                        imageHeight = prepared.height,
                        localSourceImagePath = localPath
                    )
                }
            }

            val targetColumn = detectedColumns[selectedColIndex]
            val warnings = mutableListOf<String>()

            // 3. Recognize dates for each day block (supporting 90° CCW, 90° CW, and upright)
            val fallbackYear = headerMeta.academicYear?.substringBefore("–")?.toIntOrNull()
                ?: LocalDate.now().year
            val parsedDayDates = MutableList<LocalDate?>(grid.dayBlocks.size) { null }
            for (dIdx in grid.dayBlocks.indices) {
                coroutineContext.ensureActive()
                val dayBlock = grid.dayBlocks[dIdx]
                parsedDayDates[dIdx] = recognizeVerticalDate(
                    tess = tess,
                    bitmap = prepared.colorBitmap,
                    left = grid.dateColLeft,
                    top = dayBlock.topY,
                    right = grid.dateColRight,
                    bottom = dayBlock.bottomY,
                    fallbackYear = fallbackYear
                )
            }

            // Fill missing day dates monotonically if at least one anchor date was recognized
            val anchorIndex = parsedDayDates.indexOfFirst { it != null }
            if (anchorIndex >= 0) {
                val anchorDate = parsedDayDates[anchorIndex]!!
                for (i in parsedDayDates.indices) {
                    if (parsedDayDates[i] == null) {
                        parsedDayDates[i] = anchorDate.plusDays((i - anchorIndex).toLong())
                        warnings.add("Дата для дня ${i + 1} восстановлена по последовательности календаря — проверьте её.")
                    }
                }
            } else {
                // Fallback to current week Monday if date column couldn't be read at all
                val today = LocalDate.now()
                val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
                for (i in parsedDayDates.indices) {
                    parsedDayDates[i] = monday.plusDays(i.toLong())
                }
                warnings.add("Не удалось распознать даты в левом столбце — подставлена текущая неделя. Проверьте даты.")
            }

            // 4. Recognize time slots and lessons inside target group column
            val totalRows = grid.dayBlocks.sumOf { it.rowTops.size }.coerceAtLeast(1)
            var processedRows = 0
            val draftLessons = mutableListOf<DraftLesson>()

            for (dIdx in grid.dayBlocks.indices) {
                val dayBlock = grid.dayBlocks[dIdx]
                val dayDate = parsedDayDates[dIdx] ?: continue
                var lastValidTimeRange: TimeRange? = null

                var rowIdx = 0
                while (rowIdx < dayBlock.rowTops.size) {
                    coroutineContext.ensureActive()
                    val rowTop = dayBlock.rowTops[rowIdx]
                    var rowBottom = dayBlock.rowBottoms[rowIdx]

                    // Check if consecutive rows in the selected group column are vertically merged
                    var spanCount = 1
                    while (rowIdx + spanCount < dayBlock.rowTops.size &&
                        GridGeometryDetector.isBorderAbsentBetweenRows(
                            binary = prepared.binaryMask,
                            width = prepared.width,
                            height = prepared.height,
                            yBoundary = rowBottom,
                            colLeft = targetColumn.leftPx,
                            colRight = targetColumn.rightPx
                        )
                    ) {
                        rowBottom = dayBlock.rowBottoms[rowIdx + spanCount]
                        spanCount++
                    }

                    val progressFrac = 0.45f + 0.48f * (processedRows.toFloat() / totalRows.toFloat())
                    onProgress(
                        OcrProgress(
                            stage = OcrStage.RECOGNIZING_LESSONS,
                            fraction = progressFrac,
                            detail = "Распознавание: ${DateTimeParser.formatDateRussian(dayDate)}, пара ${rowIdx + 1}"
                        )
                    )

                    // Time column OCR for this row
                    val (rawTime, _) = recognizeRegion(
                        tess = tess,
                        bitmap = prepared.colorBitmap,
                        left = grid.timeColLeft,
                        top = rowTop,
                        right = grid.timeColRight,
                        bottom = dayBlock.rowBottoms[rowIdx],
                        pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
                        targetHeight = 84
                    )
                    val parsedTime = DateTimeParser.parseTimeRange(rawTime)
                        ?: defaultTimeSlotForPair(rowIdx + 1, lastValidTimeRange)
                    lastValidTimeRange = parsedTime

                    // Check ink ratio inside target cell BEFORE running OCR (fast & prevents hallucination on blank cells)
                    val inkRatio = GridGeometryDetector.cellInkRatio(
                        binary = prepared.binaryMask,
                        width = prepared.width,
                        height = prepared.height,
                        left = targetColumn.leftPx,
                        top = rowTop,
                        right = targetColumn.rightPx,
                        bottom = rowBottom
                    )

                    if (inkRatio >= 0.015f) {
                        val (rawSubject, conf) = recognizeLessonCell(
                            tess = tess,
                            getEngTess = { getEngTess() },
                            bitmap = prepared.colorBitmap,
                            luma = prepared.luma,
                            imgWidth = prepared.width,
                            imgHeight = prepared.height,
                            left = targetColumn.leftPx,
                            top = rowTop,
                            right = targetColumn.rightPx,
                            bottom = rowBottom
                        )

                        val cleaned = SubjectCleaner.cleanCellText(
                            rawOcr = rawSubject,
                            ocrConfidence = conf
                        )
                        if (cleaned.subjectName != null && !cleaned.isServiceNoteOnly) {
                            val colorHex = ImagePreprocessor.extractCellHighlightColorHex(
                                colorBitmap = prepared.colorBitmap,
                                left = targetColumn.leftPx,
                                top = rowTop,
                                right = targetColumn.rightPx,
                                bottom = rowBottom
                            )

                            val normRect = NormalizedRect(
                                left = targetColumn.leftPx.toFloat() / prepared.width,
                                top = rowTop.toFloat() / prepared.height,
                                right = targetColumn.rightPx.toFloat() / prepared.width,
                                bottom = rowBottom.toFloat() / prepared.height
                            )

                            val endTime = if (spanCount > 1) {
                                val lastRowEnd = DateTimeParser.parseTimeRange(
                                    recognizeRegion(
                                        tess = tess,
                                        bitmap = prepared.colorBitmap,
                                        left = grid.timeColLeft,
                                        top = dayBlock.rowTops[rowIdx + spanCount - 1],
                                        right = grid.timeColRight,
                                        bottom = dayBlock.rowBottoms[rowIdx + spanCount - 1],
                                        pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
                                        targetHeight = 84
                                    ).first
                                )?.end
                                lastRowEnd ?: parsedTime.end
                            } else {
                                parsedTime.end
                            }

                            draftLessons.add(
                                DraftLesson(
                                    tempId = UUID.randomUUID().toString(),
                                    date = dayDate,
                                    pairNumber = rowIdx + 1,
                                    startTime = parsedTime.start,
                                    endTime = endTime,
                                    originalSubject = cleaned.subjectName,
                                    rawOcrText = rawSubject.trim(),
                                    room = cleaned.room,
                                    extraInfo = cleaned.extraInfo,
                                    cellColorHex = colorHex,
                                    confidence = conf,
                                    isUncertain = conf < 0.72f,
                                    sourceCropRect = normRect
                                )
                            )
                        }
                    }

                    processedRows += spanCount
                    rowIdx += spanCount
                }
            }

            onProgress(OcrProgress(OcrStage.BUILDING_SCHEDULE, 0.96f, "Сборка расписания недели"))

            val resolvedDates = parsedDayDates.filterNotNull()
            val startDate = resolvedDates.minOrNull() ?: LocalDate.now()
            val endDate = resolvedDates.maxOrNull() ?: startDate.plusDays(5)

            val resolvedWeekNum = headerMeta.weekNumber ?: 1
            val resolvedYear = headerMeta.academicYear ?: "${startDate.year}–${startDate.year + 1}"

            if (headerMeta.weekNumber == null) {
                warnings.add("Номер учебной недели не распознан — проверьте его вручную.")
            }

            val draft = ParsedScheduleDraft(
                academicYear = resolvedYear,
                weekNumber = resolvedWeekNum,
                startDate = startDate,
                endDate = endDate,
                groupName = GroupNormalizer.normalize(targetGroup),
                detectedColumns = detectedColumns,
                selectedColumnIndex = selectedColIndex,
                lessons = draftLessons,
                warnings = warnings,
                localSourceImagePath = localPath,
                dateColRect = NormalizedRect(
                    grid.dateColLeft.toFloat() / prepared.width,
                    grid.headerTopY.toFloat() / prepared.height,
                    grid.dateColRight.toFloat() / prepared.width,
                    grid.tableBottom.toFloat() / prepared.height
                ),
                timeColRect = NormalizedRect(
                    grid.timeColLeft.toFloat() / prepared.width,
                    grid.headerTopY.toFloat() / prepared.height,
                    grid.timeColRight.toFloat() / prepared.width,
                    grid.tableBottom.toFloat() / prepared.height
                ),
                groupColRect = NormalizedRect(
                    targetColumn.leftPx.toFloat() / prepared.width,
                    grid.headerTopY.toFloat() / prepared.height,
                    targetColumn.rightPx.toFloat() / prepared.width,
                    grid.tableBottom.toFloat() / prepared.height
                ),
                headerRect = NormalizedRect(
                    grid.tableLeft.toFloat() / prepared.width,
                    0f,
                    grid.tableRight.toFloat() / prepared.width,
                    grid.headerBottomY.toFloat() / prepared.height
                )
            )

            OcrOutcome.Success(draft)
        } catch (_: kotlinx.coroutines.CancellationException) {
            OcrOutcome.Failure(
                type = OcrErrorType.CANCELLED,
                message = "Распознавание отменено пользователем.",
                suggestedAction = "Вы можете выбрать другое изображение или повторить анализ."
            )
        } catch (t: Throwable) {
            OcrOutcome.Failure(
                type = OcrErrorType.UNEXPECTED,
                message = "Ошибка анализа изображения: ${t.localizedMessage ?: "неизвестная ошибка"}",
                suggestedAction = "Попробуйте обрезать таблицу ближе к границам или загрузите более чёткий файл."
            )
        } finally {
            runCatching { tess?.recycle() }
            runCatching { engTess?.recycle() }
            runCatching { prepared?.colorBitmap?.recycle() }
        }
    }

    private fun recognizeLessonCell(
        tess: TessBaseAPI,
        getEngTess: () -> TessBaseAPI,
        bitmap: Bitmap,
        luma: IntArray,
        imgWidth: Int,
        imgHeight: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Pair<String, Float> {
        val blockResult = recognizeRegion(
            tess = tess,
            bitmap = bitmap,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK,
            targetHeight = 96
        )

        val isSingleLineHeight = (bottom - top) <= 28 && !blockResult.first.contains('\n')
        val needsRetry = blockResult.second < 0.80f ||
            blockResult.first.length <= 4 ||
            isSingleLineHeight ||
            hasOcrGarbageArtifacts(blockResult.first) ||
            isMixedScriptCandidate(blockResult.first)
        if (!needsRetry) return blockResult

        val lineResult = recognizeRegion(
            tess = tess,
            bitmap = bitmap,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
            targetHeight = 112
        )

        var best = pickBetterOcrCandidate(blockResult, lineResult)
        if (best.second < 0.65f || best.first.isBlank()) {
            val highResRetry = recognizeRegion(
                tess = tess,
                bitmap = bitmap,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
                targetHeight = 136
            )
            best = pickBetterOcrCandidate(best, highResRetry)
        }

        // Mixed Cyrillic + Latin cells or low-confidence garbage get split-segment OCR (rus+eng+kir | eng)
        val shouldTrySplitScript = best.second < 0.74f ||
            hasOcrGarbageArtifacts(best.first) ||
            isMixedScriptCandidate(best.first)
        if (shouldTrySplitScript && (right - left) >= 30 && (bottom - top) >= 10) {
            val splitCandidate = trySplitScriptRecognition(
                tess = tess,
                engTess = getEngTess(),
                bitmap = bitmap,
                luma = luma,
                imgWidth = imgWidth,
                imgHeight = imgHeight,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                allowFullEngFallback = best.second < 0.45f
            )
            if (splitCandidate != null) {
                best = pickBetterOcrCandidate(best, splitCandidate)
            }
        }
        return best
    }

    private fun trySplitScriptRecognition(
        tess: TessBaseAPI,
        engTess: TessBaseAPI,
        bitmap: Bitmap,
        luma: IntArray,
        imgWidth: Int,
        imgHeight: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        allowFullEngFallback: Boolean
    ): Pair<String, Float>? {
        val valley = findSplitScriptValley(luma, imgWidth, imgHeight, left, top, right, bottom)
        var bestSplit: Pair<String, Float>? = null

        if (valley != null) {
            val (splitX, hasBaselineDot) = valley
            val leftRes = recognizeRegion(
                tess = tess,
                bitmap = bitmap,
                left = left,
                top = top,
                right = (splitX + 2).coerceAtMost(right - 4),
                bottom = bottom,
                pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
                targetHeight = 120
            )
            val rightRes = recognizeRegion(
                tess = engTess,
                bitmap = bitmap,
                left = (splitX - 1).coerceAtLeast(left + 4),
                top = top,
                right = right,
                bottom = bottom,
                pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
                targetHeight = 120
            )

            val lTxt = leftRes.first.trim()
            val rTxt = rightRes.first.trim()
            if (lTxt.isNotEmpty() && rTxt.isNotEmpty()) {
                val combinedText = if (hasBaselineDot || lTxt.endsWith('.') || rTxt.startsWith('.')) {
                    "${lTxt.trimEnd('.')}.${rTxt.trimStart('.')}"
                } else {
                    "$lTxt $rTxt"
                }
                val combinedConf = (leftRes.second * 0.45f + rightRes.second * 0.55f).coerceIn(0f, 1f)
                bestSplit = combinedText to combinedConf
            }
        }

        if (!allowFullEngFallback && bestSplit != null) {
            return bestSplit
        }
        if (!allowFullEngFallback) return null

        // Also try pure English on the whole cell only when primary OCR had near-zero confidence
        val engFull = recognizeRegion(
            tess = engTess,
            bitmap = bitmap,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
            targetHeight = 120
        )
        return when {
            bestSplit == null -> engFull
            else -> pickBetterOcrCandidate(bestSplit, engFull)
        }
    }

    private fun findSplitScriptValley(
        luma: IntArray,
        imgWidth: Int,
        imgHeight: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Pair<Int, Boolean>? {
        val l = (left + 2).coerceIn(0, imgWidth - 2)
        val r = (right - 2).coerceIn(l + 1, imgWidth)
        var t = (top + 1).coerceIn(0, imgHeight - 2)
        var b = (bottom - 1).coerceIn(t + 1, imgHeight)
        val len = max(1, r - l)

        fun isDarkRow(y: Int): Boolean {
            var dark = 0
            val off = y * imgWidth
            for (x in l until r) {
                if (luma[off + x] < 145) dark++
            }
            return dark.toFloat() / len.toFloat() >= 0.65f
        }

        repeat(2) {
            if (b - t > 6 && isDarkRow(t)) t++
            if (b - t > 6 && isDarkRow(b - 1)) b--
        }

        val colW = r - l
        if (colW < 24 || b - t < 6) return null
        val upperEnd = t + max(3, ((b - t) * 0.72f).toInt())

        val darkCol = IntArray(colW)
        val upperCol = IntArray(colW)
        var firstInk = -1
        var lastInk = -1

        for (i in 0 until colW) {
            val x = l + i
            var totalD = 0
            var upperD = 0
            for (y in t until b) {
                if (luma[y * imgWidth + x] < 170) {
                    totalD++
                    if (y < upperEnd) upperD++
                }
            }
            darkCol[i] = totalD
            upperCol[i] = upperD
            if (totalD > 0) {
                if (firstInk < 0) firstInk = i
                lastInk = i
            }
        }

        if (firstInk < 0) return null
        val span = lastInk - firstInk
        if (span < 24) return null

        val lo = firstInk + (span * 0.35f).toInt()
        val hi = lastInk - (span * 0.20f).toInt()
        if (lo >= hi) return null

        var bestStart = -1
        var bestEnd = -1
        var bestScore = Double.NEGATIVE_INFINITY
        val targetMid = firstInk + span * 0.62

        var i = lo
        while (i <= hi) {
            if (upperCol[i] == 0) {
                var j = i
                while (j <= hi && upperCol[j] == 0) j++
                val runEnd = j - 1
                val runWidth = runEnd - i + 1
                val mid = (i + runEnd) / 2.0
                val score = (if (runWidth >= 2) 1000.0 else 0.0) +
                    runWidth * 10.0 -
                    abs(mid - targetMid) * 0.5
                if (score > bestScore) {
                    bestScore = score
                    bestStart = i
                    bestEnd = runEnd
                }
                i = j
            } else {
                i++
            }
        }

        if (bestStart < 0) return null
        var hasBaselineDot = false
        for (k in bestStart..bestEnd) {
            if (darkCol[k] > 0) {
                hasBaselineDot = true
                break
            }
        }
        val midX = l + (bestStart + bestEnd) / 2
        return midX to hasBaselineDot
    }

    private fun hasOcrGarbageArtifacts(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it == ']' || it == '[' || it == '}' || it == '{' || it == '|' }) return true
        // Digit embedded inside an alphabetic token (e.g. "Co6" for "Соб")
        return Regex("[A-Za-zА-Яа-яЁё]\\d").containsMatchIn(trimmed)
    }

    private fun isMixedScriptCandidate(raw: String): Boolean {
        val hasCyrillic = raw.any { it in '\u0400'..'\u04FF' }
        val hasLatin = raw.any { it in 'A'..'Z' || it in 'a'..'z' }
        return hasCyrillic && hasLatin
    }

    private fun pickBetterOcrCandidate(
        a: Pair<String, Float>,
        b: Pair<String, Float>
    ): Pair<String, Float> {
        val aClean = SubjectCleaner.cleanCellText(a.first, ocrConfidence = a.second)
        val bClean = SubjectCleaner.cleanCellText(b.first, ocrConfidence = b.second)
        if (aClean.subjectName == null && bClean.subjectName != null) return b
        if (bClean.subjectName == null && aClean.subjectName != null) return a

        // Prefer explicit punctuation preserved in raw OCR (e.g., "П/О" over "По")
        val aHasSlash = a.first.contains('/') || a.first.contains('\\')
        val bHasSlash = b.first.contains('/') || b.first.contains('\\')
        if (bHasSlash && !aHasSlash && b.second >= 0.45f) return b
        if (aHasSlash && !bHasSlash && a.second >= 0.45f) return a

        // Prefer candidates without OCR bracket/digit-in-word artifacts when confidence is usable
        val aBad = hasOcrGarbageArtifacts(a.first)
        val bBad = hasOcrGarbageArtifacts(b.first)
        if (aBad && !bBad && b.second >= 0.45f) return b
        if (bBad && !aBad && a.second >= 0.45f) return a

        return if (b.second > a.second + 0.04f) b else a
    }

    private fun recognizeRegion(
        tess: TessBaseAPI,
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        pageSegMode: Int,
        targetHeight: Int,
        rotateDegrees: Float = 0f
    ): Pair<String, Float> {
        val crop = ImagePreprocessor.prepareCellCropForOcr(
            source = bitmap,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            insetPx = 1,
            rotateDegrees = rotateDegrees,
            targetHeightPx = targetHeight
        )
        return try {
            tess.setPageSegMode(pageSegMode)
            tess.setImage(crop)
            val text = tess.getUTF8Text() ?: ""
            val conf = (tess.meanConfidence() / 100f).coerceIn(0f, 1f)
            text.trim() to conf
        } finally {
            crop.recycle()
        }
    }

    private fun recognizeVerticalDate(
        tess: TessBaseAPI,
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        fallbackYear: Int
    ): LocalDate? {
        // Vertical dates in Russian timetables are most often rotated 90° CW (read bottom-to-top -> rotate +90°),
        // or 270° (-90°), or upright 0° in landscape variants. Try 90° first, then 270°, then 0°.
        val rotations = floatArrayOf(90f, 270f, 0f)
        for (deg in rotations) {
            val (text, _) = recognizeRegion(
                tess = tess,
                bitmap = bitmap,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE,
                targetHeight = 96,
                rotateDegrees = deg
            )
            val parsed = DateTimeParser.parseDate(text, fallbackYear)
            if (parsed != null) return parsed
        }
        return null
    }

    private fun defaultTimeSlotForPair(pairNum: Int, previous: TimeRange?): TimeRange {
        val standardSlots = listOf(
            TimeRange(LocalTime.of(8, 0), LocalTime.of(9, 20)),
            TimeRange(LocalTime.of(9, 30), LocalTime.of(10, 50)),
            TimeRange(LocalTime.of(11, 0), LocalTime.of(12, 20)),
            TimeRange(LocalTime.of(13, 0), LocalTime.of(14, 20)),
            TimeRange(LocalTime.of(14, 30), LocalTime.of(15, 50)),
            TimeRange(LocalTime.of(16, 0), LocalTime.of(17, 20)),
            TimeRange(LocalTime.of(17, 30), LocalTime.of(18, 50))
        )
        if (pairNum in 1..standardSlots.size) {
            return standardSlots[pairNum - 1]
        }
        val start = previous?.end?.plusMinutes(10) ?: LocalTime.of(8, 0)
        return TimeRange(start, start.plusMinutes(80))
    }
}
