package com.para.schedule.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.para.schedule.data.preferences.ExportAspectRatio
import com.para.schedule.data.preferences.ExportLayoutMode
import com.para.schedule.data.preferences.ExportThemeMode
import com.para.schedule.domain.logic.DateTimeParser
import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.NormalizedRect
import com.para.schedule.domain.model.ScheduleWeekModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ExportSourceMode {
    MODERN_RENDER,
    ORIGINAL_TABLE_CROP
}

data class ExportOptions(
    val sourceMode: ExportSourceMode = ExportSourceMode.MODERN_RENDER,
    val layoutMode: ExportLayoutMode = ExportLayoutMode.VERTICAL,
    val themeMode: ExportThemeMode = ExportThemeMode.MATERIAL_YOU,
    val aspectRatio: ExportAspectRatio = ExportAspectRatio.RATIO_3_4,
    val textScale: Float = 1.0f,
    val accentColorHex: String = "#3B66F5"
)

object ScheduleImageExporter {

    private data class ExportPalette(
        val background: Int,
        val cardBg: Int,
        val cardStroke: Int,
        val headerBg: Int,
        val primaryText: Int,
        val secondaryText: Int,
        val accent: Int,
        val isTransparent: Boolean
    )

    suspend fun generateBitmap(
        week: ScheduleWeekModel,
        options: ExportOptions
    ): Bitmap = withContext(Dispatchers.Default) {
        if (options.sourceMode == ExportSourceMode.ORIGINAL_TABLE_CROP &&
            !week.sourceImagePath.isNullOrBlank() &&
            File(week.sourceImagePath).exists()
        ) {
            generateOriginalCropBitmap(week, options)
                ?: generateModernBitmap(week, options)
        } else {
            generateModernBitmap(week, options)
        }
    }

    private fun generateOriginalCropBitmap(
        week: ScheduleWeekModel,
        options: ExportOptions
    ): Bitmap? {
        val path = week.sourceImagePath ?: return null
        val src = BitmapFactory.decodeFile(path) ?: return null
        return try {
            val dateRect = NormalizedRect.decode(week.detectedDateColRect) ?: return null
            val timeRect = NormalizedRect.decode(week.detectedTimeColRect) ?: return null
            val groupRect = NormalizedRect.decode(week.detectedGroupColRect) ?: return null

            val dateCropRect = toPixelRect(dateRect, src.width, src.height)
            val timeCropRect = toPixelRect(timeRect, src.width, src.height)
            val groupCropRect = toPixelRect(groupRect, src.width, src.height)

            val totalW = dateCropRect.width() + timeCropRect.width() + groupCropRect.width()
            val bodyH = max(dateCropRect.height(), max(timeCropRect.height(), groupCropRect.height()))
            if (totalW <= 20 || bodyH <= 20) return null

            // Upscale stitched compact table cleanly to high resolution (~1200px wide)
            val scale = (1200f / totalW.toFloat()).coerceIn(1.5f, 3.5f)
            val dw = (dateCropRect.width() * scale).roundToInt().coerceAtLeast(8)
            val tw = (timeCropRect.width() * scale).roundToInt().coerceAtLeast(8)
            val gw = (groupCropRect.width() * scale).roundToInt().coerceAtLeast(8)
            val scaledW = dw + tw + gw
            val scaledBodyH = (bodyH * scale).roundToInt()
            val bannerH = (92f * options.textScale).roundToInt()
            val pad = 32

            val palette = resolvePalette(options)
            val out = Bitmap.createBitmap(
                scaledW + pad * 2,
                scaledBodyH + bannerH + pad * 2,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(out)
            if (!palette.isTransparent) {
                canvas.drawColor(palette.background)
            }

            // Draw clean header summary bar above the cropped table strips
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.primaryText
                textSize = 36f * options.textScale
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.secondaryText
                textSize = 24f * options.textScale
            }
            canvas.drawText(
                "${week.groupName}  •  ${week.weekNumber}-я неделя",
                pad.toFloat(),
                pad + 38f * options.textScale,
                titlePaint
            )
            canvas.drawText(
                "${DateTimeParser.formatDateRange(week.startDate, week.endDate)} (${week.academicYear})",
                pad.toFloat(),
                pad + 74f * options.textScale,
                subPaint
            )

            val topY = pad + bannerH

            val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(src, dateCropRect, Rect(pad, topY, pad + dw, topY + scaledBodyH), imgPaint)
            canvas.drawBitmap(src, timeCropRect, Rect(pad + dw, topY, pad + dw + tw, topY + scaledBodyH), imgPaint)
            canvas.drawBitmap(src, groupCropRect, Rect(pad + dw + tw, topY, pad + dw + tw + gw, topY + scaledBodyH), imgPaint)

            val borderPaint = Paint().apply {
                color = Color.argb(180, 60, 60, 60)
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
            canvas.drawRect(pad.toFloat(), topY.toFloat(), (pad + scaledW).toFloat(), (topY + scaledBodyH).toFloat(), borderPaint)
            out
        } finally {
            src.recycle()
        }
    }

    private fun generateModernBitmap(
        week: ScheduleWeekModel,
        options: ExportOptions
    ): Bitmap {
        val (outW, outH) = when (options.aspectRatio) {
            ExportAspectRatio.RATIO_1_1 -> 1600 to 1600
            ExportAspectRatio.RATIO_4_3 -> 1920 to 1440
            ExportAspectRatio.RATIO_3_4 -> 1440 to 1920
            ExportAspectRatio.RATIO_9_16 -> 1260 to 2240
            ExportAspectRatio.RATIO_16_9 -> 2240 to 1260
        }
        val palette = resolvePalette(options)
        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        if (!palette.isTransparent) {
            canvas.drawColor(palette.background)
        }

        val pad = 56f
        val headerH = 152f
        drawHeader(canvas, week, options, palette, pad, outW - pad * 2, headerH)

        val daysMap = week.lessons
            .groupBy { it.date }
            .toSortedMap()

        val dates: List<LocalDate> = if (daysMap.isNotEmpty()) {
            daysMap.keys.toList()
        } else {
            (0L..5L).map { week.startDate.plusDays(it) }
        }

        val contentTop = pad + headerH + 24f
        val contentHeight = outH - contentTop - pad
        val contentWidth = outW - pad * 2

        when (options.layoutMode) {
            ExportLayoutMode.COMPACT_TABLE -> drawCompactTable(
                canvas, dates, daysMap, options, palette, pad, contentTop, contentWidth, contentHeight
            )
            ExportLayoutMode.HORIZONTAL -> drawGridDays(
                canvas, dates, daysMap, options, palette, pad, contentTop, contentWidth, contentHeight,
                columns = min(3, max(1, dates.size))
            )
            ExportLayoutMode.SQUARE -> drawGridDays(
                canvas, dates, daysMap, options, palette, pad, contentTop, contentWidth, contentHeight,
                columns = 2
            )
            ExportLayoutMode.VERTICAL -> {
                val cols = if (outW > outH) 3 else if (dates.size > 4 && outH < 1700) 2 else 1
                drawGridDays(
                    canvas, dates, daysMap, options, palette, pad, contentTop, contentWidth, contentHeight,
                    columns = cols
                )
            }
        }

        return bitmap
    }

    private fun drawHeader(
        canvas: Canvas,
        week: ScheduleWeekModel,
        options: ExportOptions,
        palette: ExportPalette,
        left: Float,
        width: Float,
        height: Float
    ) {
        val headerRect = RectF(left, left, left + width, left + height)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.headerBg }
        canvas.drawRoundRect(headerRect, 32f, 32f, bgPaint)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }
        val groupPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 42f * options.textScale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val groupWidth = groupPaint.measureText(week.groupName)
        val badgeRect = RectF(left + 32f, left + 30f, left + 32f + groupWidth + 48f, left + 98f)
        canvas.drawRoundRect(badgeRect, 20f, 20f, badgePaint)
        canvas.drawText(week.groupName, badgeRect.left + 24f, badgeRect.bottom - 20f, groupPaint)

        val weekTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.primaryText
            textSize = 40f * options.textScale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(
            "${week.weekNumber}-я учебная неделя",
            badgeRect.right + 28f,
            left + 78f,
            weekTitlePaint
        )

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.secondaryText
            textSize = 28f * options.textScale
        }
        canvas.drawText(
            "${DateTimeParser.formatDateRange(week.startDate, week.endDate)}  •  ${week.academicYear}",
            left + 34f,
            left + 132f,
            metaPaint
        )
    }

    private fun drawGridDays(
        canvas: Canvas,
        dates: List<LocalDate>,
        daysMap: Map<LocalDate, List<LessonItem>>,
        options: ExportOptions,
        palette: ExportPalette,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        columns: Int
    ) {
        val gap = 22f
        val rows = ceil(dates.size.toFloat() / columns.toFloat()).toInt().coerceAtLeast(1)
        val cardW = (width - gap * (columns - 1)) / columns
        val cardH = (height - gap * (rows - 1)) / rows

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.cardBg }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.cardStroke
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }

        dates.forEachIndexed { idx, date ->
            val col = idx % columns
            val row = idx / columns
            val x = left + col * (cardW + gap)
            val y = top + row * (cardH + gap)
            val rect = RectF(x, y, x + cardW, y + cardH)
            canvas.drawRoundRect(rect, 26f, 26f, cardPaint)
            canvas.drawRoundRect(rect, 26f, 26f, strokePaint)

            val dayTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.accent
                textSize = 29f * options.textScale
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(
                DateTimeParser.formatDayWithDateRussian(date),
                x + 26f,
                y + 44f,
                dayTitlePaint
            )

            val lessons = daysMap[date].orEmpty().sortedBy { it.startTime }
            if (lessons.isEmpty()) {
                val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.secondaryText
                    textSize = 24f * options.textScale
                }
                canvas.drawText("Занятий нет", x + 26f, y + 92f, emptyPaint)
            } else {
                val availH = (cardH - 72f).coerceAtLeast(60f)
                val rowH = min(56f * options.textScale, availH / lessons.size)
                val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.secondaryText
                    textSize = min(23f * options.textScale, rowH * 0.56f)
                }
                val subjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.primaryText
                    textSize = min(26f * options.textScale, rowH * 0.62f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

                lessons.forEachIndexed { lIdx, lesson ->
                    val ly = y + 72f + lIdx * rowH + rowH * 0.55f
                    val dotColor = parseColorOrDefault(lesson.cellColorHex, palette.accent)
                    dotPaint.color = dotColor
                    canvas.drawCircle(x + 32f, ly - 8f, 7f, dotPaint)

                    val timeStr = DateTimeParser.formatTimeRange(lesson.startTime, lesson.endTime)
                    canvas.drawText(timeStr, x + 52f, ly, timePaint)

                    val timeW = timePaint.measureText("00:00–00:00 ")
                    val subjX = x + 52f + timeW + 14f
                    val maxSubjW = (x + cardW - 22f - subjX).coerceAtLeast(80f)
                    val title = ellipsizeText(
                        buildString {
                            append(lesson.displaySubject)
                            if (!lesson.room.isNullOrBlank()) append(" (${lesson.room})")
                        },
                        subjPaint,
                        maxSubjW
                    )
                    canvas.drawText(title, subjX, ly, subjPaint)
                }
            }
        }
    }

    private fun drawCompactTable(
        canvas: Canvas,
        dates: List<LocalDate>,
        daysMap: Map<LocalDate, List<LessonItem>>,
        options: ExportOptions,
        palette: ExportPalette,
        left: Float,
        top: Float,
        width: Float,
        height: Float
    ) {
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.cardBg }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.cardStroke
            strokeWidth = 2f
        }
        val bgRect = RectF(left, top, left + width, top + height)
        canvas.drawRoundRect(bgRect, 26f, 26f, cardPaint)

        val totalRows = dates.sumOf { max(1, daysMap[it]?.size ?: 0) }.coerceAtLeast(1)
        val rowH = min(64f, (height - 32f) / totalRows)
        val dateColW = width * 0.24f
        val timeColW = width * 0.22f

        val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.accent
            textSize = min(24f * options.textScale, rowH * 0.55f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.secondaryText
            textSize = min(22f * options.textScale, rowH * 0.52f)
        }
        val subjPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.primaryText
            textSize = min(24f * options.textScale, rowH * 0.56f)
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)

        var curY = top + 16f
        for (date in dates) {
            val dayLessons = daysMap[date].orEmpty().sortedBy { it.startTime }
            val blockRows = max(1, dayLessons.size)
            val blockBottom = curY + blockRows * rowH

            canvas.drawText(
                "${DateTimeParser.shortDayName(date.dayOfWeek)}, ${DateTimeParser.formatDateRussian(date)}",
                left + 20f,
                curY + rowH * 0.65f,
                dayPaint
            )

            if (dayLessons.isEmpty()) {
                canvas.drawText("—", left + dateColW + 20f, curY + rowH * 0.65f, timePaint)
                canvas.drawText("Занятий нет", left + dateColW + timeColW + 20f, curY + rowH * 0.65f, timePaint)
            } else {
                dayLessons.forEachIndexed { idx, lesson ->
                    val ry = curY + idx * rowH
                    if (lesson.cellColorHex != null) {
                        badgePaint.color = parseColorOrDefault(lesson.cellColorHex, palette.accent)
                        badgePaint.alpha = 55
                        canvas.drawRect(
                            left + dateColW + timeColW + 4f,
                            ry + 4f,
                            left + width - 12f,
                            ry + rowH - 4f,
                            badgePaint
                        )
                    }
                    canvas.drawText(
                        DateTimeParser.formatTimeRange(lesson.startTime, lesson.endTime),
                        left + dateColW + 14f,
                        ry + rowH * 0.65f,
                        timePaint
                    )
                    val subj = ellipsizeText(
                        lesson.displaySubject,
                        subjPaint,
                        width - dateColW - timeColW - 32f
                    )
                    canvas.drawText(subj, left + dateColW + timeColW + 18f, ry + rowH * 0.65f, subjPaint)
                }
            }

            canvas.drawLine(left + 16f, blockBottom, left + width - 16f, blockBottom, linePaint)
            curY = blockBottom
        }
    }

    fun buildExportFileName(week: ScheduleWeekModel): String {
        val safeGroup = transliterateGroup(week.groupName)
        val year = week.academicYear.substringBefore("–").ifBlank { week.startDate.year.toString() }
        return "Para_${safeGroup}_Week${week.weekNumber}_$year.png"
    }

    suspend fun saveToGallery(
        context: Context,
        bitmap: Bitmap,
        fileName: String
    ): Uri? = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Para")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (_: Throwable) {
            resolver.delete(uri, null, null)
            null
        }
    }

    suspend fun createShareIntent(
        context: Context,
        bitmap: Bitmap,
        fileName: String
    ): Intent = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exported_images")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun resolvePalette(options: ExportOptions): ExportPalette {
        val accent = parseColorOrDefault(options.accentColorHex, Color.parseColor("#3B66F5"))
        return when (options.themeMode) {
            ExportThemeMode.LIGHT -> ExportPalette(
                background = Color.parseColor("#F6F7FB"),
                cardBg = Color.WHITE,
                cardStroke = Color.parseColor("#E3E6EE"),
                headerBg = Color.WHITE,
                primaryText = Color.parseColor("#161922"),
                secondaryText = Color.parseColor("#5C6475"),
                accent = accent,
                isTransparent = false
            )
            ExportThemeMode.DARK -> ExportPalette(
                background = Color.parseColor("#12151C"),
                cardBg = Color.parseColor("#1C212C"),
                cardStroke = Color.parseColor("#2B3242"),
                headerBg = Color.parseColor("#1C212C"),
                primaryText = Color.parseColor("#EEF1F7"),
                secondaryText = Color.parseColor("#9AA3B5"),
                accent = accent,
                isTransparent = false
            )
            ExportThemeMode.AMOLED -> ExportPalette(
                background = Color.BLACK,
                cardBg = Color.parseColor("#0D0F14"),
                cardStroke = Color.parseColor("#222630"),
                headerBg = Color.parseColor("#0D0F14"),
                primaryText = Color.WHITE,
                secondaryText = Color.parseColor("#9AA0AD"),
                accent = accent,
                isTransparent = false
            )
            ExportThemeMode.MATERIAL_YOU -> ExportPalette(
                background = Color.parseColor("#EEF2FA"),
                cardBg = Color.parseColor("#FFFFFF"),
                cardStroke = Color.parseColor("#D6DFF2"),
                headerBg = Color.parseColor("#E1E9FA"),
                primaryText = Color.parseColor("#141B2B"),
                secondaryText = Color.parseColor("#4D5870"),
                accent = accent,
                isTransparent = false
            )
            ExportThemeMode.TRANSPARENT -> ExportPalette(
                background = Color.TRANSPARENT,
                cardBg = Color.argb(228, 255, 255, 255),
                cardStroke = Color.argb(120, 180, 190, 210),
                headerBg = Color.argb(236, 245, 248, 255),
                primaryText = Color.parseColor("#161922"),
                secondaryText = Color.parseColor("#4E5668"),
                accent = accent,
                isTransparent = true
            )
        }
    }

    private fun toPixelRect(norm: NormalizedRect, w: Int, h: Int): Rect {
        val l = (norm.left * w).roundToInt().coerceIn(0, w - 2)
        val t = (norm.top * h).roundToInt().coerceIn(0, h - 2)
        val r = (norm.right * w).roundToInt().coerceIn(l + 2, w)
        val b = (norm.bottom * h).roundToInt().coerceIn(t + 2, h)
        return Rect(l, t, r, b)
    }

    private fun ellipsizeText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun parseColorOrDefault(hex: String?, defaultColor: Int): Int {
        if (hex.isNullOrBlank()) return defaultColor
        return runCatching { Color.parseColor(hex) }.getOrDefault(defaultColor)
    }

    private fun transliterateGroup(group: String): String {
        val map = mapOf(
            'А' to "A", 'Б' to "B", 'В' to "V", 'Г' to "G", 'Д' to "D", 'Е' to "E",
            'Ж' to "Zh", 'З' to "Z", 'И' to "I", 'К' to "K", 'Л' to "L", 'М' to "M",
            'Н' to "N", 'О' to "O", 'П' to "P", 'Р' to "R", 'С' to "S", 'Т' to "T",
            'У' to "U", 'Ф' to "F", 'Х' to "Kh", 'Ц' to "Ts", 'Ч' to "Ch", 'Ш' to "Sh",
            'Ю' to "Yu", 'Я' to "Ya"
        )
        val sb = StringBuilder()
        for (c in group.uppercase()) {
            sb.append(map[c] ?: if (c.isLetterOrDigit() || c == '-' || c == '_') c else '-')
        }
        return sb.toString()
    }
}
