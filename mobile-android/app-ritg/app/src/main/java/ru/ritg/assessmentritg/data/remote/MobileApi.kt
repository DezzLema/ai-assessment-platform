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
import retrofit2.http.Streaming

/**
 * Контракт мобильного API (docs/integration-api.md в веб-ветке).
 * Все защищённые вызовы используют Bearer-токен, который подставляет interceptor.
 */
interface MobileApi {

    @POST("api/mobile/auth/login")
    suspend fun login(@Body body: JsonObject): AuthResponse

    @POST("api/mobile/auth/register/request-code")
    suspend fun requestCode(@Body body: JsonObject): RequestCodeResponse

    @POST("api/mobile/auth/register/verify")
    suspend fun verifyRegistration(@Body body: JsonObject): AuthResponse

    @GET("api/mobile/me")
    suspend fun me(): UserResponse

    @PATCH("api/mobile/me")
    suspend fun updateProfile(@Body body: JsonObject): UserResponse

    @POST("api/mobile/auth/logout")
    suspend fun logout(): MessageResponse

    /** Удаление своего аккаунта: сервер скрывает учётную запись, клиент чистит кэш. */
    @POST("api/mobile/auth/delete-account")
    suspend fun deleteAccount(@Body body: JsonObject): MessageResponse

    @GET("api/mobile/bootstrap")
    suspend fun bootstrap(): BootstrapResponse

    /** Вопросы предмета для прохождения аттестации (без правильных ответов). */
    @GET("api/mobile/subjects/{id}/questions")
    suspend fun subjectQuestionsForExam(@Path("id") subjectId: String): QuestionsResponse

    /** Материалы предмета, доступные сотруднику. */
    @GET("api/mobile/subjects/{id}/materials")
    suspend fun subjectMaterials(@Path("id") subjectId: String): MaterialsResponse

    /** Скачивание файла материала (только материалы доступных предметов). */
    @Streaming
    @GET("api/mobile/materials/{id}/download")
    suspend fun downloadMaterial(@Path("id") materialId: String): ResponseBody

    /** Лог диалога попытки с сервера. */
    @GET("api/mobile/attempts/{id}/messages")
    suspend fun attemptMessages(@Path("id") attemptId: String): MessagesResponse

    /**
     * Серверный снимок попытки: повторно читаем баллы и комментарии проверенных ответов.
     *
     * Нужно для попыток, которые сервер оценил уже после обрыва загрузки: клиент остался
     * с локальной заглушкой «Ожидает проверки», а на сервере разбор уже готов.
     */
    @GET("api/mobile/attempts/{id}")
    suspend fun attempt(@Path("id") attemptId: String): AttemptResponse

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

    @GET("api/mobile/admin/subjects/{id}/questions")
    suspend fun subjectQuestions(@Path("id") subjectId: String): QuestionsResponse

    @POST("api/mobile/admin/subjects/{id}/questions")
    suspend fun createQuestion(
        @Path("id") subjectId: String,
        @Body body: JsonObject
    ): QuestionResponse

    /**
     * Запуск генерации вопросов по материалам предмета на сервере (ai-agent).
     * Сервер отвечает 202 и `jobId`: вопросы создаются в фоне, запрос не ждёт модель.
     * Доступно администратору и преподавателю.
     */
    @POST("api/mobile/admin/subjects/{id}/questions/generate")
    suspend fun startQuestionGeneration(
        @Path("id") subjectId: String,
        @Body body: JsonObject
    ): GenerationJobResponse

    /** Прогресс фоновой генерации; опрашивается каждые ~2 с до `done`/`failed`. */
    @GET("api/mobile/admin/questions/generate/{jobId}")
    suspend fun generationStatus(@Path("jobId") jobId: String): GenerationJobResponse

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
        /**
         * Контрольная сумма необязательна (сервер принимает `null`), поэтому не считаем
         * SHA-256 локально и не отправляем пустую строку — она не проходит валидацию `size:64`.
         */
        @Part("checksum_sha256") checksum: RequestBody? = null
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
