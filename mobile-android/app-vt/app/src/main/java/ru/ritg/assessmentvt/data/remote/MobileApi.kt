package ru.ritg.assessmentvt.data.remote

import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

// Контракт мобильного API (docs/integration-api.md).
// Bearer-токен подставляет interceptor.
interface MobileApi {

    @POST("api/mobile/auth/login")
    suspend fun login(@Body body: JsonObject): AuthResponse

    @POST("api/mobile/auth/register/request-code")
    suspend fun requestCode(@Body body: JsonObject): RequestCodeResponse

    @POST("api/mobile/auth/register/verify")
    suspend fun verifyRegistration(@Body body: JsonObject): AuthResponse

    @GET("api/mobile/me")
    suspend fun me(): UserResponse

    @POST("api/mobile/auth/logout")
    suspend fun logout(): MessageResponse

    // Удаление своего аккаунта (требование Google Play). Сервер скрывает запись
    // и запускает удаление данных, клиент чистит кэш только после успеха.
    @POST("api/mobile/auth/delete-account")
    suspend fun deleteAccount(@Body body: JsonObject): MessageResponse

    @GET("api/mobile/bootstrap")
    suspend fun bootstrap(): BootstrapResponse

    // Банк вопросов предмета для теста. Вопросы приходят с сервера,
    // локальной генерации в приложении нет.
    @GET("api/mobile/subjects/{id}/questions")
    suspend fun subjectQuestions(
        @Path("id") subjectId: String,
        @Query("assessment_id") assessmentId: String? = null
    ): QuestionsResponse

    // Материалы предмета, доступные студенту (предмет опубликован и активен).
    @GET("api/mobile/subjects/{id}/materials")
    suspend fun subjectMaterials(
        @Path("id") subjectId: String,
        @Query("assessment_id") assessmentId: String? = null
    ): MaterialsResponse

    // Скачивание файла материала, студенту только по доступным предметам.
    @Streaming
    @GET("api/mobile/materials/{id}/download")
    suspend fun downloadMaterial(@Path("id") materialId: String): ResponseBody

    // Лог диалога попытки: вопрос, ответ и комментарий модели.
    @GET("api/mobile/attempts/{id}/messages")
    suspend fun attemptMessages(@Path("id") attemptId: String): MessagesResponse

    // Серверный снимок попытки: перечитываем баллы и комментарии.
    // Нужен, когда сервер оценил попытку уже после обрыва загрузки.
    @GET("api/mobile/attempts/{id}")
    suspend fun attempt(@Path("id") attemptId: String): AttemptResponse

    // Попытки с сервера: менеджеру все, студенту свои. Админке нужны, чтобы
    // показывать попытки с другого устройства или из веба.
    @GET("api/mobile/attempts")
    suspend fun attempts(@Query("limit") limit: Int = 500): AttemptsResponse

    @GET("api/mobile/admin/users")
    suspend fun adminUsers(): UsersResponse

    @POST("api/mobile/admin/users")
    suspend fun createUser(@Body body: JsonObject): UserResponse

    @PATCH("api/mobile/admin/users/{id}")
    suspend fun updateUser(@Path("id") id: String, @Body body: JsonObject): UserResponse

    @DELETE("api/mobile/admin/users/{id}")
    suspend fun deleteUser(@Path("id") id: String): MessageResponse

    @POST("api/mobile/admin/subjects")
    suspend fun createSubject(@Body body: JsonObject): SubjectResponse

    @PATCH("api/mobile/admin/subjects/{id}")
    suspend fun updateSubject(
        @Path("id") id: String,
        @Body body: JsonObject
    ): SubjectResponse

    @DELETE("api/mobile/admin/subjects/{id}")
    suspend fun deleteSubject(@Path("id") id: String): MessageResponse

    @GET("api/mobile/admin/subjects/{id}/assessments")
    suspend fun assessments(@Path("id") subjectId: String): AssessmentsResponse

    @POST("api/mobile/admin/subjects/{id}/assessments")
    suspend fun createAssessment(
        @Path("id") subjectId: String,
        @Body body: JsonObject
    ): AssessmentResponse

    @PATCH("api/mobile/admin/assessments/{id}")
    suspend fun updateAssessment(
        @Path("id") assessmentId: String,
        @Body body: JsonObject
    ): AssessmentResponse

    @DELETE("api/mobile/admin/assessments/{id}")
    suspend fun deleteAssessment(@Path("id") assessmentId: String): MessageResponse

    @POST("api/mobile/admin/subjects/{id}/questions")
    suspend fun createQuestion(
        @Path("id") subjectId: String,
        @Body body: JsonObject
    ): QuestionResponse

    // Запуск генерации вопросов по материалам предмета на сервере.
    // Сервер отвечает 202 и jobId, вопросы создаются в фоне. Доступно админу и преподу.
    @POST("api/mobile/admin/subjects/{id}/questions/generate")
    suspend fun startQuestionGeneration(
        @Path("id") subjectId: String,
        @Body body: JsonObject
    ): GenerationJobResponse

    // Прогресс генерации, опрашиваем каждые ~2 с до done или failed.
    @GET("api/mobile/admin/questions/generate/{jobId}")
    suspend fun generationStatus(@Path("jobId") jobId: String): GenerationJobResponse

    @POST("api/mobile/admin/questions/generate/{jobId}/cancel")
    suspend fun cancelGeneration(@Path("jobId") jobId: String): GenerationJobResponse

    @PATCH("api/mobile/admin/subjects/{id}/questions/{questionId}")
    suspend fun updateQuestion(
        @Path("id") subjectId: String,
        @Path("questionId") questionId: String,
        @Body body: JsonObject
    ): QuestionResponse

    @DELETE("api/mobile/admin/subjects/{id}/questions/{questionId}")
    suspend fun deleteQuestion(
        @Path("id") subjectId: String,
        @Path("questionId") questionId: String
    ): MessageResponse

    @Multipart
    @POST("api/mobile/admin/subjects/{id}/materials")
    suspend fun uploadMaterial(
        @Path("id") subjectId: String,
        @Part file: MultipartBody.Part,
        @Part("id") materialId: RequestBody,
        @Part("checksum_sha256") checksum: RequestBody,
        @Part("assessment_id") assessmentId: RequestBody? = null
    ): MaterialResponse

    @DELETE("api/mobile/admin/materials/{id}")
    suspend fun deleteMaterial(@Path("id") materialId: String): MessageResponse

    @POST("api/mobile/attempts")
    suspend fun uploadAttempt(@Body body: JsonObject): AttemptResponse

    @GET("api/mobile/ai")
    suspend fun ai(): AiResponse

    @PATCH("api/mobile/ai/settings")
    suspend fun updateAiSetting(@Body body: JsonObject): AiSettingResponse

    @PUT("api/mobile/ai/prompts/{code}")
    suspend fun savePrompt(
        @Path("code") code: String,
        @Body body: JsonObject
    ): PromptResponse
}
