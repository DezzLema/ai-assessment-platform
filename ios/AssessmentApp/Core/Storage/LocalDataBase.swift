import Foundation
import SwiftData

// Сущности локального кэша.

// Кэш профиля пользователя.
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
    
    // Создаёт запись из профиля.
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
    
    // Возвращает профиль для работы в приложении.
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

// Кэш направления.
@Model
final class CachedDirectionEntity {
    @Attribute(.unique) var id: UUID
    var code: String?
    var title: String
    var desc: String?
    var sortOrder: Int
    var isActive: Bool
    
    // Создаёт запись из направления.
    init(from dir: Direction) {
        self.id = dir.id
        self.code = dir.code
        self.title = dir.title
        self.desc = dir.description
        self.sortOrder = dir.sortOrder
        self.isActive = dir.isActive
    }
    
    // Возвращает направление.
    func toDomain() -> Direction {
        Direction(id: id, code: code, title: title, description: desc, sortOrder: sortOrder, isActive: isActive)
    }
}

// Кэш предмета.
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
    // Список тестов в JSON: так старые базы мигрируют без ручной схемы.
    var assessmentsData: Data?
    var updatedAt: Date
    
    // Создаёт запись из предмета.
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
        self.assessmentsData = try? JSONEncoder().encode(subject.assessments)
        self.updatedAt = Date()
    }
    
    // Возвращает предмет вместе со списком тестов.
    func toDomain() -> Subject {
        let assessments = assessmentsData
            .flatMap { try? JSONDecoder().decode([Assessment].self, from: $0) } ?? []
        return Subject(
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
            systemPrompt: systemPrompt,
            assessments: assessments
        )
    }
}

// Локальная попытка с офлайн-синхронизацией.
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
    var syncedAt: Date?
    var settingsJSON: Data?
    var summaryFeedback: String?
    
    @Relationship(deleteRule: .cascade, inverse: \CachedAttemptQuestionEntity.attempt)
    var questions: [CachedAttemptQuestionEntity] = []
    
    @Relationship(deleteRule: .cascade, inverse: \OutboxDialogMessageEntity.attempt)
    var messages: [OutboxDialogMessageEntity] = []
    
    @Relationship(deleteRule: .cascade, inverse: \CachedAttemptEventEntity.attempt)
    var events: [CachedAttemptEventEntity] = []

    // Начинает новую попытку в статусе "в процессе".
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
        self.syncedAt = nil
        self.settingsJSON = nil
        self.summaryFeedback = nil
    }
}

// Снимок вопроса и черновик ответа.
@Model
final class CachedAttemptQuestionEntity {
    @Attribute(.unique) var id: UUID
    var questionId: UUID
    var position: Int
    var questionTextSnapshot: String
    var questionTypeRaw: String
    var maxScoreSnapshot: Decimal
    var pointsSnapshotJSON: Data?   // JSON-снимок [QuestionPoint]
    
    // Поля ответа.
    var answerText: String
    var answerFormatRaw: String
    var answerStatusRaw: String
    var answeredAt: Date?
    var firstViewedAt: Date?
    var lastViewedAt: Date?
    var visitCount: Int = 0
    var revision: Int
    var earnedScore: Decimal?
    var feedback: String?
    var needsReview: Bool
    var localUpdatedAt: Date
    
    var attempt: CachedAttemptEntity?
    
    // Создаёт снимок вопроса с пустым ответом.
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
        self.visitCount = 0
        self.earnedScore = nil
        self.feedback = nil
        self.needsReview = false
        self.localUpdatedAt = Date()
    }
    
    // Возвращает баллы вопроса из JSON.
    var decodedPoints: [QuestionPoint] {
        guard let data = pointsSnapshotJSON,
              let decoded = try? JSONDecoder().decode([QuestionPoint].self, from: data) else {
            return []
        }
        return decoded
    }
}

// Очередь сообщений диалога для отправки на сервер.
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
    var metadataJSON: Data?
    
    var attempt: CachedAttemptEntity?
    
    // Создаёт сообщение в статусе "ждёт отправки".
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
        self.metadataJSON = nil
    }
}

// Локальный журнал событий попытки, на сервер не отправляется.
@Model
final class CachedAttemptEventEntity {
    @Attribute(.unique) var id: UUID
    var attemptId: UUID
    var userId: UUID
    var typeRaw: String
    var questionId: UUID?
    var payloadJSON: Data?
    var createdAt: Date

    var attempt: CachedAttemptEntity?

    // Создаёт событие попытки.
    init(
        id: UUID = UUID(),
        attemptId: UUID,
        userId: UUID,
        type: AttemptEventType,
        questionId: UUID? = nil,
        payload: [String: Any]? = nil,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.attemptId = attemptId
        self.userId = userId
        self.typeRaw = type.rawValue
        self.questionId = questionId
        self.payloadJSON = payload.flatMap { try? JSONSerialization.data(withJSONObject: $0) }
        self.createdAt = createdAt
    }
}

// Менеджер локальной БД, отдельная база на каждый бренд.

@MainActor
final class LocalDatabaseManager {
    static let shared = LocalDatabaseManager()
    
    let container: ModelContainer
    var context: ModelContext { container.mainContext }
    
    // Открывает базу для текущего бренда.
    private init() {
        let schema = Schema([
            CachedUserEntity.self,
            CachedDirectionEntity.self,
            CachedSubjectEntity.self,
            CachedAttemptEntity.self,
            CachedAttemptQuestionEntity.self,
            OutboxDialogMessageEntity.self,
            CachedAttemptEventEntity.self
        ])
        
        // Отдельный файл SQLite на бренд, чтобы данные не пересекались.
        let storeName = "AssessmentCache_\(OrganizationBrand.current.rawValue)"
        let config = ModelConfiguration(storeName, schema: schema, isStoredInMemoryOnly: false)
        
        do {
            container = try ModelContainer(for: schema, configurations: [config])
        } catch {
            fatalError("Не удалось инициализировать локальную БД SwiftData: \(error)")
        }
    }
    
    // Профиль текущего пользователя и создание попытки.
    func fetchCurrentUserProfile() -> UserProfile? {
        let descriptor = FetchDescriptor<CachedUserEntity>(
            sortBy: [SortDescriptor(\.updatedAt, order: .reverse)]
        )
        return (try? context.fetch(descriptor).first)?.toDomain()
    }

    // ID текущего пользователя, новый UUID, если профиля нет.
    func fetchCurrentUserId() -> UUID {
        fetchCurrentUserProfile()?.id ?? UUID()
    }

    // Предмет из кэша по ID.
    func fetchCachedSubject(withId subjectId: UUID) -> CachedSubjectEntity? {
        let descriptor = FetchDescriptor<CachedSubjectEntity>(
            predicate: #Predicate { $0.id == subjectId }
        )
        return try? context.fetch(descriptor).first
    }
    
    // Создаёт локальную попытку и снимки вопросов.
    func createAttempt(
        userId: UUID,
        subject: Subject,
        questions: [TestQuestion],
        attemptNumber: Int = 1
    ) -> UUID {
        let now = Date()
        let byDuration = now.addingTimeInterval(TimeInterval(max(1, subject.timeLimitMinutes) * 60))
        let expiresAt = min(byDuration, subject.deadline ?? byDuration)
        let attempt = CachedAttemptEntity(
            userId: userId,
            subjectId: subject.id,
            assessmentId: subject.assessmentId,
            attemptNumber: max(1, attemptNumber),
            startedAt: now,
            expiresAt: expiresAt
        )
        let passing = NSDecimalNumber(decimal: subject.passingScore).doubleValue
        let settings = AttemptSettingsSnapshotDto(
            id: subject.assessmentId?.uuidString ?? subject.id.uuidString,
            title: subject.title,
            questionsCount: subject.totalQuestions,
            durationMinutes: subject.timeLimitMinutes,
            availableUntil: subject.deadline.map { Self.iso8601($0) },
            status: subject.status.rawValue,
            passingScore: passing
        )
        attempt.settingsJSON = try? JSONEncoder().encode(settings)
        
        for (index, q) in questions.enumerated() {
            let snapshot = CachedAttemptQuestionEntity(
                questionId: q.id,
                position: index + 1,
                text: q.text,
                type: q.type,
                maxScore: q.maxScore,
                points: q.points
            )
            snapshot.attempt = attempt
            attempt.questions.append(snapshot)
        }
        
        context.insert(attempt)
        recordEvent(
            attempt: attempt,
            type: .started,
            payload: ["assessmentId": subject.assessmentId?.uuidString.lowercased() ?? subject.id.uuidString.lowercased(),
                      "attemptNumber": attempt.attemptNumber],
            at: now
        )
        try? context.save()
        return attempt.id
    }
    
    // Добавляет событие в журнал попытки.
    func recordEvent(
        attempt: CachedAttemptEntity,
        type: AttemptEventType,
        questionId: UUID? = nil,
        payload: [String: Any]? = nil,
        at: Date = Date()
    ) {
        let event = CachedAttemptEventEntity(
            attemptId: attempt.id,
            userId: attempt.userId,
            type: type,
            questionId: questionId,
            payload: payload,
            createdAt: at
        )
        event.attempt = attempt
        attempt.events.append(event)
    }

    // Дата в формате ISO8601 с долями секунды.
    static func iso8601(_ date: Date) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatter.string(from: date)
    }

    // Незавершённые попытки пользователя.
    func fetchInProgressAttempts(userId: UUID) -> [CachedAttemptEntity] {
        let inProgress = AttemptStatus.inProgress.rawValue
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.userId == userId && $0.statusRaw == inProgress },
            sortBy: [SortDescriptor(\.startedAt, order: .reverse)]
        )
        return (try? context.fetch(descriptor)) ?? []
    }

    // Сколько попыток по предмету, с учётом привязки к тесту.
    func countAttempts(
        subjectId: UUID,
        userId: UUID,
        assessmentId: UUID? = nil,
        includeUnscoped: Bool = false
    ) -> Int {
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.subjectId == subjectId && $0.userId == userId }
        )
        let attempts = (try? context.fetch(descriptor)) ?? []
        guard let assessmentId else { return attempts.count }
        return attempts.filter {
            $0.assessmentId == assessmentId || (includeUnscoped && $0.assessmentId == nil)
        }.count
    }

    // Наибольший номер попытки по предмету.
    func maxAttemptNumber(
        subjectId: UUID,
        userId: UUID,
        assessmentId: UUID? = nil,
        includeUnscoped: Bool = false
    ) -> Int {
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.subjectId == subjectId && $0.userId == userId }
        )
        let attempts = (try? context.fetch(descriptor)) ?? []
        let scoped = assessmentId.map { id in
            attempts.filter {
                $0.assessmentId == id || (includeUnscoped && $0.assessmentId == nil)
            }
        } ?? attempts
        return scoped.map(\.attemptNumber).max() ?? 0
    }

    // Закрывает попытку с истёкшим временем.
    func closeExpiredAttempt(attemptId: UUID, at: Date = Date()) {
        guard let attempt = fetchAttempt(withId: attemptId), attempt.statusRaw == AttemptStatus.inProgress.rawValue else { return }
        attempt.statusRaw = AttemptStatus.expired.rawValue
        attempt.submittedAt = attempt.submittedAt ?? at
        attempt.finishedAt = attempt.finishedAt ?? at
        attempt.localUpdatedAt = at
        if attempt.syncedAt == nil {
            attempt.syncStateRaw = SyncState.pending.rawValue
        }
        recordEvent(attempt: attempt, type: .expired, payload: ["reason": "timer"], at: at)
        try? context.save()
    }

    // Помечает заброшенными все другие активные попытки пользователя.
    func abandonOtherAttempts(userId: UUID, excluding attemptId: UUID? = nil) {
        for attempt in fetchInProgressAttempts(userId: userId) {
            if let attemptId, attempt.id == attemptId { continue }
            attempt.statusRaw = AttemptStatus.abandoned.rawValue
            attempt.finishedAt = attempt.finishedAt ?? attempt.startedAt
            let now = Date()
            attempt.localUpdatedAt = now
            attempt.syncStateRaw = SyncState.pending.rawValue
            recordEvent(attempt: attempt, type: .expired, payload: ["reason": "abandoned"], at: now)
        }
        try? context.save()
    }

    // Помечает попытку заброшенной.
    func abandonAttempt(attemptId: UUID, at now: Date = Date()) {
        guard let attempt = fetchAttempt(withId: attemptId),
              attempt.statusRaw == AttemptStatus.inProgress.rawValue else { return }
        attempt.statusRaw = AttemptStatus.abandoned.rawValue
        attempt.finishedAt = attempt.finishedAt ?? attempt.startedAt
        attempt.localUpdatedAt = now
        attempt.syncStateRaw = SyncState.pending.rawValue
        recordEvent(attempt: attempt, type: .expired, payload: ["reason": "abandoned"], at: now)
        try? context.save()
    }

    // Активная попытка по предмету.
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
    
    // Попытка по ID.
    func fetchAttempt(withId attemptId: UUID) -> CachedAttemptEntity? {
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.id == attemptId }
        )
        return try? context.fetch(descriptor).first
    }
    
    // Сообщения диалога попытки в порядке очереди.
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
    
    // Сохраняет черновик ответа на вопрос.
    func saveAnswerDraft(
        attemptId: UUID,
        attemptQuestionId: UUID,
        text: String,
        format: AnswerFormat = .text
    ) {
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.id == attemptId }
        )
        guard let attempt = try? context.fetch(descriptor).first,
              attempt.statusRaw == AttemptStatus.inProgress.rawValue,
              let q = attempt.questions.first(where: { $0.id == attemptQuestionId }) else {
            return
        }
        let now = Date()
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let wasUpdated = q.revision > 1
        q.answerText = trimmed
        q.answerStatusRaw = (trimmed.isEmpty ? AnswerStatus.notAnswered : AnswerStatus.draft).rawValue
        q.answerFormatRaw = format.rawValue
        q.answeredAt = now
        q.revision += 1
        attempt.localUpdatedAt = now
        recordEvent(
            attempt: attempt,
            type: wasUpdated ? .answerUpdated : .answerSaved,
            questionId: q.questionId,
            payload: ["attemptQuestionId": q.id.uuidString.lowercased()],
            at: now
        )
        try? context.save()
    }

    // Помечает вопрос пропущенным, если ответа нет.
    func skipAttemptQuestion(
        attemptId: UUID,
        attemptQuestionId: UUID
    ) {
        guard let attempt = fetchAttempt(withId: attemptId),
              attempt.statusRaw == AttemptStatus.inProgress.rawValue,
              let q = attempt.questions.first(where: { $0.id == attemptQuestionId }) else { return }
        let now = Date()
        if q.answerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            q.answerStatusRaw = AnswerStatus.skipped.rawValue
            q.localUpdatedAt = now
            attempt.localUpdatedAt = now
            recordEvent(
                attempt: attempt,
                type: .skipped,
                questionId: q.questionId,
                payload: ["attemptQuestionId": q.id.uuidString.lowercased()],
                at: now
            )
        }
        try? context.save()
    }

    // Отмечает просмотр вопроса.
    func markAttemptQuestionViewed(
        attemptId: UUID,
        attemptQuestionId: UUID
    ) {
        guard let attempt = fetchAttempt(withId: attemptId),
              attempt.statusRaw == AttemptStatus.inProgress.rawValue,
              let q = attempt.questions.first(where: { $0.id == attemptQuestionId }) else { return }
        let now = Date()
        q.firstViewedAt = q.firstViewedAt ?? now
        q.lastViewedAt = now
        q.visitCount += 1
        q.localUpdatedAt = now
        attempt.localUpdatedAt = now
        recordEvent(
            attempt: attempt,
            type: .questionViewed,
            questionId: q.questionId,
            payload: ["attemptQuestionId": q.id.uuidString.lowercased()],
            at: now
        )
        try? context.save()
    }
    
    // Добавляет сообщение диалога в очередь отправки.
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
    
    // Попытки, которые ждут синхронизации.
    func fetchPendingAttempts() -> [CachedAttemptEntity] {
        let pending = SyncState.pending.rawValue
        let descriptor = FetchDescriptor<CachedAttemptEntity>(
            predicate: #Predicate { $0.syncStateRaw == pending }
        )
        return (try? context.fetch(descriptor)) ?? []
    }

    // Локальный результат попытки. Оценку до синхронизации не считаем.
    func makeTestResult(attemptId: UUID) -> TestResult? {
        guard let attempt = fetchAttempt(withId: attemptId) else { return nil }
        let questions = attempt.questions.sorted { $0.position < $1.position }
        let breakdowns = questions.map { q in
            QuestionResultBreakdown(
                id: q.id,
                position: q.position,
                questionText: q.questionTextSnapshot,
                userAnswer: q.answerText,
                earnedScore: q.earnedScore.map { NSDecimalNumber(decimal: $0).doubleValue },
                maxScore: NSDecimalNumber(decimal: q.maxScoreSnapshot).doubleValue,
                feedback: q.feedback
            )
        }
        let completedAt = attempt.finishedAt ?? attempt.submittedAt ?? Date()
        let summary: String
        if let serverSummary = attempt.summaryFeedback, !serverSummary.isEmpty {
            summary = serverSummary
        } else if attempt.percent != nil {
            let percent = NSDecimalNumber(decimal: attempt.percent ?? 0).intValue
            summary = "Результат: \(percent)%"
        } else if attempt.statusRaw == AttemptStatus.expired.rawValue {
            summary = "Время попытки истекло. Ответы сохранены на устройстве и будут отправлены на сервер."
        } else {
            summary = "Попытка сохранена на устройстве. Баллы, процент и оценку выставит сервер после синхронизации."
        }
        return TestResult(
            id: attempt.id,
            percent: attempt.percent.map { NSDecimalNumber(decimal: $0).doubleValue },
            earnedPoints: attempt.earnedPoints.map { NSDecimalNumber(decimal: $0).doubleValue },
            maxPoints: attempt.maxPoints.map { NSDecimalNumber(decimal: $0).doubleValue },
            gradeCode: attempt.gradeCode,
            needsReview: attempt.needsReview,
            aiFeedback: summary,
            completedAt: completedAt,
            breakdowns: breakdowns,
            messages: fetchDialogMessages(attemptId: attemptId)
        )
    }
    
    // Отмечает попытку и её сообщения как синхронизированные.
    func markAttemptSynced(attemptId: UUID) {
        guard let attempt = fetchAttempt(withId: attemptId), attempt.syncedAt != nil else { return }
        attempt.syncStateRaw = SyncState.synced.rawValue
        for msg in attempt.messages {
            msg.syncStateRaw = SyncState.synced.rawValue
        }
        try? context.save()
    }
    
    // Переводит попытку в проверку и чистит старые сообщения.
    func beginAttemptGrading(attemptId: UUID) -> Bool {
        guard let attempt = fetchAttempt(withId: attemptId),
              attempt.statusRaw == AttemptStatus.inProgress.rawValue
                || attempt.statusRaw == AttemptStatus.submitted.rawValue
                || attempt.statusRaw == AttemptStatus.grading.rawValue else { return false }
        attempt.statusRaw = AttemptStatus.grading.rawValue
        for message in attempt.messages {
            context.delete(message)
        }
        attempt.messages.removeAll()
        try? context.save()
        return true
    }

    // Завершает попытку локально. Оценку после синхронизации выставит сервер.
    @discardableResult
    func finalizeAttempt(
        attemptId: UUID,
        assessment: Subject,
        now: Date = Date()
    ) -> Bool {
        guard let attempt = fetchAttempt(withId: attemptId) else { return false }
        guard attempt.statusRaw == AttemptStatus.inProgress.rawValue
            || attempt.statusRaw == AttemptStatus.submitted.rawValue
            || attempt.statusRaw == AttemptStatus.grading.rawValue else { return false }
        let questions = attempt.questions.sorted { $0.position < $1.position }
        let expired = attempt.expiresAt < now
        attempt.statusRaw = expired ? AttemptStatus.expired.rawValue : AttemptStatus.graded.rawValue
        attempt.submittedAt = attempt.submittedAt ?? now
        attempt.finishedAt = now
        attempt.durationSeconds = max(0, Int(now.timeIntervalSince(attempt.startedAt)))
        attempt.maxPoints = questions.reduce(Decimal.zero) { $0 + $1.maxScoreSnapshot }
        attempt.earnedPoints = nil
        attempt.percent = nil
        attempt.gradeCode = nil
        attempt.needsReview = true
        attempt.summaryFeedback = nil
        attempt.syncStateRaw = SyncState.pending.rawValue
        attempt.localUpdatedAt = now

        for message in attempt.messages {
            context.delete(message)
        }
        attempt.messages.removeAll()
        var sequence = 1
        for q in questions {
            let answer = q.answerText
            let trimmed = answer.trimmingCharacters(in: .whitespacesAndNewlines)
            let skipped = q.answerStatusRaw == AnswerStatus.skipped.rawValue
            let hasAnswer = !trimmed.isEmpty
            let feedback: String
            if !hasAnswer && skipped {
                feedback = "Вопрос пропущен"
            } else if !hasAnswer {
                feedback = "Ответ не дан"
            } else {
                feedback = "Ожидает проверки"
            }
            q.answerStatusRaw = skipped
                ? AnswerStatus.skipped.rawValue
                : (hasAnswer ? AnswerStatus.submitted.rawValue : AnswerStatus.notAnswered.rawValue)
            q.earnedScore = hasAnswer ? nil : 0
            q.feedback = feedback
            q.needsReview = hasAnswer
            q.localUpdatedAt = now

            let questionMessage = OutboxDialogMessageEntity(
                userId: attempt.userId,
                questionId: q.questionId,
                sequence: sequence,
                role: .assistant,
                messageType: .question,
                content: q.questionTextSnapshot,
                createdAt: now
            )
            sequence += 1
            let answerMessage = OutboxDialogMessageEntity(
                userId: attempt.userId,
                questionId: q.questionId,
                sequence: sequence,
                role: .user,
                messageType: .answer,
                content: skipped || !hasAnswer ? "" : trimmed,
                createdAt: now
            )
            if skipped {
                answerMessage.metadataJSON = try? JSONEncoder().encode(["skipped": true])
            }
            sequence += 1
            let feedbackMessage = OutboxDialogMessageEntity(
                userId: attempt.userId,
                questionId: q.questionId,
                sequence: sequence,
                role: .assistant,
                messageType: .feedback,
                content: feedback,
                createdAt: now
            )
            sequence += 1
            questionMessage.attempt = attempt
            answerMessage.attempt = attempt
            feedbackMessage.attempt = attempt
            attempt.messages.append(contentsOf: [questionMessage, answerMessage, feedbackMessage])
        }
        let maxPointsValue = NSDecimalNumber(decimal: attempt.maxPoints ?? 0).doubleValue
        recordEvent(
            attempt: attempt,
            type: expired ? .expired : .submitted,
            payload: ["maxPoints": maxPointsValue],
            at: now
        )
        try? context.save()
        return true
    }

    // Применяет ответ сервера, не стирая локальную историю.
    func applyServerAttempt(attemptId: UUID, server: AttemptDto) {
        guard let attempt = fetchAttempt(withId: attemptId) else { return }
        let now = Date()
        attempt.earnedPoints = server.earnedPoints.map { Decimal($0) } ?? attempt.earnedPoints
        attempt.maxPoints = server.maxPoints.map { Decimal($0) } ?? attempt.maxPoints
        attempt.percent = server.percent.map { Decimal($0) } ?? attempt.percent
        attempt.gradeCode = server.gradeCode ?? attempt.gradeCode
        let serverQuestions = server.attemptQuestions
        // Нужна ли ручная проверка, решает сервер.
        attempt.needsReview = (server.needsReview ?? false) || server.percent == nil
        // Сопоставляем вопросы по позиции, ответы остаются локальными.
        let byPosition = Dictionary(serverQuestions.map { ($0.position, $0) }, uniquingKeysWith: { _, last in last })
        if !byPosition.isEmpty {
            for q in attempt.questions {
                guard let item = byPosition[q.position] else { continue }
                let hasAnswer = !q.answerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                let isSkipped = q.answerStatusRaw == AnswerStatus.skipped.rawValue
                let serverFeedback = item.feedback.flatMap {
                    $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : $0
                }
                let feedback: String
                if let serverFeedback {
                    feedback = serverFeedback
                } else if !hasAnswer && isSkipped {
                    feedback = "Вопрос пропущен"
                } else if !hasAnswer {
                    feedback = "Ответ не дан"
                } else {
                    feedback = "Ожидает проверки"
                }
                let maxScore = NSDecimalNumber(decimal: q.maxScoreSnapshot).doubleValue
                let serverScore = item.score.map { min(max($0, 0), maxScore) }
                // Без серверного балла ответ остаётся на проверке.
                q.earnedScore = serverScore.map { Decimal($0) } ?? (hasAnswer ? nil : 0)
                q.feedback = feedback
                q.needsReview = hasAnswer && (serverScore == nil || serverFeedback == nil)
                q.localUpdatedAt = now
                for message in attempt.messages
                where message.questionId == q.questionId
                    && message.messageTypeRaw == MessageType.feedback.rawValue {
                    message.content = feedback
                }
            }
        }
        attempt.syncedAt = now
        attempt.syncStateRaw = SyncState.synced.rawValue
        attempt.localUpdatedAt = now
        for message in attempt.messages {
            message.syncStateRaw = SyncState.synced.rawValue
        }
        try? context.save()
    }

    // Отмечает событие проверки после загрузки на сервер.
    func recordGradedEvent(attemptId: UUID, at: Date = Date()) {
        guard let attempt = fetchAttempt(withId: attemptId) else { return }
        recordEvent(
            attempt: attempt,
            type: .graded,
            payload: [
                "earnedPoints": NSDecimalNumber(decimal: attempt.earnedPoints ?? 0).doubleValue,
                "maxPoints": NSDecimalNumber(decimal: attempt.maxPoints ?? 0).doubleValue,
                "gradeCode": attempt.gradeCode ?? ""
            ],
            at: at
        )
        try? context.save()
    }

    // Очищает локальный кэш при выходе из аккаунта.
    func clearAllUserData() {
        try? context.delete(model: CachedUserEntity.self)
        try? context.delete(model: CachedAttemptEntity.self)
        try? context.delete(model: CachedSubjectEntity.self)
        try? context.delete(model: CachedDirectionEntity.self)
        try? context.save()
    }
}
