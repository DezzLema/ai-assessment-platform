package ru.ritg.assessmentritg.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

class MaterialStorage(private val context: Context) {

    suspend fun save(subjectId: Int, uri: Uri): Result<MaterialEntity> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            var displayName = "file"
            var declaredSize = -1L

            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0) {
                        displayName = cursor.getString(nameIndex) ?: displayName
                    }
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        declaredSize = cursor.getLong(sizeIndex)
                    }
                }
            }

            if (declaredSize > MAX_FILE_SIZE_BYTES) {
                return@withContext Result.failure(
                    IllegalArgumentException("Файл больше ${MAX_FILE_SIZE_BYTES / (1024 * 1024)} МБ")
                )
            }

            val safeName = sanitizeFileName(displayName)
            val storedFileName = "${UUID.randomUUID()}_$safeName"
            val directory = File(context.filesDir, "materials/$subjectId").apply { mkdirs() }
            val target = File(directory, storedFileName)

            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(IOException("Не удалось прочитать выбранный файл"))

            if (target.length() > MAX_FILE_SIZE_BYTES) {
                target.delete()
                return@withContext Result.failure(
                    IllegalArgumentException("Файл больше ${MAX_FILE_SIZE_BYTES / (1024 * 1024)} МБ")
                )
            }

            val mimeType = resolver.getType(uri)
                ?.takeIf { it.isNotBlank() }
                ?: guessMimeType(displayName)

            Result.success(
                MaterialEntity(
                    subjectId = subjectId,
                    originalName = displayName,
                    mimeType = mimeType,
                    sizeBytes = target.length(),
                    storedFileName = storedFileName
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun fileFor(material: MaterialEntity): File =
        File(context.filesDir, "materials/${material.subjectId}/${material.storedFileName}")

    /** Новый файл под материал, скачанный с сервера (уникальное имя в каталоге аттестации). */
    fun newFileFor(subjectId: Int, originalName: String): File {
        val safeName = sanitizeFileName(originalName)
        val directory = File(context.filesDir, "materials/$subjectId").apply { mkdirs() }
        return File(directory, "${UUID.randomUUID()}_$safeName")
    }

    fun delete(material: MaterialEntity) {
        fileFor(material).delete()
    }

    fun deleteAll(subjectId: Int) {
        File(context.filesDir, "materials/$subjectId").deleteRecursively()
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim()
            .ifBlank { "file" }
        return if (cleaned.length <= 80) cleaned else cleaned.takeLast(80)
    }

    private fun guessMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    companion object {
        const val MAX_FILE_SIZE_BYTES = 20L * 1024 * 1024
    }
}
