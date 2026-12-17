package com.example.data

import android.content.Context
import android.graphics.Bitmap
import com.example.model.ForensicCaseRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

class ForensicArchiveStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val archiveDir: File
        get() = File(context.filesDir, "forensic_archive").apply { mkdirs() }

    private val indexFile: File
        get() = File(archiveDir, "cases_index.json")

    fun createOutputFile(id: String, isVideo: Boolean): File {
        val ext = if (isVideo) "mp4" else "png"
        return File(archiveDir, "enhanced_${id}.$ext")
    }

    fun saveThumbnail(id: String, bitmap: Bitmap): File {
        val thumbFile = File(archiveDir, "thumb_${id}.jpg")
        val maxDim = 480f
        val scale = (maxDim / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val thumb = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        FileOutputStream(thumbFile).use { out ->
            thumb.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        if (thumb !== bitmap) thumb.recycle()
        return thumbFile
    }

    fun saveEnhancedPng(id: String, bitmap: Bitmap): File {
        val outFile = createOutputFile(id, isVideo = false)
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return outFile
    }

    suspend fun loadRecords(): List<ForensicCaseRecord> = withContext(Dispatchers.IO) {
        if (!indexFile.exists()) return@withContext emptyList()
        runCatching {
            val raw = indexFile.readText()
            json.decodeFromString<List<ForensicCaseRecord>>(raw)
                .sortedByDescending { it.timestampEpochMs }
        }.getOrDefault(emptyList())
    }

    suspend fun appendRecord(record: ForensicCaseRecord) = withContext(Dispatchers.IO) {
        val current = loadRecords().toMutableList()
        current.removeAll { it.id == record.id }
        current.add(0, record)
        val trimmed = current.take(40)
        indexFile.writeText(json.encodeToString(trimmed))
    }

    suspend fun deleteRecord(id: String) = withContext(Dispatchers.IO) {
        val current = loadRecords().toMutableList()
        val target = current.firstOrNull { it.id == id }
        if (target != null) {
            runCatching { File(target.outputPath).delete() }
            runCatching { File(target.thumbnailPath).delete() }
            current.remove(target)
            indexFile.writeText(json.encodeToString(current))
        }
    }
}
