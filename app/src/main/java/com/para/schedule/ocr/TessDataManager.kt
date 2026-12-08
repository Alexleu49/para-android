package com.para.schedule.ocr

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Ensures bundled Tesseract LSTM models (rus, eng, kir) are copied from APK assets
 * into internal app storage so OCR runs 100% offline.
 */
class TessDataManager(private val context: Context) {

    private val requiredModels = listOf("rus.traineddata", "eng.traineddata")
    private val optionalModels = listOf("kir.traineddata")

    suspend fun ensureTessDataReady(): File = withContext(Dispatchers.IO) {
        val tessDir = File(context.filesDir, "tessdata")
        if (!tessDir.exists()) {
            tessDir.mkdirs()
        }

        val assetFiles = context.assets.list("tessdata")?.toSet() ?: emptySet()
        for (model in requiredModels + optionalModels) {
            if (!assetFiles.contains(model)) continue
            val target = File(tessDir, model)
            if (!target.exists() || target.length() < 100_000L) {
                copyAssetToFile("tessdata/$model", target)
            }
        }
        context.filesDir
    }

    fun hasKyrgyzModel(): Boolean {
        val f = File(File(context.filesDir, "tessdata"), "kir.traineddata")
        return f.exists() && f.length() > 100_000L
    }

    private fun copyAssetToFile(assetPath: String, dest: File) {
        val temp = File(dest.parentFile, "${dest.name}.tmp")
        context.assets.open(assetPath).use { input ->
            FileOutputStream(temp).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        }
        if (dest.exists()) dest.delete()
        temp.renameTo(dest)
    }
}
