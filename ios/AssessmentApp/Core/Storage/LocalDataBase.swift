import Foundation
import SwiftData

// MARK: - SwiftData-сущности локального кэша (Раздел 10 database-schema.md)

@Model
final class CachedUserEntity {
    @Attribute(.unique) var id: UUID
    var email: String
    var fullName: String
    var roleRaw: String
    var statusRaw: String
    var directionId: UUID?
    var directionTitle: String
    var isEmailVerified: Bool
    var updatedAt: Date
    
    init(from profile: UserProfile) {
        self.id = profile.id
        self.email = profile.email.lowercased()
        self.fullName = profile.fullName
        self.roleRaw = profile.role.rawValue
        self.statusRaw = profile.status.rawValue
        self.directionId = profile.directionId
        self.directionTitle = profile.directionTitle
        self.isEmailVerified = profile.isEmailVerified
        self.updatedAt = Date()
    }
    
    func toDomain() -> UserProfile {
        UserProfile(
            id: id,
            fullName: fullName,
            email: email,
            isEmailVerified: isEmailVerified,
            directionId: directionId,
            directionTitle: directionTitle,
            role: UserRole(rawValue: roleRaw) ?? .student,
            status: UserStatus(rawValue: statusRaw) ?? .active
        )
    }
}

@Model
final class CachedDirectionEntity {
    @Attribute(.unique) var id: UUID
    var code: String?
    var title: String
    var desc: String?
    var sortOrder: Int
    var isActive: Bool
    
    init(from dir: Direction) {
        self.id = dir.id
        self.code = dir.code
        self.title = dir.title
        self.desc = dir.description
        self.sortOrder = dir.sortOrder
        self.isActive = dir.isActive
    }
    
    func toDomain() -> Direction {
        Direction(id: id, code: code, title: title, description: desc, sortOrder: sortOrder, isActive: isActive)
    }
}

@Model
final class CachedSubjectEntity {
    @Attribute(.unique) var id: UUID
    var assessmentId: UUID?
    var code: String?
    var title: String
    var desc: String
    var statusRaw: String
    var availableFrom: Date?
    var availableUntil: Date?
    var durationMinutes: Int
    var questionsCount: Int
    var maxAttempts: Int?
    var passingScore: Decimal
    var timezone: String
    var shuffleQuestions: Bool
    var showResultsImmediately: Bool
    var completedAttempts: Int
    var bestScore: Int?
    var selectedModel: String
    var systemPrompt: String
    var updatedAt: Date
    
    init(from subject: Subject) {
        self.id = subject.id
        self.assessmentId = subject.assessmentId
        self.code = subject.code
        self.title = subject.title
        self.desc = subject.description
        self.statusRaw = subject.status.rawValue
        self.availableFrom = subject.availableFrom
        self.availableUntil = subject.deadline
        self.durationMinutes = subject.timeLimitMinutes
        self.questionsCount = subject.totalQuestions
        self.maxAttempts = subject.maxAttempts
        self.passingScore = subject.passingScore
        self.timezone = subject.timezone
        self.shuffleQuestions = subject.shuffleQuestions
        self.showResultsImmediately = subject.showResultsImmediately
        self.completedAttempts = subject.completedAttempts
        self.bestScore = subject.bestScore
        self.selectedModel = subject.selectedModel
        self.systemPrompt = subject.systemPrompt
        self.updatedAt = Date()
    }
    
    func toDomain() -> Subject {
        Subject(
            id: id,
            assessmentId: assessmentId,
            code: code,
            title: title,
            description: desc,
            status: AssessmentStatus(rawValue: statusRaw) ?? .published,
            availableFrom: availableFrom,
            deadline: availableUntil,
            timeLimitMinutes: durationMinutes,
            totalQuestions: questionsCount,
            maxAttempts: maxAttempts,
            passingScore: passingScore,
            timezone: timezone,
            shuffleQuestions: shuffleQuestions,
            showResultsImmediately: showResultsImmediately,
            completedAttempts: completedAttempts,
            bestScore: bestScore,
            selectedModel: selectedModel,
            systemPrompt: systemPrompt
        )
    }
}

// Локальная попытка с поддержкой офлайн-синхронизации (Раздел 10.1 и 10.3)
@Model
final class CachedAttemptEntity {
    @Attribute(.unique) var id: UUID
    var clientAttemptId: UUID
    var userId: UUID
    var subjectId: UUID
    var assessmentId: UUID?
    var attemptNumber: Int
    var statusRaw: String
    var startedAt: Date
    var expiresAt: Date
    var submittedAt: Date?
    var finishedAt: Date?
    var durationSeconds: Int?
    var earnedPoints: Decimal?
    var maxPoints: Decimal?
    var percent: Decimal?
    var gradeCode: String?
    var needsReview: Bool
    var syncStateRaw: String        // synced / pending / conflict
    var localUpdatedAt: Date
    
    @Relationship(deleteRule: .cascade, inverse: \CachedAttemptQuestionEntity.attempt)
    var questions: [CachedAttemptQuestionEntity] = []
    
    @Relationship(deleteRule: .cascade, inverse: \OutboxDialogMessageEntity.attempt)
    var messages: [OutboxDialogMessageEntity] = []
    
    init(
        id: UUID = UUID(),
        userId: UUID,
        subjectId: UUID,
        assessmentId: UUID? = nil,
        attemptNumber: Int = 1,
        startedAt: Date = Date(),
        expiresAt: Date
    ) {
        self.id = id
        self.clientAttemptId = id
        self.userId = userId
        self.subjectId = subjectId
        self.assessmentId = assessmentId
        self.attemptNumber = attemptNumber
        self.statusRaw = AttemptStatus.inProgress.rawValue
        self.startedAt = startedAt
        self.expiresAt = expiresAt
        self.needsReview = false
        self.syncStateRaw = SyncState.pending.rawValue
        self.localUpdatedAt = Date()
    }
}

// Снимок вопроса и черновик ответа в попытке (attempt_questions + attempt_answers)
@Model
final class CachedAttemptQuestionEntity {
    @Attribute(.unique) var id: UUID
    var questionId: UUID
    var position: Int
    var questionTextSnapshot: String
    var questionTypeRaw: String
    var maxScoreSnapshot: Decimal
    var pointsSnapshotJSON: Data?   // JSON-снимок [QuestionPoint]
    
    // Поля ответа (attempt_answers)
    var answerText: String
    var answerFormatRaw: String
    var answerStatusRaw: String
    var answeredAt: Date?
    var revision: Int
    
    var attempt: CachedAttemptEntity?
    
    init(
        id: UUID = UUID(),
        questionId: UUID,
        position: Int,
        text: String,
        type: QuestionType = .open,
        maxScore: Decimal = 1.0,
        points: [QuestionPoint] = []
    ) {
        self.id = id
        self.questionId = questionId
        self.position = position
        self.questionTextSnapshot = text
        self.questionTypeRaw = type.rawValue
        self.maxScoreSnapshot = maxScore
        self.pointsSnapshotJSON = try? JSONEncoder().encode(points)
        self.answerText = ""
        self.answerFormatRaw = AnswerFormat.text.rawValue
        self.answerStatusRaw = AnswerStatus.notAnswered.rawValue
        self.revision = 1
    }
    
    var decodedPoints: [QuestionPoint] {
        guard let data = pointsSnapshotJSON,
              let decoded = try? JSONDecoder().decode([QuestionPoint].self, from: data) else {
            return []
        }
        return decoded
    }
}

// Outbox-очередь сообщений диалога для отправки на сервер (Раздел 10.1 / 10.3)
@Model
final class OutboxDialogMessageEntity {
    @Attribute(.unique) var id: UUID
    var userId: UUID
    var questionId: UUID?
    var sequence: Int
    var roleRaw: String
    var messageTypeRaw: String
    var content: String
    var contentFormatRaw: String
    var createdAt: Date
    var syncStateRaw: String
    
    var attempt: CachedAttemptEntity?
    
    init(
        id: UUID = UUID(),
        userId: UUID,
        questionId: UUID?,
        sequence: Int,
        role: MessageRole,
        messageType: MessageType,
        content: String,
        contentFormat: ContentFormat = .text,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.userId = userId
        self.questionId = questionId
        self.sequence = sequence
        self.roleRaw = role.rawValue
        self.messageTypeRaw = messageType.rawValue
        self.content = content
        self.contentFormatRaw = contentFormat.rawValue
        self.createdAt = createdAt
        self.syncStateRaw = SyncState.pending.rawValue
    }
}

// MARK: - Менеджер локальной БД (изолирован по бренду VT / RITG)

@MainActor
final class LocalDatabaseManager {
    static let shared = LocalDatabaseManager()
    
    let container: ModelContainer
    var context: ModelContext { container.mainContext }
    
    private init() {
        let schema = Schema([
            CachedUserEntity.self,
            CachedDirectionEntity.self,
            CachedSubjectEntity.self,
            CachedAttemptEntity.self,
            CachedAttemptQuestionEntity.self,
            OutboxDialogMessageEntity.self
        ])
        
        // Раздельные файлы SQLite для ВТ и РИТГ, чтобы данные брендов никогда не пересекались
        let storeName = "AssessmentCache_\(OrganizationBrand.current.rawValue)"
        let config = ModelConfiguration(storeName, schema: schema, isStoredInMemoryOnly: false)
        
        do {
            container = try ModelContainer(for: schema, configurations: [config])
        } catch {
            fatalError("Не удалось инициализировать локальную БД SwiftData: \(error)")
        }
    }
    
    // MARK: - Текущий пользователь и создание попытки
    
    func fetchCurrentUserId() -> UUID {
        let descriptor = FetchDescriptor<CachedUserEntity>(
            sortBy: [SortDescriptor(\.updatedAt, order: .reverse)]
        )
        return (try? context.fetch(descriptor).first?.id) ?? UUID()
    }
    
    func createAttempt(
        userId: UUID,
        subject: Subject,
        questions: [TestQuestion]
    ) -> UUID {
        let expiresAt = Date().addingTimeInterval(TimeInterval(subject.timeLimitMinutes * 60))
        let attempt = CachedAttemptEntity(
            userId: userId,
            subjectId: subject.id,
            assessmentId: subject.assessmentId,
            startedAt: Date(),
            expiresAt: expiresAt
        )
        
        for q in questions {
            let snapshot = CachedAttemptQuestionEntity(
                questionId: q.id,
                position: q.number,
                text: q.text,
                type: q.type,
                maxScore: q.maxScore,
                points: q.points
            )
            snapshot.attempt = attempt
            attempt.questions.append(snapshot)
        }
        
        context.insert(attempt)
        try? context.save()
        return attempt.id
    }
    
    // MARK: - Операции с активной попыткой и черновиками
    
    func fetchActiveAttempt(subjectId: UUID, userId: UUID) -> CachedAttemptEntity? {
        let inProgress = AttemptStatus.inProgress.rawValue
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate {
                $0.subjectId == subjectId && $0.userId == userId && $0.statusRaw == inProgress
            },
            sortBy: [SortDescriptor(\.startedAt, order: .reverse)]
        )
        return try? context.fetch(descriptor).first
    }
    
    func fetchAttempt(withId attemptId: UUID) -> CachedAttemptEntity? {
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.id == attemptId }
        )
        return try? context.fetch(descriptor).first
    }
    
    /// Лог диалога попытки из локальной очереди. Нужен, чтобы после перезапуска
    /// приложения (или возврата на экран теста) вопросы/ответы/комментарии ИИ
    /// снова показывались студенту и попадали в снимок попытки.
    func fetchDialogMessages(attemptId: UUID) -> [ChatLogMessage] {
        guard let attempt = fetchAttempt(withId: attemptId) else { return [] }
        return attempt.messages
            .sorted { $0.sequence < $1.sequence }
            .map { message in
                ChatLogMessage(
                    id: message.id,
                    attemptId: attemptId,
                    questionId: message.questionId,
                    sequence: message.sequence,
                    role: MessageRole(rawValue: message.roleRaw) ?? .assistant,
                    messageType: MessageType(rawValue: message.messageTypeRaw) ?? .feedback,
                    text: message.content,
                    contentFormat: ContentFormat(rawValue: message.contentFormatRaw) ?? .text,
                    timestamp: message.createdAt
                )
            }
    }
    
    func saveAnswerDraft(
        attemptId: UUID,
        questionId: UUID,
        text: String,
        status: AnswerStatus,
        format: AnswerFormat = .text
    ) {
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.id == attemptId }
        )
        guard let attempt = try? context.fetch(descriptor).first,
              let q = attempt.questions.first(where: { $0.questionId == questionId }) else {
            return
        }
        q.answerText = text
        q.answerStatusRaw = status.rawValue
        q.answerFormatRaw = format.rawValue
        q.answeredAt = Date()
        q.revision += 1
        attempt.localUpdatedAt = Date()
        try? context.save()
    }
    
    func appendDialogMessage(attemptId: UUID, userId: UUID, message: ChatLogMessage) {
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.id == attemptId }
        )
        guard let attempt = try? context.fetch(descriptor).first else { return }
        
        let outboxMsg = OutboxDialogMessageEntity(
            id: message.id,
            userId: userId,
            questionId: message.questionId,
            sequence: message.sequence,
            role: message.role,
            messageType: message.messageType,
            content: message.text,
            contentFormat: message.contentFormat,
            createdAt: message.timestamp
        )
        outboxMsg.attempt = attempt
        attempt.messages.append(outboxMsg)
        try? context.save()
    }
    
    func fetchPendingAttempts() -> [CachedAttemptEntity] {
        let pending = SyncState.pending.rawValue
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.syncStateRaw == pending }
        )
        return (try? context.fetch(descriptor)) ?? []
    }
    
    func markAttemptSynced(attemptId: UUID) {
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.id == attemptId }
        )
        guard let attempt = try? context.fetch(descriptor).first else { return }
        attempt.syncStateRaw = SyncState.synced.rawValue
        attempt.statusRaw = AttemptStatus.submitted.rawValue
        attempt.submittedAt = Date()
        for msg in attempt.messages {
            msg.syncStateRaw = SyncState.synced.rawValue
        }
        try? context.save()
    }
    
    /// Очистка локального кэша при выходе из аккаунта или удалении профиля (Раздел 10.2)
    func clearAllUserData() {
        try? context.delete(model: CachedUserEntity.self)
        try? context.delete(model: CachedAttemptEntity.self)
        try? context.delete(model: CachedSubjectEntity.self)
        try? context.delete(model: CachedDirectionEntity.self)
        try? context.save()
    }
}
