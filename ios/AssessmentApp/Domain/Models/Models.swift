import Foundation

// MARK: - Канонические Enum-значения (Раздел 3 database-schema.md)

enum UserRole: String, Codable, CaseIterable, Identifiable {
    case student = "student"
    case teacher = "teacher"
    case admin = "admin"
    
    var id: String { rawValue }
    
    var displayName: String {
        switch self {
        case .student:
            return OrganizationBrand.current.userRoleTitle // "Студент" (ВТ) / "Сотрудник" (РИТГ)
        case .teacher:
            return OrganizationBrand.current == .ritg ? "Методист" : "Преподаватель"
        case .admin:
            return "Администратор"
        }
    }
    
    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = try container.decode(String.self).lowercased()
        switch raw {
        case "student", "user": self = .student
        case "teacher", "staff": self = .teacher
        case "admin": self = .admin
        default: self = .student
        }
    }
}

enum UserStatus: String, Codable {
    case active
    case blocked
}

enum AssessmentType: String, Codable {
    case exam
    case test
    case attestation
}

enum AssessmentStatus: String, Codable {
    case draft
    case published
    case archived
}

enum QuestionType: String, Codable {
    case open
    case singleChoice = "single_choice"
    case multipleChoice = "multiple_choice"
}

enum QuestionBankStatus: String, Codable {
    case active
    case archived
}

enum AttemptStatus: String, Codable {
    case inProgress = "in_progress"
    case submitted
    case grading
    case graded
    case expired
    case abandoned
}

enum AnswerStatus: String, Codable {
    case notAnswered = "not_answered"
    case draft
    case submitted
    case skipped
}

enum AnswerFormat: String, Codable {
    case text
    case voice
}

enum MessageRole: String, Codable {
    case user
    case assistant
    case system
}

enum MessageType: String, Codable {
    case question
    case answer
    case feedback
    case system
}

enum ContentFormat: String, Codable {
    case text
    case markdown
    case json
}

enum EvaluationType: String, Codable {
    case ai
    case teacher
    case system
}

enum EvaluationStatus: String, Codable {
    case pending
    case completed
    case failed
    case needsReview = "needs_review"
}

enum PointEvaluationStatus: String, Codable {
    case full
    case partial
    case none
}

enum SyncState: String, Codable {
    case synced
    case pending
    case conflict
}

enum AttemptEventType: String, Codable {
    case started
    case questionViewed = "question_viewed"
    case answerSaved = "answer_saved"
    case answerUpdated = "answer_updated"
    case skipped
    case navigated
    case submitted
    case expired
    case graded

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = try container.decode(String.self).lowercased()
        self = AttemptEventType(rawValue: raw) ?? .navigated
    }
}

// MARK: - Справочники и Профиль (Разделы 4.1, 10.1)

struct Direction: Identifiable, Codable, Hashable {
    let id: UUID
    var code: String?
    var title: String
    var description: String?
    var sortOrder: Int
    var isActive: Bool
}

struct UserProfile: Identifiable, Codable {
    let id: UUID
    var fullName: String
    var email: String
    var isEmailVerified: Bool
    var directionId: UUID?
    var directionTitle: String
    var role: UserRole
    var status: UserStatus
    
    var direction: String {
        get { directionTitle }
        set { directionTitle = newValue }
    }
}

// MARK: - Контент: Предметы, Тесты, Вопросы и Материалы (Раздел 4.2)

struct QuestionPoint: Identifiable, Codable, Hashable {
    let id: UUID
    var position: Int
    var text: String
    var quote: String?
    var weight: Decimal
}

struct Subject: Identifiable, Codable {
    let id: UUID
    var assessmentId: UUID?
    var code: String?
    var title: String
    var description: String
    var status: AssessmentStatus
    var availableFrom: Date?
    var deadline: Date?
    var timeLimitMinutes: Int
    var totalQuestions: Int
    var maxAttempts: Int?
    var passingScore: Decimal
    var timezone: String
    var shuffleQuestions: Bool
    var showResultsImmediately: Bool
    
    var completedAttempts: Int
    var bestScore: Int?
    
    var selectedModel: String
    var systemPrompt: String
}

struct TestQuestion: Identifiable, Codable {
    let id: UUID
    /// Идентификатор строки attempt_questions (им используется UI и сообщения),
    /// тогда как `id` остаётся идентификатором вопроса банка для снимков.
    var attemptQuestionId: UUID? = nil
    let subjectId: UUID?
    let number: Int
    let text: String
    var type: QuestionType
    var maxScore: Decimal
    var explanation: String?
    var points: [QuestionPoint]
    
    var userAnswer: String
    var answerFormat: AnswerFormat
    var status: AnswerStatus
}

struct MaterialMetadata: Identifiable, Codable {
    let id: UUID
    let subjectId: UUID
    var originalName: String
    var mimeType: String
    var sizeBytes: Int64
    var checksumSha256: String
    var status: String
    var createdAt: Date?
}

// MARK: - Попытка, Диалог и Оценка (Разделы 4.4, 4.5)

struct ChatLogMessage: Identifiable, Codable {
    let id: UUID
    let attemptId: UUID?
    let questionId: UUID?
    let sequence: Int
    let role: MessageRole
    let messageType: MessageType
    let text: String
    let contentFormat: ContentFormat
    let timestamp: Date
}

struct StudentAttemptRecord: Identifiable, Codable {
    let id: UUID
    let userId: UUID?
    let studentName: String
    let direction: String
    let subjectId: UUID?
    let subjectTitle: String
    let attemptNumber: Int
    let status: AttemptStatus
    let earnedPoints: Decimal?
    let maxPoints: Decimal?
    /// Процент с сервера; `nil` — попытка ещё не оценена (needs_review / in_progress).
    let score: Int?
    let gradeCode: String?
    let needsReview: Bool
    let startedAt: Date?
    let completedAt: Date
    let dialogSummary: String
}
