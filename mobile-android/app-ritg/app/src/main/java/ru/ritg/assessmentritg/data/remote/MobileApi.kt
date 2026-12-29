package ru.ritg.assessmentritg.data.remote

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

// Контракт мобильного API.
// Защищённые вызовы идут с Bearer-токеном, его подставляет interceptor.
interface MobileApi {

    // Вход по почте и паролю.
    @POST("api/mobile/auth/login")
    suspend fun login(@Body body: JsonObject): AuthResponse

    // Запрос кода на почту при регистрации.
    @POST("api/mobile/auth/register/request-code")
    suspend fun requestCode(@Body body: JsonObject): RequestCodeResponse

    // Подтверждение регистрации кодом.
    @POST("api/mobile/auth/register/verify")
    suspend fun verifyRegistration(@Body body: JsonObject): AuthResponse

    // Текущий пользователь по токену.
    @GET("api/mobile/me")
    suspend fun me(): UserResponse

    // Завершает сессию на сервере.
    @POST("api/mobile/auth/logout")
    suspend fun logout(): MessageResponse

    // Удаление своего аккаунта, требование Google Play.
    // Локальный кэш чистим только после успешного ответа.
    @POST("api/mobile/auth/delete-account")
    suspend fun deleteAccount(@Body body: JsonObject): MessageResponse

    // Начальные данные: направления, настройки, модели.
    @GET("api/mobile/bootstrap")
    suspend fun bootstrap(): BootstrapResponse

    // Банк вопросов предмета для прохождения теста.
    // Вопросы приходят с сервера, локальной генерации нет.
    @GET("api/mobile/subjects/{id}/questions")
    suspend fun subjectQuestions(
        @Path("id") subjectId: String,
        @Query("assessment_id") assessmentId: String? = null
    ): QuestionsResponse

    /** Материалы предмета, доступные студенту (только опубликованный активный предмет). */
    @GET("api/mobile/subjects/{id}/materials")
    suspend fun subjectMaterials(
        @Path("id") subjectId: String,
        @Query("assessment_id") assessmentId: String? = null
    ): MaterialsResponse

    /** Скачивание файла материала: студенту — только материалы доступных предметов. */
    @Streaming
    @GET("api/mobile/materials/{id}/download")
    suspend fun downloadMaterial(@Path("id") materialId: String): ResponseBody

    /** Лог диалога попытки с сервера (вопрос → ответ → комментарий модели). */
    @GET("api/mobile/attempts/{id}/messages")
    suspend fun attemptMessages(@Path("id") attemptId: String): MessagesResponse

    // Серверный снимок попытки: баллы и комментарии проверенных ответов.
    // Нужен, когда сервер оценил попытку уже после обрыва загрузки.
    @GET("api/mobile/attempts/{id}")
    suspend fun attempt(@Path("id") attemptId: String): AttemptResponse

    // Список пользователей для админки.
    @GET("api/mobile/admin/users")
    suspend fun adminUsers(): UsersResponse

    // Создаёт пользователя.
    @POST("api/mobile/admin/users")
    suspend fun createUser(@Body body: JsonObject): UserResponse

    // Обновляет пользователя.
    @PATCH("api/mobile/admin/users/{id}")
    suspend fun updateUser(@Path("id") id: String, @Body body: JsonObject): UserResponse

    // Удаляет пользователя.
    @DELETE("api/mobile/admin/users/{id}")
    suspend fun deleteUser(@Path("id") id: String): MessageResponse

    // Создаёт предмет.
    @POST("api/mobile/admin/subjects")
    suspend fun createSubject(@Body body: JsonObject): SubjectResponse

    // Обновляет предмет.
    @PATCH("api/mobile/admin/subjects/{id}")
    suspend fun updateSubject(
        @Path("id") id: String,
        @Body body: JsonObject
    ): SubjectResponse

    // Удаляет предмет.
    @DELETE("api/mobile/admin/subjects/{id}")
    suspend fun deleteSubject(@Path("id") id: String): MessageResponse

    // Тесты предмета.
    @GET("api/mobile/admin/subjects/{id}/assessments")
    suspend fun assessments(@Path("id") subjectId: String): AssessmentsResponse

    // Создаёт тест предмета.
    @POST("api/mobile/admin/subjects/{id}/assessments")
    suspend fun createAssessment(
        @Path("id") subjectId: String,
        @Body body: JsonObject
    ): AssessmentResponse

    // Обновляет тест.
    @PATCH("api/mobile/admin/assessments/{id}")
    suspend fun updateAssessment(
        @Path("id") assessmentId: String,
        @Body body: JsonObject
    ): AssessmentResponse

    // Удаляет тест.
    @DELETE("api/mobile/admin/assessments/{id}")
    suspend fun deleteAssessment(@Path("id") assessmentId: String): MessageResponse

    // Добавляет вопрос в банк предмета.
    @POST("api/mobile/admin/subjects/{id}/questions")
    suspend fun createQuestion(
        @Path("id") subjectId: String,
        @Body body: JsonObject
    ): QuestionResponse

    // Запуск генерации вопросов по материалам предмета на сервере.
    // Сервер отвечает 202 и jobId, вопросы создаются в фоне.
    @POST("api/mobile/admin/subjects/{id}/questions/generate")
    suspend fun startQuestionGeneration(
        @Path("id") subjectId: String,
        @Body body: JsonObject
    ): GenerationJobResponse

    /** Прогресс фоновой генерации; опрашивается каждые ~2 с до done/failed. */
    @GET("api/mobile/admin/questions/generate/{jobId}")
    suspend fun generationStatus(@Path("jobId") jobId: String): GenerationJobResponse

    // Отменяет фоновую генерацию.
    @POST("api/mobile/admin/questions/generate/{jobId}/cancel")
    suspend fun cancelGeneration(@Path("jobId") jobId: String): GenerationJobResponse

    // Обновляет вопрос.
    @PATCH("api/mobile/admin/subjects/{id}/questions/{questionId}")
    suspend fun updateQuestion(
        @Path("id") subjectId: String,
        @Path("questionId") questionId: String,
        @Body body: JsonObject
    ): QuestionResponse

    // Удаляет вопрос.
    @DELETE("api/mobile/admin/subjects/{id}/questions/{questionId}")
    suspend fun deleteQuestion(
        @Path("id") subjectId: String,
        @Path("questionId") questionId: String
    ): MessageResponse

    // Загружает файл материала.
    @Multipart
    @POST("api/mobile/admin/subjects/{id}/materials")
    suspend fun uploadMaterial(
        @Path("id") subjectId: String,
        @Part file: MultipartBody.Part,
        @Part("id") materialId: RequestBody,
        @Part("checksum_sha256") checksum: RequestBody,
        @Part("assessment_id") assessmentId: RequestBody? = null
    ): MaterialResponse

    // Удаляет материал.
    @DELETE("api/mobile/admin/materials/{id}")
    suspend fun deleteMaterial(@Path("id") materialId: String): MessageResponse

    // Отправляет снимок попытки на сервер.
    @POST("api/mobile/attempts")
    suspend fun uploadAttempt(@Body body: JsonObject): AttemptResponse

    // Модели и настройки ИИ.
    @GET("api/mobile/ai")
    suspend fun ai(): AiResponse

    // Меняет выбранную модель под задачу.
    @PATCH("api/mobile/ai/settings")
    suspend fun updateAiSetting(@Body body: JsonObject): AiSettingResponse

    // Сохраняет промпт по коду.
    @PUT("api/mobile/ai/prompts/{code}")
    suspend fun savePrompt(
        @Path("code") code: String,
        @Body body: JsonObject
    ): PromptResponse
}
