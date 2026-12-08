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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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

        // Estimate skew on downscaled grayscale copy
        val skew = estimateSkewAngle(cropped)
        val deskewed = if (abs(skew) >= 0.35f) {
            val mat = Matrix().apply { postRotate(-skew, cropped.width / 2f, cropped.height / 2f) }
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
     * Estimates small tilt angle (-4.5°..+4.5°) by maximizing variance of horizontal projection profile.
     */
    private fun estimateSkewAngle(bitmap: Bitmap): Float {
        val targetW = min(640, bitmap.width)
        val scale = targetW.toFloat() / bitmap.width.toFloat()
        val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(64)
        val small = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        val luma = extractLuma(small)
        small.recycle()

        val dark = BooleanArray(luma.size) { luma[it] < 150 }
        var bestAngle = 0f
        var bestScore = -1.0

        val cx = targetW / 2f
        val cy = targetH / 2f

        var angle = -4.5f
        while (angle <= 4.5f) {
            val rad = Math.toRadians(angle.toDouble())
            val sinA = sin(rad).toFloat()
            val cosA = cos(rad).toFloat()
            val proj = IntArray(targetH)

            for (y in 0 until targetH step 2) {
                val dy = y - cy
                for (x in 0 until targetW step 2) {
                    if (dark[y * targetW + x]) {
                        val ny = ((x - cx) * sinA + dy * cosA + cy).roundToInt()
                        if (ny in 0 until targetH) proj[ny]++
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
        val minDiff = max(12, w / 65)
        val maxReasonableDiff = w / 6

        if ((leftDiff in minDiff..maxReasonableDiff) || (rightDiff in minDiff..maxReasonableDiff)) {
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
     * Crops a cell cleanly inside its grid borders, upscales small text to ~44px cap height,
     * enhances local contrast, and adds white quiet padding for accurate Tesseract LSTM recognition.
     */
    fun prepareCellCropForOcr(
        source: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        insetPx: Int = 2,
        rotateDegrees: Float = 0f,
        targetHeightPx: Int = 96
    ): Bitmap {
        val l = (left + insetPx).coerceIn(0, source.width - 2)
        val t = (top + insetPx).coerceIn(0, source.height - 2)
        val r = (right - insetPx).coerceIn(l + 2, source.width)
        val b = (bottom - insetPx).coerceIn(t + 2, source.height)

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

        // Contrast-normalized grayscale + subtle quiet margin
        val pad = 16
        val out = Bitmap.createBitmap(scaledW + pad * 2, scaledH + pad * 2, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(scaledW * scaledH)
        scaled.getPixels(pixels, 0, scaledW, 0, 0, scaledW, scaledH)
        scaled.recycle()

        // Find background brightness (90th percentile luma) and foreground dark level (5th percentile)
        val hist = IntArray(256)
        val lumas = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val lum = (((p ushr 16) and 0xFF) * 77 + ((p ushr 8) and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8
            lumas[i] = lum
            hist[lum]++
        }
        val lowCut = percentileFromHist(hist, pixels.size, 0.03f)
        val highCut = max(lowCut + 40, percentileFromHist(hist, pixels.size, 0.85f))
        val span = (highCut - lowCut).coerceAtLeast(1)

        val outPixels = IntArray((scaledW + pad * 2) * (scaledH + pad * 2)) { Color.WHITE }
        val outW = scaledW + pad * 2
        for (y in 0 until scaledH) {
            val srcOff = y * scaledW
            val dstOff = (y + pad) * outW + pad
            for (x in 0 until scaledW) {
                val stretched = (((lumas[srcOff + x] - lowCut) * 255) / span).coerceIn(0, 255)
                outPixels[dstOff + x] = Color.rgb(stretched, stretched, stretched)
            }
        }
        out.setPixels(outPixels, 0, outW, 0, 0, outW, scaledH + pad * 2)
        return out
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
