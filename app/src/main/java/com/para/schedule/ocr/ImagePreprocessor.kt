package com.para.schedule.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.para.schedule.domain.model.NormalizedRect
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PreparedImages(
    val colorBitmap: Bitmap,
    val luma: IntArray,
    val binaryMask: BooleanArray,
    val width: Int,
    val height: Int,
    val skewAngleDeg: Float,
    val localSourcePath: String
)

object ImagePreprocessor {

    /**
     * Copies picked/shared image into internal app storage so future archive view & Mode B export
     * never fail due to revoked Photo Picker URI permissions.
     */
    fun copyUriToInternalStorage(context: Context, uri: Uri): String {
        val dir = File(context.filesDir, "schedule_sources")
        if (!dir.exists()) dir.mkdirs()
        val destFile = File(dir, "sched_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.png")

        val decoded = decodeOrientedBitmap(context, uri)
            ?: throw IllegalStateException("Не удалось декодировать изображение")

        FileOutputStream(destFile).use { out ->
            decoded.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        decoded.recycle()
        return destFile.absolutePath
    }

    fun decodeOrientedBitmap(context: Context, uri: Uri): Bitmap? {
        val exifOrientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }

        // Guard against OOM on 24MP+ camera photos while preserving crisp high-res text
        val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > 3200) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val matrix = Matrix()
        when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        }
        if (matrix.isIdentity) return raw
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    fun prepareForAnalysis(
        sourceFilePath: String,
        manualCrop: NormalizedRect? = null
    ): PreparedImages {
        val original = BitmapFactory.decodeFile(sourceFilePath)
            ?: throw IllegalStateException("Файл изображения недоступен")

        val cropped = if (manualCrop != null) {
            val l = (manualCrop.left * original.width).roundToInt().coerceIn(0, original.width - 10)
            val t = (manualCrop.top * original.height).roundToInt().coerceIn(0, original.height - 10)
            val r = (manualCrop.right * original.width).roundToInt().coerceIn(l + 10, original.width)
            val b = (manualCrop.bottom * original.height).roundToInt().coerceIn(t + 10, original.height)
            val sub = Bitmap.createBitmap(original, l, t, r - l, b - t)
            original.recycle()
            sub
        } else {
            original
        }

        // Estimate skew using unified projection-profile detector (returns clockwise deskew correction angle)
        val initialLuma = extractLuma(cropped)
        val skew = GridGeometryDetector.estimateSkewAngle(cropped.width, cropped.height, initialLuma)
        val deskewed = if (abs(skew) >= 0.35f) {
            val mat = Matrix().apply { postRotate(skew, cropped.width / 2f, cropped.height / 2f) }
            val rotated = Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, mat, true)
            // Fill rotated corners with white background instead of black
            val cleanWhite = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(cleanWhite)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(rotated, 0f, 0f, null)
            rotated.recycle()
            cropped.recycle()
            cleanWhite
        } else {
            cropped
        }

        // Optional perspective correction if outer table trapezoid is tilted
        val rectified = rectifyPerspectiveIfNeeded(deskewed)
        if (rectified !== deskewed) deskewed.recycle()

        val luma = extractLuma(rectified)
        val binary = GridGeometryDetector.computeAdaptiveBinary(rectified.width, rectified.height, luma)

        return PreparedImages(
            colorBitmap = rectified,
            luma = luma,
            binaryMask = binary,
            width = rectified.width,
            height = rectified.height,
            skewAngleDeg = skew,
            localSourcePath = sourceFilePath
        )
    }

    fun extractLuma(bitmap: Bitmap): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val luma = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = (r * 77 + g * 150 + b * 29) ushr 8
        }
        return luma
    }

    /**
     * Checks whether the outer dark border forms a skewed quadrilateral (perspective distortion)
     * and warps it back to an axis-aligned rectangle if needed.
     */
    private fun rectifyPerspectiveIfNeeded(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return bitmap
        val luma = extractLuma(bitmap)
        val binary = GridGeometryDetector.computeAdaptiveBinary(w, h, luma)

        // Probe left/right edge X positions near top quarter and bottom quarter
        val yTop = (h * 0.15f).roundToInt()
        val yBot = (h * 0.85f).roundToInt()

        val topLeftX = findFirstDarkX(binary, w, yTop, 0, w / 4)
        val botLeftX = findFirstDarkX(binary, w, yBot, 0, w / 4)
        val topRightX = findLastDarkX(binary, w, yTop, w * 3 / 4, w - 1)
        val botRightX = findLastDarkX(binary, w, yBot, w * 3 / 4, w - 1)

        if (topLeftX < 0 || botLeftX < 0 || topRightX < 0 || botRightX < 0) return bitmap

        val leftDiff = abs(topLeftX - botLeftX)
        val rightDiff = abs(topRightX - botRightX)
        val minDiff = max(14, w / 55)
        val maxReasonableDiff = w / 6

        val bothEdgesSlanted = leftDiff in minDiff..maxReasonableDiff && rightDiff in (minDiff / 2)..maxReasonableDiff
        val rightStronglySlanted = rightDiff in max(24, w / 30)..maxReasonableDiff
        val leftStronglySlanted = leftDiff in max(24, w / 30)..maxReasonableDiff && rightDiff > 2

        if (bothEdgesSlanted || rightStronglySlanted || leftStronglySlanted) {
            val src = floatArrayOf(
                topLeftX.toFloat(), yTop.toFloat(),
                topRightX.toFloat(), yTop.toFloat(),
                botRightX.toFloat(), yBot.toFloat(),
                botLeftX.toFloat(), yBot.toFloat()
            )
            val dstLeft = min(topLeftX, botLeftX).toFloat()
            val dstRight = max(topRightX, botRightX).toFloat()
            val dst = floatArrayOf(
                dstLeft, yTop.toFloat(),
                dstRight, yTop.toFloat(),
                dstRight, yBot.toFloat(),
                dstLeft, yBot.toFloat()
            )
            val matrix = Matrix()
            if (matrix.setPolyToPoly(src, 0, dst, 0, 4)) {
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(out)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(bitmap, matrix, null)
                return out
            }
        }
        return bitmap
    }

    private fun findFirstDarkX(binary: BooleanArray, width: Int, y: Int, startX: Int, endX: Int): Int {
        val rowOff = y * width
        for (x in startX..endX) {
            if (binary[rowOff + x]) return x
        }
        return -1
    }

    private fun findLastDarkX(binary: BooleanArray, width: Int, y: Int, startX: Int, endX: Int): Int {
        val rowOff = y * width
        for (x in endX downTo startX) {
            if (binary[rowOff + x]) return x
        }
        return -1
    }

    /**
     * Crops a cell cleanly inside its grid borders, strips any residual dark grid border lines
     * without clipping letter descenders, upscales small text cleanly, and enhances contrast with
     * gamma stroke preservation so thin punctuation ('/', '.') survives Tesseract's Otsu binarizer.
     */
    fun prepareCellCropForOcr(
        source: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        insetPx: Int = 1,
        rotateDegrees: Float = 0f,
        targetHeightPx: Int = 96
    ): Bitmap {
        var l = (left + insetPx).coerceIn(0, source.width - 2)
        var t = (top + insetPx).coerceIn(0, source.height - 2)
        var r = (right - insetPx).coerceIn(l + 2, source.width)
        var b = (bottom - insetPx).coerceIn(t + 2, source.height)

        // Strip residual 1px dark border lines at edges (e.g. 2px day dividers) without clipping text
        val trimMax = 2
        repeat(trimMax) {
            if (b - t > 6 && isDarkBorderRow(source, l, r, t)) t++
            if (b - t > 6 && isDarkBorderRow(source, l, r, b - 1)) b--
            if (r - l > 6 && isDarkBorderCol(source, l, t, b)) l++
            if (r - l > 6 && isDarkBorderCol(source, r - 1, t, b)) r--
        }

        var crop = Bitmap.createBitmap(source, l, t, r - l, b - t)
        if (rotateDegrees != 0f) {
            val mat = Matrix().apply { postRotate(rotateDegrees) }
            val rotated = Bitmap.createBitmap(crop, 0, 0, crop.width, crop.height, mat, true)
            crop.recycle()
            crop = rotated
        }

        // Upscale small text cleanly
        val scale = (targetHeightPx.toFloat() / crop.height.toFloat()).coerceIn(1.5f, 4.5f)
        val scaledW = (crop.width * scale).roundToInt().coerceAtLeast(16)
        val scaledH = (crop.height * scale).roundToInt().coerceAtLeast(16)
        val scaled = Bitmap.createScaledBitmap(crop, scaledW, scaledH, true)
        if (scaled !== crop) crop.recycle()

        // Contrast-normalized grayscale with stroke-preserving gamma and white quiet margin
        val pad = 16
        val outW = scaledW + pad * 2
        val outH = scaledH + pad * 2
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(scaledW * scaledH)
        scaled.getPixels(pixels, 0, scaledW, 0, 0, scaledW, scaledH)
        scaled.recycle()

        val hist = IntArray(256)
        val lumas = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val lum = (((p ushr 16) and 0xFF) * 77 + ((p ushr 8) and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8
            lumas[i] = lum
            hist[lum]++
        }
        val lowCut = percentileFromHist(hist, pixels.size, 0.02f)
        val highCut = max(lowCut + 40, percentileFromHist(hist, pixels.size, 0.72f))
        val span = (highCut - lowCut).coerceAtLeast(1)
        val noiseCut = highCut - max(10, (span * 0.08f).roundToInt())
        val activeSpan = (noiseCut - lowCut).coerceAtLeast(1)

        val outPixels = IntArray(outW * outH) { Color.WHITE }
        for (y in 0 until scaledH) {
            val srcOff = y * scaledW
            val dstOff = (y + pad) * outW + pad
            for (x in 0 until scaledW) {
                val lum = lumas[srcOff + x]
                val gray = if (lum >= noiseCut) {
                    255
                } else {
                    val tNorm = ((lum - lowCut).toDouble() / activeSpan.toDouble()).coerceIn(0.0, 1.0)
                    (tNorm * tNorm * 255.0).roundToInt().coerceIn(0, 255)
                }
                outPixels[dstOff + x] = Color.rgb(gray, gray, gray)
            }
        }
        out.setPixels(outPixels, 0, outW, 0, 0, outW, outH)
        return out
    }

    private fun isDarkBorderRow(bitmap: Bitmap, xStart: Int, xEnd: Int, y: Int): Boolean {
        val len = (xEnd - xStart).coerceAtLeast(1)
        var dark = 0
        for (x in xStart until xEnd) {
            val p = bitmap.getPixel(x, y)
            val lum = (((p ushr 16) and 0xFF) * 77 + ((p ushr 8) and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8
            if (lum < 145) dark++
        }
        return dark.toFloat() / len.toFloat() >= 0.65f
    }

    private fun isDarkBorderCol(bitmap: Bitmap, x: Int, yStart: Int, yEnd: Int): Boolean {
        val len = (yEnd - yStart).coerceAtLeast(1)
        var dark = 0
        for (y in yStart until yEnd) {
            val p = bitmap.getPixel(x, y)
            val lum = (((p ushr 16) and 0xFF) * 77 + ((p ushr 8) and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8
            if (lum < 145) dark++
        }
        return dark.toFloat() / len.toFloat() >= 0.65f
    }

    /**
     * Detects vivid non-white/non-gray highlight color inside a cell (e.g. yellow, cyan, orange)
     * from the original color bitmap. Returns null for standard white/neutral cells.
     */
    fun extractCellHighlightColorHex(
        colorBitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): String? {
        val padX = max(3, (right - left) / 8)
        val padY = max(2, (bottom - top) / 6)
        val l = (left + padX).coerceIn(0, colorBitmap.width - 1)
        val r = (right - padX).coerceIn(l + 1, colorBitmap.width)
        val t = (top + padY).coerceIn(0, colorBitmap.height - 1)
        val b = (bottom - padY).coerceIn(t + 1, colorBitmap.height)

        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var coloredCount = 0
        val hsv = FloatArray(3)

        for (y in t until b) {
            for (x in l until r) {
                val px = colorBitmap.getPixel(x, y)
                Color.colorToHSV(px, hsv)
                // Ignore dark text ink (v < 0.45) and white/gray paper (s < 0.25)
                if (hsv[1] >= 0.28f && hsv[2] >= 0.55f) {
                    rSum += Color.red(px)
                    gSum += Color.green(px)
                    bSum += Color.blue(px)
                    coloredCount++
                }
            }
        }

        val total = (r - l) * (b - t)
        if (total == 0 || coloredCount.toFloat() / total.toFloat() < 0.22f) {
            return null
        }
        val avgR = (rSum / coloredCount).toInt().coerceIn(0, 255)
        val avgG = (gSum / coloredCount).toInt().coerceIn(0, 255)
        val avgB = (bSum / coloredCount).toInt().coerceIn(0, 255)
        return String.format("#%02X%02X%02X", avgR, avgG, avgB)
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
}
