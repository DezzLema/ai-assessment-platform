package ru.ritg.assessmentritg.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import ru.ritg.assessmentritg.data.local.MaterialEntity
import java.io.File
import java.util.Locale

/** Читаемый размер файла: 512 Б, 1.2 КБ, 3.4 МБ. */
fun formatFileSize(bytes: Long): String = when {
    bytes <= 0L -> "—"
    bytes < 1024L -> "$bytes Б"
    bytes < 1024L * 1024L -> String.format(Locale.getDefault(), "%.1f КБ", bytes / 1024.0)
    else -> String.format(Locale.getDefault(), "%.1f МБ", bytes / (1024.0 * 1024.0))
}

/** Короткий тип файла для списка: PDF, DOCX, PPTX и т.п. */
fun materialTypeLabel(mimeType: String, fileName: String): String {
    val extension = fileName.substringAfterLast('.', "").uppercase(Locale.getDefault())
    return when {
        mimeType == "application/pdf" -> "PDF"
        mimeType == "application/msword" -> "DOC"
        mimeType.contains("wordprocessingml") -> "DOCX"
        mimeType == "application/vnd.ms-powerpoint" -> "PPT"
        mimeType.contains("presentationml") -> "PPTX"
        mimeType == "text/plain" -> "TXT"
        extension.isNotBlank() -> extension
        else -> "FILE"
    }
}

/** Открывает прикреплённый файл во внешнем приложении через FileProvider. */
fun openMaterial(context: Context, material: MaterialEntity) {
    val file = File(
        context.filesDir,
        "materials/${material.subjectId}/${material.storedFileName}"
    )
    if (!file.exists()) {
        Toast.makeText(context, "Файл не найден на устройстве", Toast.LENGTH_SHORT).show()
        return
    }

    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, material.mimeType.ifBlank { "application/octet-stream" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    try {
        context.startActivity(Intent.createChooser(intent, "Открыть файл"))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Нет приложения для открытия этого файла", Toast.LENGTH_LONG).show()
    }
}
