package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert

/** Модели, выбранные модели и промпты. Журнал вызовов лежит в ai_runs. */
@Dao
interface AiDao {

    // Добавляет модель, если кода ещё нет.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertModel(model: AiModelEntity)

    // Вставляет или обновляет модель.
    @Upsert
    suspend fun upsertModel(model: AiModelEntity)

    // Модель по коду.
    @Query("SELECT * FROM ai_models WHERE code = :code LIMIT 1")
    suspend fun modelByCode(code: String): AiModelEntity?

    // Модель по id.
    @Query("SELECT * FROM ai_models WHERE id = :id LIMIT 1")
    suspend fun modelById(id: String): AiModelEntity?

    // Активные модели по названию.
    @Query("SELECT * FROM ai_models WHERE isActive = 1 ORDER BY displayName")
    suspend fun activeModels(): List<AiModelEntity>

    // Выключает модель, которой больше нет в ответе сервера.
    @Query("UPDATE ai_models SET isActive = 0, updatedAt = :at WHERE code = :code")
    suspend fun deactivateModel(code: String, at: Long)

    // Сколько моделей сохранено.
    @Query("SELECT COUNT(*) FROM ai_models")
    suspend fun countModels(): Int

    // Сохраняет выбор модели под задачу.
    @Insert
    suspend fun insertSetting(setting: AiModelSettingEntity)

    // Вставляет или обновляет выбор модели.
    @Upsert
    suspend fun upsertSetting(setting: AiModelSettingEntity)

    // Обновляет выбор модели.
    @Update
    suspend fun updateSetting(setting: AiModelSettingEntity)

    // Активный выбор модели под задачу.
    @Query("SELECT * FROM ai_model_settings WHERE purpose = :purpose AND isActive = 1 LIMIT 1")
    suspend fun activeSetting(purpose: AiPurpose): AiModelSettingEntity?

    // Выключает прежний выбор под задачу.
    @Query("UPDATE ai_model_settings SET isActive = 0, updatedAt = :at WHERE purpose = :purpose")
    suspend fun deactivateSettings(purpose: AiPurpose, at: Long)

    // Код активной модели под задачу.
    @Query(
        """
        SELECT m.code FROM ai_model_settings s
        JOIN ai_models m ON m.id = s.modelId
        WHERE s.purpose = :purpose AND s.isActive = 1 AND m.isActive = 1
        LIMIT 1
        """
    )
    suspend fun activeModelCode(purpose: AiPurpose): String?

    // Тот же код модели, но потоком для экрана настроек.
    @Query(
        """
        SELECT m.code FROM ai_model_settings s
        JOIN ai_models m ON m.id = s.modelId
        WHERE s.purpose = :purpose AND s.isActive = 1 AND m.isActive = 1
        LIMIT 1
        """
    )
    fun observeActiveModelCode(purpose: AiPurpose): kotlinx.coroutines.flow.Flow<String?>

    // Сколько выборов сохранено.
    @Query("SELECT COUNT(*) FROM ai_model_settings")
    suspend fun countSettings(): Int

    // Добавляет шаблон промпта.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTemplate(template: PromptTemplateEntity)

    // Добавляет версию промпта, старые не меняются.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertVersion(version: PromptVersionEntity)

    // Вставляет или обновляет версию промпта.
    @Upsert
    suspend fun upsertVersion(version: PromptVersionEntity)

    // Выключает прежние версии шаблона.
    @Query("UPDATE prompt_versions SET isActive = 0 WHERE promptTemplateId = :templateId AND isActive = 1")
    suspend fun deactivateVersions(templateId: String)

    // Шаблон по коду.
    @Query("SELECT * FROM prompt_templates WHERE code = :code LIMIT 1")
    suspend fun templateByCode(code: String): PromptTemplateEntity?

    // Все шаблоны по коду.
    @Query("SELECT * FROM prompt_templates ORDER BY code")
    suspend fun templates(): List<PromptTemplateEntity>

    // Активная версия шаблона.
    @Query(
        """
        SELECT * FROM prompt_versions
        WHERE promptTemplateId = :templateId AND isActive = 1
        ORDER BY version DESC
        LIMIT 1
        """
    )
    suspend fun activeVersion(templateId: String): PromptVersionEntity?

    // Активная версия по коду шаблона.
    @Query(
        """
        SELECT v.* FROM prompt_versions v
        JOIN prompt_templates t ON t.id = v.promptTemplateId
        WHERE t.code = :templateCode AND v.isActive = 1
        ORDER BY v.version DESC
        LIMIT 1
        """
    )
    suspend fun activeVersionByCode(templateCode: String): PromptVersionEntity?

    // Сколько шаблонов.
    @Query("SELECT COUNT(*) FROM prompt_templates")
    suspend fun countTemplates(): Int

    // Записывает вызов модели.
    @Insert
    suspend fun insertRun(run: AiRunEntity)

    // Обновляет запись вызова.
    @Update
    suspend fun updateRun(run: AiRunEntity)

    // Закрывает вызов статусом, ответом и временем.
    @Query(
        """
        UPDATE ai_runs
        SET status = :status,
            responsePayload = :responsePayload,
            latencyMs = :latencyMs,
            errorMessage = :errorMessage,
            updatedAt = :now
        WHERE id = :id
        """
    )
    suspend fun markRun(
        id: String,
        status: AiRunStatus,
        responsePayload: String?,
        latencyMs: Int?,
        errorMessage: String?,
        now: Long
    )

    // Вызовы модели по попытке.
    @Query("SELECT * FROM ai_runs WHERE attemptId = :attemptId ORDER BY createdAt")
    suspend fun runsForAttempt(attemptId: String): List<AiRunEntity>

    // Сколько вызовов записано.
    @Query("SELECT COUNT(*) FROM ai_runs")
    suspend fun countRuns(): Int

    // Удаляет вызовы попытки.
    @Query("DELETE FROM ai_runs WHERE attemptId = :attemptId")
    suspend fun deleteRunsForAttempt(attemptId: String)
}
