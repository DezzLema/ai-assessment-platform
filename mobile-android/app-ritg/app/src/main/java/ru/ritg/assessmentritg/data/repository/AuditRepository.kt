package ru.ritg.assessmentritg.data.repository

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import ru.ritg.assessmentritg.data.local.AuditDao
import ru.ritg.assessmentritg.data.local.AuditLogEntity
import ru.ritg.assessmentritg.data.local.nowMillis

/**
 * Аудит действий администраторов и преподавателей (docs §8).
 *
 * Пишется на создание/удаление пользователей и предметов, смену ролей,
 * изменение тестов, вопросов, промптов и моделей, публикацию, ручную оценку.
 */
class AuditRepository(private val auditDao: AuditDao) {

    suspend fun log(
        actorId: String?,
        action: String,
        entityType: String? = null,
        entityId: String? = null,
        before: String? = null,
        after: String? = null
    ) {
        auditDao.insert(
            AuditLogEntity(
                actorId = actorId,
                action = action,
                entityType = entityType,
                entityId = entityId,
                beforeState = before,
                afterState = after
            )
        )
    }

    /** Небольшой JSON-снимок состояния объекта для аудита. */
    fun snapshot(vararg pairs: Pair<String, Any?>): String = buildJsonObject {
        pairs.forEach { (key, value) ->
            val primitive = when (value) {
                null -> JsonPrimitive(null as String?)
                is String -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                is Int -> JsonPrimitive(value)
                is Long -> JsonPrimitive(value)
                is Double -> JsonPrimitive(value)
                else -> JsonPrimitive(value.toString())
            }
            put(key, primitive)
        }
    }.toString()

    suspend fun recent(limit: Int = 200): List<AuditLogEntity> = auditDao.recent(limit)

    /** Retention: старые записи удаляются по расписанию (по умолчанию — год). */
    suspend fun purgeOlderThan(days: Int) {
        auditDao.deleteCreatedBefore(nowMillis() - days * 24L * 60L * 60L * 1000L)
    }

    companion object {
        const val ACTION_USER_CREATED = "user.created"
        const val ACTION_USER_DELETED = "user.deleted"
        const val ACTION_USER_RESTORED = "user.restored"
        const val ACTION_SUBJECT_CREATED = "subject.created"
        const val ACTION_SUBJECT_UPDATED = "subject.updated"
        const val ACTION_SUBJECT_DELETED = "subject.deleted"
        const val ACTION_QUESTION_CREATED = "question.created"
        const val ACTION_QUESTION_UPDATED = "question.updated"
        const val ACTION_QUESTION_DELETED = "question.deleted"
        const val ACTION_QUESTION_GENERATED = "question.generated"
        const val ACTION_MATERIAL_UPLOADED = "material.uploaded"
        const val ACTION_MATERIAL_DELETED = "material.deleted"
        const val ACTION_MODEL_UPDATED = "ai_model.updated"
        const val ACTION_ASSESSMENT_PUBLISHED = "assessment.published"
    }
}
