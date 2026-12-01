package ru.ritg.assessmentvt.data.ai.ollama

import ru.ritg.assessmentvt.data.model.QuestionPoint
import java.util.Locale

/**
 * Чистые функции обработки материала и проверки качества вопросов —
 * перенос pipeline.py без обращений к модели, чтобы их можно было покрыть тестами.
 */
object TextPipeline {

    const val CHUNK_MAX_CHARS = 1800
    const val MIN_CHUNK_CHARS = 250

    private const val MIN_QUOTE_CHARS = 12
    private const val MAX_QUESTION_CHARS = 160

    fun splitChunks(text: String): List<String> {
        val chunks = mutableListOf<String>()
        var current = ""

        fun flush() {
            if (current.isNotBlank()) {
                chunks.add(current.trim())
                current = ""
            }
        }

        fun append(piece: String) {
            val trimmed = piece.trim()
            if (trimmed.isEmpty()) return
            if (current.isNotEmpty() && current.length + trimmed.length + 2 > CHUNK_MAX_CHARS) {
                flush()
            }
            current = if (current.isEmpty()) trimmed else "$current\n\n$trimmed"
        }

        text.replace("\r\n", "\n")
            .split(Regex("\\n\\s*\\n"))
            .forEach { block ->
                val trimmed = block.trim()
                when {
                    trimmed.isEmpty() -> Unit
                    trimmed.length <= CHUNK_MAX_CHARS -> append(trimmed)
                    else -> packLongBlock(trimmed, ::append)
                }
            }
        flush()

        if (chunks.size > 1 && chunks.last().length < MIN_CHUNK_CHARS) {
            val tail = chunks.removeAt(chunks.lastIndex)
            chunks[chunks.lastIndex] = chunks.last() + "\n\n" + tail
        }
        return chunks
    }

    /**
     * Делит слишком длинный абзац на куски не больше CHUNK_MAX_CHARS:
     * сначала по предложениям, без пунктуации — по строкам и жёстко по длине.
     * Нужно для PDF, где текст часто идёт без пустых строк между абзацами.
     */
    private fun packLongBlock(block: String, emit: (String) -> Unit) {
        var current = StringBuilder()

        splitSentences(block).forEach { piece ->
            val sentence = piece.trim()
            if (sentence.isEmpty()) return@forEach

            if (sentence.length > CHUNK_MAX_CHARS) {
                if (current.isNotEmpty()) {
                    emit(current.toString())
                    current = StringBuilder()
                }
                sentence.chunked(CHUNK_MAX_CHARS).forEach { emit(it) }
                return@forEach
            }

            if (current.isNotEmpty() && current.length + sentence.length + 1 > CHUNK_MAX_CHARS) {
                emit(current.toString())
                current = StringBuilder()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
        }
        if (current.isNotEmpty()) emit(current.toString())
    }

    private fun splitSentences(text: String): List<String> =
        Regex("[^.!?…\\n]+[.!?…]?|[^\\n]+")
            .findAll(text)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() }
            .toList()

    fun isMeaningful(chunk: String): Boolean {
        if (chunk.length < MIN_CHUNK_CHARS) return false
        val sentences = Regex("[.!?…](\\s|$)").findAll(chunk).count()
        return sentences >= 2
    }

    fun pickChunks(chunks: List<String>, count: Int): List<String> {
        val meaningful = chunks.filter { isMeaningful(it) }
        if (meaningful.isEmpty() || count <= 0) return emptyList()
        val take = minOf(count, meaningful.size)
        return (0 until take)
            .map { index -> meaningful[index * meaningful.size / take] }
            .distinct()
    }

    fun quoteIn(source: String, quote: String, minLen: Int = MIN_QUOTE_CHARS): Boolean {
        val cleaned = normalize(quote).trim { it in " .,;:!?\"'«»" }
        return cleaned.length >= minLen && normalize(source).contains(cleaned)
    }

    fun isStatement(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 15 || trimmed.endsWith("?")) return false
        if (QUESTION_START.containsMatchIn(trimmed)) return false
        return !(TOPIC_START.containsMatchIn(trimmed) && !VERB_HINT.containsMatchIn(trimmed))
    }

    fun isAcceptableQuestion(question: String): Boolean =
        question.isNotEmpty() &&
            question.length <= MAX_QUESTION_CHARS &&
            !META_QUESTION.containsMatchIn(question) &&
            !MULTI_PART.containsMatchIn(question)

    fun isMetaQuestion(question: String): Boolean = META_QUESTION.containsMatchIn(question)

    fun evidenceIn(answer: String, evidence: String, share: Double = 0.8): Boolean {
        val evidenceStems = stems(evidence)
        if (evidenceStems.isEmpty()) return false
        val answerStems = stems(answer).toSet()
        val matched = evidenceStems.count { it in answerStems }
        return matched.toDouble() / evidenceStems.size >= share
    }

    fun isRefusal(answer: String): Boolean {
        val cleaned = normalize(answer).trim { it in " .,!?-" }
        return cleaned in NO_ANSWER
    }

    fun normalize(text: String): String = text.lowercase(Locale.ROOT)
        .replace('ё', 'е')
        .replace(Regex("[«»“”„]"), "\"")
        .replace(Regex("[—–]"), "-")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun stems(text: String): List<String> =
        Regex("[a-zа-я0-9]+").findAll(normalize(text))
            .map { it.value }
            .filter { it.length > 2 }
            .map { word -> if (word.length <= 5) word.take(3) else word.take(5) }
            .toList()

    private val NO_ANSWER = setOf(
        "не знаю",
        "не помню",
        "затрудняюсь",
        "затрудняюсь ответить",
        "пропустить",
        "пас"
    )

    // Android не поддерживает (?U), поэтому границу слова задаём явной проверкой,
    // что следом не идёт ещё одна буква: \b в Java не считает кириллицу словом.
    private val QUESTION_START = Regex(
        "^(какие|какое|какой|какая|как|что|почему|зачем|где|когда|чем)(?![а-яёa-z])",
        RegexOption.IGNORE_CASE
    )

    private val TOPIC_START = Regex(
        "^(определение|список|перечень|описание|условие|характеристик|период|требования к|современные|" +
            "факторы|последствия|сценарии|главная цель|основная цель|цель|обоснование|причины)(?![а-яёa-z])",
        RegexOption.IGNORE_CASE
    )

    private val VERB_HINT = Regex(
        "(включа|являет|должн|може|позвол|привод|означа|состо|использ|заключа|помога|нужн|" +
            "выполня|проверя|обеспечива|предназнач)|\\s[—-]\\s",
        RegexOption.IGNORE_CASE
    )

    private val META_QUESTION = Regex(
        "в данной главе|в этой главе|в этом разделе|в книге|в тексте|в материале|в примере|" +
            "на рисунке|на схеме|в таблице|согласно (тексту|материалу)|рецензент|издательств|благодар",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_PART = Regex(
        "(,| и) (как|какие|какой|какова|каков|почему|в чем|в каких|чем|что|для чего|зачем|когда|каким)(?![а-яёa-z])",
        RegexOption.IGNORE_CASE
    )
}
