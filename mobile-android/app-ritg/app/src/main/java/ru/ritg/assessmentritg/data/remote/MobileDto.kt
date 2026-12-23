package ru.ritg.assessmentritg.data.remote

import kotlinx.serialization.Serializable

/**
 * DTO мобильного API. Имена совпадают с Laravel-ответами (camelCase),
 * ID — UUID-строки, даты — ISO-8601 UTC.
 */

@Serializable
data class UserDto(
    val id: String,
    val email: String = "",
    val fullName: String = "",
    val role: String = "student",
    val status: String = "active",
    val directionId: String? = null,
    val direction: DirectionDto? = null,
    val emailVerified: Boolean = false,
    val isProtected: Boolean = false,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val deletedAt: String? = null
)

@Serializable
data class DirectionDto(
    val id: String,
    val code: String? = null,
    val title: String = "",
    val sortOrder: Int = 0,
    val isActive: Boolean = true
)

@Serializable
data class QuestionPointDto(
    val position: Int = 0,
    val text: String = "",
    val quote: String? = null,
    val weight: Double = 1.0
)

@Serializable
data class QuestionDto(
    val id: String,
    val subjectId: String? = null,
    val text: String = "",
    val type: String = "open",
    val maxScore: Double = 1.0,
    val explanation: String? = null,
    val isGenerated: Boolean = false,
    val generationModelCode: String? = null,
    val promptCode: String? = null,
    val status: String = "active",
    val version: Int = 1,
    val points: List<QuestionPointDto> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null
)

@Serializable
data class SubjectDto(
    val id: String,
    val assessmentId: String? = null,
    val code: String? = null,
    val title: String = "",
    val description: String? = null,
    val isActive: Boolean = true,
    val status: String = "published",
    val maxAttempts: Int? = null,
    val availableFrom: String? = null,
    val availableUntil: String? = null,
    val durationMinutes: Int = 20,
    val questionsCount: Int = 10,
    val timezone: String = "Europe/Samara",
    val passingScore: Double = 60.0,
    val shuffleQuestions: Boolean = true,
    val showResultsImmediately: Boolean = true,
    val questionsTotal: Int = 0,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val questions: List<QuestionDto> = emptyList(),
    /** Все тесты предмета: админка показывает их списком. */
    val assessments: List<AssessmentDto> = emptyList()
)

@Serializable
data class AssessmentDto(
    val id: String,
    val subjectId: String? = null,
    val name: String = "",
    val description: String? = null,
    val isDefault: Boolean = false,
    val status: String = "draft",
    val availableFrom: String? = null,
    val availableUntil: String? = null,
    val durationMinutes: Int = 20,
    val questionsCount: Int = 10,
    val timezone: String = "Europe/Samara",
    val passingScore: Double = 60.0,
    val maxAttempts: Int? = null,
    val shuffleQuestions: Boolean = true,
    val showResultsImmediately: Boolean = true,
    val questionsTotal: Int = 0,
    val materialsTotal: Int = 0
)

@Serializable
data class MaterialDto(
    val id: String,
    val subjectId: String? = null,
    val originalName: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0,
    val checksumSha256: String = "",
    val status: String = "uploaded",
    val createdAt: String? = null,
    val downloadUrl: String? = null
)

@Serializable
data class AiModelDto(
    val id: String,
    val code: String,
    val provider: String = "",
    val modelKey: String = "",
    val displayName: String = "",
    val isActive: Boolean = true
)

@Serializable
data class AiSettingDto(
    val purpose: String,
    val modelCode: String,
    /** Может быть объектом или пустым массивом — сервер не гарантирует форму. */
    val parameters: kotlinx.serialization.json.JsonElement? = null
)

@Serializable
data class PromptDto(
    val code: String,
    val purpose: String = "evaluation",
    val title: String = "",
    val description: String? = null,
    val isActive: Boolean = true,
    val version: Int? = null,
    val body: String? = null,
    val variables: kotlinx.serialization.json.JsonElement? = null
)

@Serializable
data class AiPayloadDto(
    val models: List<AiModelDto> = emptyList(),
    val settings: List<AiSettingDto> = emptyList(),
    val prompts: List<PromptDto> = emptyList(),
    val hasApiKey: Boolean = false,
    val apiKeyHint: String? = null
)

@Serializable
data class BootstrapDto(
    val serverTime: String? = null,
    val user: UserDto,
    val directions: List<DirectionDto> = emptyList(),
    val subjects: List<SubjectDto> = emptyList(),
    val ai: AiPayloadDto? = null
)

@Serializable
data class AttemptMessageDto(
    val id: String? = null,
    val sequence: Int = 0,
    val role: String = "assistant",
    val messageType: String = "feedback",
    val questionId: String? = null,
    val content: String = "",
    val contentFormat: String = "text",
    val metadata: kotlinx.serialization.json.JsonObject? = null,
    val createdAt: String? = null
)

/** Вопрос внутри попытки: серверный балл и комментарий модели по этому ответу. */
@Serializable
data class AttemptQuestionDto(
    val position: Int = 0,
    val id: String? = null,
    val text: String = "",
    val maxScore: Double = 1.0,
    val status: String = "not_answered",
    val answer: String? = null,
    val score: Double? = null,
    val feedback: String? = null,
    /** Решение ИИ по каждому ключевому пункту: full/partial/none + цитата из ответа. */
    val pointResults: List<AttemptPointResultDto> = emptyList()
)

@Serializable
data class AttemptPointResultDto(
    val position: Int = 0,
    val text: String = "",
    val weight: Double = 1.0,
    val status: String = "none",
    val evidence: String? = null
)

@Serializable
data class AttemptDto(
    val id: String,
    val userId: String? = null,
    val userName: String? = null,
    val userEmail: String? = null,
    val subjectId: String? = null,
    val subjectTitle: String? = null,
    val attemptNumber: Int = 1,
    val status: String = "graded",
    val startedAt: String? = null,
    val expiresAt: String? = null,
    val submittedAt: String? = null,
    val finishedAt: String? = null,
    val durationSeconds: Int? = null,
    val earnedPoints: Double? = null,
    val maxPoints: Double? = null,
    val percent: Double? = null,
    val gradeCode: String? = null,
    val needsReview: Boolean = false,
    val source: String = "android",
    val result: kotlinx.serialization.json.JsonObject? = null,
    /** Сервер пересчитал ответы и вернул балл/комментарий по каждому вопросу. */
    val questions: List<AttemptQuestionDto> = emptyList(),
    val messages: List<AttemptMessageDto> = emptyList()
)

@Serializable
data class AuthDataDto(
    val token: String,
    val tokenType: String = "Bearer",
    val user: UserDto
)

@Serializable
data class AuthResponse(val data: AuthDataDto)

@Serializable
data class UserResponse(val data: UserDto)

@Serializable
data class UsersResponse(val data: List<UserDto> = emptyList())

@Serializable
data class SubjectResponse(val data: SubjectDto)

@Serializable
data class AssessmentResponse(val data: AssessmentDto)

@Serializable
data class AssessmentsResponse(val data: List<AssessmentDto> = emptyList())

@Serializable
data class SubjectsResponse(val data: List<SubjectDto> = emptyList())

@Serializable
data class QuestionResponse(val data: QuestionDto)

@Serializable
data class QuestionsResponse(val data: List<QuestionDto> = emptyList())

/**
 * Задание фоновой генерации вопросов: `jobId` приходит из ответа 202 на старт,
 * дальше по нему опрашивается прогресс (`status`, `requested`, `created`, `skipped`, `error`).
 *
 * `created` — новые вопросы, `skipped` — повторы, уже имевшиеся в банке.
 * Все счётчики необязательны: старые сборки сервера могут не присылать `skipped`.
 */
@Serializable
data class GenerationJobDto(
    val jobId: String,
    val status: String = "queued",
    val requested: Int = 0,
    val created: Int = 0,
    val skipped: Int = 0,
    val error: String? = null
)

@Serializable
data class GenerationJobResponse(val data: GenerationJobDto)

@Serializable
data class MaterialResponse(val data: MaterialDto)

@Serializable
data class MaterialsResponse(val data: List<MaterialDto> = emptyList())

@Serializable
data class MessagesResponse(val data: List<AttemptMessageDto> = emptyList())

@Serializable
data class AttemptResponse(val data: AttemptDto)

@Serializable
data class AiResponse(val data: AiPayloadDto)

@Serializable
data class AiKeyDto(
    val hasApiKey: Boolean = false,
    val apiKeyHint: String? = null
)

@Serializable
data class AiKeyResponse(val data: AiKeyDto)

data class AiSettingResponse(val data: AiSettingDto)

@Serializable
data class PromptResponse(val data: PromptDto)

@Serializable
data class BootstrapResponse(val data: BootstrapDto)

@Serializable
data class MessageResponse(val message: String? = null)

@Serializable
data class RequestCodeResponse(
    val message: String? = null,
    val expiresAt: String? = null,
    val debugCode: String? = null
)

@Serializable
data class ApiErrorDto(
    val code: String? = null,
    val message: String? = null,
    val details: kotlinx.serialization.json.JsonElement? = null
)
