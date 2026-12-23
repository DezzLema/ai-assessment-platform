package ru.ritg.assessmentritg.data.local

import java.util.UUID

/** Новый идентификатор строки. В БД все ID — UUID (строкой), см. docs/database-schema.md §1. */
fun newId(): String = UUID.randomUUID().toString()

/** Текущее время в UTC, миллисекунды от эпохи. Все даты в БД — UTC. */
fun nowMillis(): Long = System.currentTimeMillis()

/**
 * Значения enum-ов из docs/database-schema.md §3.
 *
 * В PostgreSQL на сервере они хранятся как `varchar + CHECK`, здесь — как Kotlin enum
 * и TypeConverter: недопустимое значение нельзя ни записать, ни прочитать.
 * [wire] — то же строковое значение, что и в API, поэтому БД можно выгружать на сервер.
 */
enum class UserRole(val wire: String, val label: String) {
    STUDENT("student", "Сотрудник"),
    TEACHER("teacher", "Преподаватель"),
    ADMIN("admin", "Администратор");

    companion object {
        fun fromWire(value: String): UserRole =
            entries.firstOrNull { it.wire == value } ?: STUDENT

        /** Значение, которое писали прошлые версии приложения («STUDENT»/«TEACHER»/«ADMIN»). */
        fun fromLegacy(value: String): UserRole = when (value.trim().uppercase()) {
            "ADMIN" -> ADMIN
            "TEACHER", "STAFF" -> TEACHER
            else -> STUDENT
        }
    }
}

enum class UserStatus(val wire: String) {
    ACTIVE("active"),
    BLOCKED("blocked");

    companion object {
        fun fromWire(value: String): UserStatus =
            entries.firstOrNull { it.wire == value } ?: ACTIVE
    }
}

enum class AssessmentType(val wire: String, val label: String) {
    EXAM("exam", "Экзамен"),
    TEST("test", "Тест"),
    ATTESTATION("attestation", "Аттестация");

    companion object {
        fun fromWire(value: String): AssessmentType =
            entries.firstOrNull { it.wire == value } ?: TEST
    }
}

enum class AssessmentStatus(val wire: String) {
    DRAFT("draft"),
    PUBLISHED("published"),
    ARCHIVED("archived");

    companion object {
        fun fromWire(value: String): AssessmentStatus =
            entries.firstOrNull { it.wire == value } ?: DRAFT
    }
}

enum class QuestionType(val wire: String) {
    OPEN("open"),
    SINGLE_CHOICE("single_choice"),
    MULTIPLE_CHOICE("multiple_choice");

    companion object {
        fun fromWire(value: String): QuestionType =
            entries.firstOrNull { it.wire == value } ?: OPEN
    }
}

enum class QuestionStatus(val wire: String) {
    ACTIVE("active"),
    ARCHIVED("archived");

    companion object {
        fun fromWire(value: String): QuestionStatus =
            entries.firstOrNull { it.wire == value } ?: ACTIVE
    }
}

enum class MaterialStatus(val wire: String) {
    UPLOADED("uploaded"),
    EXTRACTING("extracting"),
    READY("ready"),
    FAILED("failed");

    companion object {
        fun fromWire(value: String): MaterialStatus =
            entries.firstOrNull { it.wire == value } ?: UPLOADED
    }
}

enum class ChunkStatus(val wire: String) {
    PENDING("pending"),
    READY("ready"),
    SKIPPED("skipped"),
    FAILED("failed");

    companion object {
        fun fromWire(value: String): ChunkStatus =
            entries.firstOrNull { it.wire == value } ?: PENDING
    }
}

enum class AttemptStatus(val wire: String) {
    IN_PROGRESS("in_progress"),
    SUBMITTED("submitted"),
    GRADING("grading"),
    GRADED("graded"),
    EXPIRED("expired"),
    ABANDONED("abandoned");

    companion object {
        fun fromWire(value: String): AttemptStatus =
            entries.firstOrNull { it.wire == value } ?: IN_PROGRESS
    }
}

enum class AnswerStatus(val wire: String) {
    NOT_ANSWERED("not_answered"),
    DRAFT("draft"),
    SUBMITTED("submitted"),
    SKIPPED("skipped");

    companion object {
        fun fromWire(value: String): AnswerStatus =
            entries.firstOrNull { it.wire == value } ?: NOT_ANSWERED
    }
}

enum class AnswerFormat(val wire: String) {
    TEXT("text"),
    VOICE("voice");

    companion object {
        fun fromWire(value: String): AnswerFormat =
            entries.firstOrNull { it.wire == value } ?: TEXT
    }
}

enum class AttemptEventType(val wire: String) {
    STARTED("started"),
    QUESTION_VIEWED("question_viewed"),
    ANSWER_SAVED("answer_saved"),
    ANSWER_UPDATED("answer_updated"),
    SKIPPED("skipped"),
    NAVIGATED("navigated"),
    SUBMITTED("submitted"),
    EXPIRED("expired"),
    GRADED("graded");

    companion object {
        fun fromWire(value: String): AttemptEventType =
            entries.firstOrNull { it.wire == value } ?: NAVIGATED
    }
}

enum class EvaluationType(val wire: String) {
    AI("ai"),
    TEACHER("teacher"),
    SYSTEM("system");

    companion object {
        fun fromWire(value: String): EvaluationType =
            entries.firstOrNull { it.wire == value } ?: AI
    }
}

enum class EvaluationStatus(val wire: String) {
    PENDING("pending"),
    COMPLETED("completed"),
    FAILED("failed"),
    NEEDS_REVIEW("needs_review");

    companion object {
        fun fromWire(value: String): EvaluationStatus =
            entries.firstOrNull { it.wire == value } ?: PENDING
    }
}

enum class PointStatus(val wire: String) {
    FULL("full"),
    PARTIAL("partial"),
    NONE("none");

    companion object {
        fun fromWire(value: String): PointStatus =
            entries.firstOrNull { it.wire == value } ?: NONE

        /** Вес пункта при расчёте балла: full — 1.0, partial — 0.5, none — 0.0 (§7.4). */
        fun weight(status: PointStatus): Double = when (status) {
            FULL -> 1.0
            PARTIAL -> 0.5
            NONE -> 0.0
        }
    }
}

enum class MessageRole(val wire: String) {
    USER("user"),
    ASSISTANT("assistant"),
    SYSTEM("system");

    companion object {
        fun fromWire(value: String): MessageRole =
            entries.firstOrNull { it.wire == value } ?: SYSTEM
    }
}

enum class MessageType(val wire: String) {
    QUESTION("question"),
    ANSWER("answer"),
    FEEDBACK("feedback"),
    SYSTEM("system");

    companion object {
        fun fromWire(value: String): MessageType =
            entries.firstOrNull { it.wire == value } ?: SYSTEM
    }
}

enum class ContentFormat(val wire: String) {
    TEXT("text"),
    MARKDOWN("markdown"),
    JSON("json");

    companion object {
        fun fromWire(value: String): ContentFormat =
            entries.firstOrNull { it.wire == value } ?: TEXT
    }
}

enum class VerificationPurpose(val wire: String) {
    EMAIL_VERIFY("email_verify"),
    PASSWORD_RESET("password_reset"),
    EMAIL_CHANGE("email_change");

    companion object {
        fun fromWire(value: String): VerificationPurpose =
            entries.firstOrNull { it.wire == value } ?: EMAIL_VERIFY
    }
}

enum class AiPurpose(val wire: String) {
    GENERATION("generation"),
    EVALUATION("evaluation"),
    OTHER("other");

    companion object {
        fun fromWire(value: String): AiPurpose =
            entries.firstOrNull { it.wire == value } ?: OTHER
    }
}

enum class AiRunStatus(val wire: String) {
    PENDING("pending"),
    SUCCEEDED("succeeded"),
    FAILED("failed");

    companion object {
        fun fromWire(value: String): AiRunStatus =
            entries.firstOrNull { it.wire == value } ?: PENDING
    }
}

enum class LegalDocumentType(val wire: String, val title: String) {
    PRIVACY_POLICY("privacy_policy", "Политика конфиденциальности"),
    TERMS("terms", "Пользовательское соглашение"),
    PERSONAL_DATA_CONSENT("personal_data_consent", "Согласие на обработку персональных данных");

    companion object {
        fun fromWire(value: String): LegalDocumentType =
            entries.firstOrNull { it.wire == value } ?: TERMS
    }
}

enum class DeletionRequestStatus(val wire: String) {
    PENDING("pending"),
    CANCELLED("cancelled"),
    COMPLETED("completed");

    companion object {
        fun fromWire(value: String): DeletionRequestStatus =
            entries.firstOrNull { it.wire == value } ?: PENDING
    }
}

enum class ClientPlatform(val wire: String) {
    ANDROID("android"),
    IOS("ios"),
    WEB("web");

    companion object {
        fun fromWire(value: String): ClientPlatform =
            entries.firstOrNull { it.wire == value } ?: ANDROID
    }
}
