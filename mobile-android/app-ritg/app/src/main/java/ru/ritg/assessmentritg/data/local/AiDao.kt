package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert

/** Модели, выбранные модели и промпты — раздел 4.3. Журнал вызовов — ai_runs. */
@Dao
interface AiDao {

    // --- Модели ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertModel(model: AiModelEntity)

    @Upsert
    suspend fun upsertModel(model: AiModelEntity)

    @Query("SELECT * FROM ai_models WHERE code = :code LIMIT 1")
    suspend fun modelByCode(code: String): AiModelEntity?

    @Query("SELECT * FROM ai_models WHERE id = :id LIMIT 1")
    suspend fun modelById(id: String): AiModelEntity?

    @Query("SELECT * FROM ai_models WHERE isActive = 1 ORDER BY displayName")
    suspend fun activeModels(): List<AiModelEntity>

    /**
     * Выключает модель, которой больше нет в ответе сервера.
     * Нужно, чтобы установки с прежней локальной моделью не показывали её в списке.
     */
    @Query("UPDATE ai_models SET isActive = 0, updatedAt = :at WHERE code = :code")
    suspend fun deactivateModel(code: String, at: Long)

    @Query("SELECT COUNT(*) FROM ai_models")
    suspend fun countModels(): Int

    // --- Выбранная модель под задачу ---

    @Insert
    suspend fun insertSetting(setting: AiModelSettingEntity)

    @Upsert
    suspend fun upsertSetting(setting: AiModelSettingEntity)

    @Update
    suspend fun updateSetting(setting: AiModelSettingEntity)

    @Query("SELECT * FROM ai_model_settings WHERE purpose = :purpose AND isActive = 1 LIMIT 1")
    suspend fun activeSetting(purpose: AiPurpose): AiModelSettingEntity?

    @Query("UPDATE ai_model_settings SET isActive = 0, updatedAt = :at WHERE purpose = :purpose")
    suspend fun deactivateSettings(purpose: AiPurpose, at: Long)

    @Query(
        """
        SELECT m.code FROM ai_model_settings s
        JOIN ai_models m ON m.id = s.modelId
        WHERE s.purpose = :purpose AND s.isActive = 1 AND m.isActive = 1
        LIMIT 1
        """
    )
    suspend fun activeModelCode(purpose: AiPurpose): String?

    @Query(
        """
        SELECT m.code FROM ai_model_settings s
        JOIN ai_models m ON m.id = s.modelId
        WHERE s.purpose = :purpose AND s.isActive = 1 AND m.isActive = 1
        LIMIT 1
        """
    )
    fun observeActiveModelCode(purpose: AiPurpose): kotlinx.coroutines.flow.Flow<String?>

    @Query("SELECT COUNT(*) FROM ai_model_settings")
    suspend fun countSettings(): Int

    // --- Промпты ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTemplate(template: PromptTemplateEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertVersion(version: PromptVersionEntity)

    @Upsert
    suspend fun upsertVersion(version: PromptVersionEntity)

    @Query("UPDATE prompt_versions SET isActive = 0 WHERE promptTemplateId = :templateId AND isActive = 1")
    suspend fun deactivateVersions(templateId: String)

    @Query("SELECT * FROM prompt_templates WHERE code = :code LIMIT 1")
    suspend fun templateByCode(code: String): PromptTemplateEntity?

    @Query("SELECT * FROM prompt_templates ORDER BY code")
    suspend fun templates(): List<PromptTemplateEntity>

    @Query(
        """
        SELECT * FROM prompt_versions
        WHERE promptTemplateId = :templateId AND isActive = 1
        ORDER BY version DESC
        LIMIT 1
        """
    )
    suspend fun activeVersion(templateId: String): PromptVersionEntity?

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

    @Query("SELECT COUNT(*) FROM prompt_templates")
    suspend fun countTemplates(): Int

    // --- Журнал вызовов ---

    @Insert
    suspend fun insertRun(run: AiRunEntity)

    @Update
    suspend fun updateRun(run: AiRunEntity)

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

    @Query("SELECT * FROM ai_runs WHERE attemptId = :attemptId ORDER BY createdAt")
    suspend fun runsForAttempt(attemptId: String): List<AiRunEntity>

    @Query("SELECT COUNT(*) FROM ai_runs")
    suspend fun countRuns(): Int

    @Query("DELETE FROM ai_runs WHERE attemptId = :attemptId")
    suspend fun deleteRunsForAttempt(attemptId: String)
}
