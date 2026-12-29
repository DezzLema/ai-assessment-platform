package ru.ritg.assessmentvt.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

// Копирует выбранные админом файлы в приватное хранилище приложения.
// В БД попадает только storageKey (путь внутри filesDir), размер и SHA-256.
class MaterialStorage(private val context: Context) {

    // Копирует файл в filesDir и возвращает запись материала.
    suspend fun save(
        subjectId: String,
        uploadedBy: String?,
        uri: Uri
    ): Result<MaterialEntity> = withContext(Dispatchers.IO) {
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
            val storageKey = "materials/$subjectId/${UUID.randomUUID()}_$safeName"
            val target = File(context.filesDir, storageKey)
            target.parentFile?.mkdirs()

            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(IOException("Не удалось прочитать выбранный файл"))

            if (target.length() > MAX_FILE_SIZE_BYTES) {
                target.delete()
                return@withContext Result.failure(
                    IllegalArgumentException("Файл больше ${MAX_FILE_SIZE_BYTES / (1024 * 1024)} МБ")
                )
            }
            if (target.length() <= 0L) {
                target.delete()
                return@withContext Result.failure(IOException("Файл пустой"))
            }

            val mimeType = resolver.getType(uri)
                ?.takeIf { it.isNotBlank() }
                ?: guessMimeType(displayName)

            Result.success(
                MaterialEntity(
                    subjectId = subjectId,
                    uploadedBy = uploadedBy,
                    originalName = displayName,
                    storageDisk = "local",
                    storageKey = storageKey,
                    mimeType = mimeType,
                    sizeBytes = target.length(),
                    checksumSha256 = sha256(target),
                    status = MaterialStatus.READY
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun fileFor(material: MaterialEntity): File = File(context.filesDir, material.storageKey)

    // Корень приватного хранилища: из него получаем относительный ключ файла.
    val filesDir: File get() = context.filesDir

    // Файл под материал, скачанный с сервера: уникальное имя в каталоге предмета,
    // ключ строится так же, как при загрузке.
    fun newFileFor(subjectId: String, originalName: String): File {
        val safeName = sanitizeFileName(originalName)
        val target = File(context.filesDir, "materials/$subjectId/${UUID.randomUUID()}_$safeName")
        target.parentFile?.mkdirs()
        return target
    }

    // Удаляет файл материала с диска.
    fun delete(material: MaterialEntity) {
        fileFor(material).delete()
    }

    // Удаляет каталог материалов предмета (папка названа UUID предмета).
    fun deleteAll(subjectId: String) {
        File(context.filesDir, "materials/$subjectId").deleteRecursively()
    }

    // Считает SHA-256 файла, читая его кусками.
    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    // Оставляет в имени только безопасные символы и режет до 80 знаков.
    private fun sanitizeFileName(name: String): String {
        val cleaned = name
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim()
            .ifBlank { "file" }
        return if (cleaned.length <= 80) cleaned else cleaned.takeLast(80)
    }

    // Подбирает MIME по расширению, если система его не отдала.
    private fun guessMimeType(fileName: String): String =
        when (fileName.substringAfterLast('.', "").lowercase()) {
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
