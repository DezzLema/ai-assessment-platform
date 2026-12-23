package ru.ritg.assessmentritg.data.local

import androidx.room.TypeConverter

/**
 * Преобразование enum-ов в строку и обратно.
 *
 * В БД лежит ровно то же значение, что в API (`student`, `in_progress`, `full`),
 * поэтому схема остаётся совместимой с сервером и с другими клиентами.
 */
class DatabaseConverters {

    @TypeConverter
    fun userRoleToWire(value: UserRole): String = value.wire

    @TypeConverter
    fun userRoleFromWire(value: String): UserRole = UserRole.fromWire(value)

    @TypeConverter
    fun userStatusToWire(value: UserStatus): String = value.wire

    @TypeConverter
    fun userStatusFromWire(value: String): UserStatus = UserStatus.fromWire(value)

    @TypeConverter
    fun assessmentTypeToWire(value: AssessmentType): String = value.wire

    @TypeConverter
    fun assessmentTypeFromWire(value: String): AssessmentType = AssessmentType.fromWire(value)

    @TypeConverter
    fun assessmentStatusToWire(value: AssessmentStatus): String = value.wire

    @TypeConverter
    fun assessmentStatusFromWire(value: String): AssessmentStatus = AssessmentStatus.fromWire(value)

    @TypeConverter
    fun questionTypeToWire(value: QuestionType): String = value.wire

    @TypeConverter
    fun questionTypeFromWire(value: String): QuestionType = QuestionType.fromWire(value)

    @TypeConverter
    fun questionStatusToWire(value: QuestionStatus): String = value.wire

    @TypeConverter
    fun questionStatusFromWire(value: String): QuestionStatus = QuestionStatus.fromWire(value)

    @TypeConverter
    fun materialStatusToWire(value: MaterialStatus): String = value.wire

    @TypeConverter
    fun materialStatusFromWire(value: String): MaterialStatus = MaterialStatus.fromWire(value)

    @TypeConverter
    fun chunkStatusToWire(value: ChunkStatus): String = value.wire

    @TypeConverter
    fun chunkStatusFromWire(value: String): ChunkStatus = ChunkStatus.fromWire(value)

    @TypeConverter
    fun attemptStatusToWire(value: AttemptStatus): String = value.wire

    @TypeConverter
    fun attemptStatusFromWire(value: String): AttemptStatus = AttemptStatus.fromWire(value)

    @TypeConverter
    fun answerStatusToWire(value: AnswerStatus): String = value.wire

    @TypeConverter
    fun answerStatusFromWire(value: String): AnswerStatus = AnswerStatus.fromWire(value)

    @TypeConverter
    fun answerFormatToWire(value: AnswerFormat): String = value.wire

    @TypeConverter
    fun answerFormatFromWire(value: String): AnswerFormat = AnswerFormat.fromWire(value)

    @TypeConverter
    fun attemptEventTypeToWire(value: AttemptEventType): String = value.wire

    @TypeConverter
    fun attemptEventTypeFromWire(value: String): AttemptEventType = AttemptEventType.fromWire(value)

    @TypeConverter
    fun evaluationTypeToWire(value: EvaluationType): String = value.wire

    @TypeConverter
    fun evaluationTypeFromWire(value: String): EvaluationType = EvaluationType.fromWire(value)

    @TypeConverter
    fun evaluationStatusToWire(value: EvaluationStatus): String = value.wire

    @TypeConverter
    fun evaluationStatusFromWire(value: String): EvaluationStatus = EvaluationStatus.fromWire(value)

    @TypeConverter
    fun pointStatusToWire(value: PointStatus): String = value.wire

    @TypeConverter
    fun pointStatusFromWire(value: String): PointStatus = PointStatus.fromWire(value)

    @TypeConverter
    fun messageRoleToWire(value: MessageRole): String = value.wire

    @TypeConverter
    fun messageRoleFromWire(value: String): MessageRole = MessageRole.fromWire(value)

    @TypeConverter
    fun messageTypeToWire(value: MessageType): String = value.wire

    @TypeConverter
    fun messageTypeFromWire(value: String): MessageType = MessageType.fromWire(value)

    @TypeConverter
    fun contentFormatToWire(value: ContentFormat): String = value.wire

    @TypeConverter
    fun contentFormatFromWire(value: String): ContentFormat = ContentFormat.fromWire(value)

    @TypeConverter
    fun verificationPurposeToWire(value: VerificationPurpose): String = value.wire

    @TypeConverter
    fun verificationPurposeFromWire(value: String): VerificationPurpose =
        VerificationPurpose.fromWire(value)

    @TypeConverter
    fun aiPurposeToWire(value: AiPurpose): String = value.wire

    @TypeConverter
    fun aiPurposeFromWire(value: String): AiPurpose = AiPurpose.fromWire(value)

    @TypeConverter
    fun aiRunStatusToWire(value: AiRunStatus): String = value.wire

    @TypeConverter
    fun aiRunStatusFromWire(value: String): AiRunStatus = AiRunStatus.fromWire(value)

    @TypeConverter
    fun legalDocumentTypeToWire(value: LegalDocumentType): String = value.wire

    @TypeConverter
    fun legalDocumentTypeFromWire(value: String): LegalDocumentType =
        LegalDocumentType.fromWire(value)

    @TypeConverter
    fun deletionRequestStatusToWire(value: DeletionRequestStatus): String = value.wire

    @TypeConverter
    fun deletionRequestStatusFromWire(value: String): DeletionRequestStatus =
        DeletionRequestStatus.fromWire(value)

    @TypeConverter
    fun clientPlatformToWire(value: ClientPlatform): String = value.wire

    @TypeConverter
    fun clientPlatformFromWire(value: String): ClientPlatform = ClientPlatform.fromWire(value)
}
