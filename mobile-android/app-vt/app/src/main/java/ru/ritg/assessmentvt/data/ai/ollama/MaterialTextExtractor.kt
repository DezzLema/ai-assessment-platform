package ru.ritg.assessmentvt.data.ai.ollama

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

/**
 * Извлекает текст из прикреплённого материала — аналог loader.py на устройстве.
 * Поддержаны PDF, DOCX, PPTX, TXT и Markdown; старый формат .doc не читается.
 */
class MaterialTextExtractor {

    suspend fun extract(file: File, mimeType: String, fileName: String): String? =
        withContext(Dispatchers.IO) {
            if (!file.exists() || file.length() == 0L) return@withContext null
            val extension = fileName.substringAfterLast('.', "").lowercase()
            when {
                extension in TEXT_EXTENSIONS || mimeType.startsWith("text/") -> runCatching {
                    file.readText()
                }.getOrNull()

                extension == "pdf" || mimeType == "application/pdf" -> extractPdf(file)

                extension == "docx" -> extractOfficeXml(file, "word/document.xml", "w:p", "w:t")

                extension == "pptx" -> extractPptx(file)

                else -> null
            }
        }

    private fun extractPdf(file: File): String? = runCatching {
        PDDocument.load(file).use { document ->
            if (document.isEncrypted) return@runCatching null
            PDFTextStripper().getText(document)
        }
    }.getOrNull()

    private fun extractOfficeXml(
        file: File,
        entry: String,
        paragraphTag: String,
        textTag: String
    ): String? = runCatching {
        ZipFile(file).use { zip ->
            val xml = zip.getEntry(entry) ?: return@runCatching null
            zip.getInputStream(xml).bufferedReader().use { it.readText() }
                .let { textFromXml(it, paragraphTag, textTag) }
        }
    }.getOrNull()

    private fun extractPptx(file: File): String? = runCatching {
        ZipFile(file).use { zip ->
            zip.entries().asSequence()
                .filter { it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
                .sortedBy { it.name }
                .map { entry ->
                    zip.getInputStream(entry).bufferedReader().use { it.readText() }
                        .let { textFromXml(it, "a:p", "a:t") }
                }
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
        }
    }.getOrNull()

    private fun textFromXml(xml: String, paragraphTag: String, textTag: String): String =
        xml.split("</$paragraphTag>")
            .map { block ->
                Regex("<$textTag(?:\\s[^>]*)?>(.*?)</$textTag>", RegexOption.DOT_MATCHES_ALL)
                    .findAll(block)
                    .map { unescape(it.groupValues[1]) }
                    .joinToString(" ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

    private fun unescape(value: String): String = value
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")

    private companion object {
        val TEXT_EXTENSIONS = setOf("txt", "md", "markdown", "csv")
    }
}
