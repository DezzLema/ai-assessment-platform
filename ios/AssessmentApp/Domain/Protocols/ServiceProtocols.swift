import Foundation

// 1. Сервис авторизации и управления профилем
protocol AuthServiceProtocol {
    func login(email: String, password: String) async throws
    func register(fullName: String, email: String, password: String, directionId: UUID?, consent: Bool) async throws
    func verifyEmailCode(email: String, code: String) async throws -> UserProfile
    func deleteAccount() async throws
}

// 2. Сервис предметов и статистики (для студента)
protocol SubjectServiceProtocol {
    func fetchSubjects() async throws -> [Subject]
    func fetchMaterials(for subjectId: UUID) async throws -> [StudyMaterial]
}

// 3. Сервис локального прохождения тестирования и синхронизации попыток
struct StartedTestSession {
    let attemptId: UUID
    let questions: [TestQuestion]
    let expiresAt: Date?
}

protocol TestSessionServiceProtocol {
    /// Создаёт локальную попытку или восстанавливает активную. Вопросы, ответы и
    /// оценки не отправляются по частям: попытка целиком уходит на сервер при
    /// завершении или повтором из очереди ожидающих отправку.
    func startTest(subject: Subject) async throws -> StartedTestSession
    /// Фиксирует снимок ответов локально и пытается отправить попытку на сервер.
    /// Если связи нет, возвращает локальный результат с признаком pending.
    func finishTest(attemptId: UUID, expired: Bool) async throws -> TestResult
    /// Повторяет отправку всех незавершённых синхронизаций для текущего пользователя.
    func uploadPendingAttempts() async
}

// 4. Сервис Препода и Админа
protocol AdminServiceProtocol {
    func fetchAvailableModels() async throws -> [String]
    func updateSubjectSettings(_ subject: Subject) async throws
    func uploadMaterial(subjectId: UUID, title: String, fileType: String) async throws -> StudyMaterial
    func deleteMaterial(materialId: UUID) async throws
    func fetchStudentResults(subjectId: UUID?) async throws -> [StudentAttemptRecord]
    
    // Только для Админа:
    func createSubject(title: String, description: String) async throws -> Subject
    func deleteSubject(subjectId: UUID) async throws
    func fetchAllUsers() async throws -> [UserProfile]
    func addUser(fullName: String, email: String, direction: String, role: UserRole) async throws -> UserProfile
    func deleteUser(userId: UUID) async throws
}

struct StudyMaterial: Identifiable, Codable {
    let id: UUID
    let title: String
    let fileType: String
    let urlString: String
    var assessmentId: UUID? = nil
}

/// Состояние проверки ключевого пункта ответа. `unknown` — сервер ещё не
/// вернул результат или прислал нераспознанный статус; такой пункт нельзя
/// считать зачтённым.
enum PointReviewStatus: String, Codable, CaseIterable {
    case full
    case partial
    case none
    case unknown
    
    init?(serverValue: String) {
        switch serverValue.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "full":
            self = .full
        case "partial":
            self = .partial
        case "none":
            self = .none
        default:
            return nil
        }
    }
    
    var isAccepted: Bool { self == .full }
    var isEvaluated: Bool { self != .unknown }
}

/// Нормализованный ключевой пункт ответа, пригодный для отображения.
struct QuestionPointReview: Identifiable, Codable, Hashable {
    let position: Int
    let text: String
    /// Вес пункта из конфигурации вопроса; клиент не пересчитывает по нему балл.
    let weight: Double
    let status: PointReviewStatus
    let evidence: String?
    
    var id: Int { position }
    var isAccepted: Bool { status.isAccepted }
    var isEvaluated: Bool { status.isEvaluated }
    
    /// Сопоставляет пункты вопроса с результатами проверки по `position`.
    /// Пункт без результата или с нераспознанным статусом получает `unknown`;
    /// доказательство сохраняется только для валидного статуса.
    static func normalize(
        points: [PointReviewPointInput],
        results: [PointReviewResultInput]
    ) -> [QuestionPointReview] {
        let resultsByPosition = Dictionary(
            results.map { ($0.position, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        // Позиция пункта — ключ для сопоставления с проверкой и идентификатор
        // для SwiftUI. Если сервер не прислал позицию, подбираем свободный
        // номер, чтобы он не совпал с уже указанной позицией другого пункта.
        var usedPositions = Set(points.compactMap(\.position))
        return points.enumerated().map { index, point in
            let position: Int
            if let explicitPosition = point.position {
                position = explicitPosition
            } else {
                var candidate = index + 1
                while usedPositions.contains(candidate) {
                    candidate += 1
                }
                usedPositions.insert(candidate)
                position = candidate
            }
            let result = resultsByPosition[position]
            let status = result.flatMap { PointReviewStatus(serverValue: $0.status ?? "") } ?? .unknown
            let trimmedEvidence = result?.evidence?.trimmingCharacters(in: .whitespacesAndNewlines)
            let evidence: String? = status.isEvaluated && trimmedEvidence?.isEmpty == false ? trimmedEvidence : nil
            return QuestionPointReview(
                position: position,
                text: point.text,
                weight: point.weight ?? 1.0,
                status: status,
                evidence: evidence
            )
        }
    }
}

/// Пункт из конфигурации вопроса до сопоставления с результатом проверки.
struct PointReviewPointInput {
    let position: Int?
    let text: String
    let weight: Double?
}

/// Результат проверки одного пункта из `point_results`.
struct PointReviewResultInput {
    let position: Int
    let status: String?
    let evidence: String?
}

struct QuestionResultBreakdown: Identifiable, Codable {
    let id: UUID
    let position: Int
    let questionText: String
    let userAnswer: String
    /// Балл выставлен сервером; `nil` — вопрос ещё не проверен (needs_review).
    let earnedScore: Double?
    let maxScore: Double
    let feedback: String?
    /// Проверка ключевых пунктов ответа. Пустой список означает, что сервер
    /// не присылал пункты для этого вопроса (или старая закэшированная попытка).
    let pointReviews: [QuestionPointReview]
    
    init(
        id: UUID,
        position: Int,
        questionText: String,
        userAnswer: String,
        earnedScore: Double?,
        maxScore: Double,
        feedback: String?,
        pointReviews: [QuestionPointReview] = []
    ) {
        self.id = id
        self.position = position
        self.questionText = questionText
        self.userAnswer = userAnswer
        self.earnedScore = earnedScore
        self.maxScore = maxScore
        self.feedback = feedback
        self.pointReviews = pointReviews
    }
    
    func withPointReviews(_ pointReviews: [QuestionPointReview]) -> QuestionResultBreakdown {
        QuestionResultBreakdown(
            id: id,
            position: position,
            questionText: questionText,
            userAnswer: userAnswer,
            earnedScore: earnedScore,
            maxScore: maxScore,
            feedback: feedback,
            pointReviews: pointReviews
        )
    }
    
    private enum CodingKeys: String, CodingKey {
        case id
        case position
        case questionText
        case userAnswer
        case earnedScore
        case maxScore
        case feedback
        case pointReviews
    }
    
    /// Старые закэшированные разборы не содержат `pointReviews` — читаем их
    /// как пустой список, чтобы не ломать декодирование.
    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(UUID.self, forKey: .id)
        position = try container.decode(Int.self, forKey: .position)
        questionText = try container.decode(String.self, forKey: .questionText)
        userAnswer = try container.decode(String.self, forKey: .userAnswer)
        earnedScore = try container.decodeIfPresent(Double.self, forKey: .earnedScore)
        maxScore = try container.decode(Double.self, forKey: .maxScore)
        feedback = try container.decodeIfPresent(String.self, forKey: .feedback)
        pointReviews = try container.decodeIfPresent([QuestionPointReview].self, forKey: .pointReviews) ?? []
    }
}

/// Авторитетный результат попытки. Все оценки приходят с сервера
/// (docs/exam-flow.md, §4.4 / §5.2) — клиент их только отображает.
struct TestResult: Identifiable, Codable {
    let id: UUID
    /// `percent` из ответа сервера; `nil` — сервер ещё не выставил оценку.
    let percent: Double?
    let earnedPoints: Double?
    let maxPoints: Double?
    let gradeCode: String?
    let needsReview: Bool
    let aiFeedback: String
    let completedAt: Date
    let breakdowns: [QuestionResultBreakdown]
    /// Лог диалога (вопрос / ответ / комментарий ИИ), включая восстановленный
    /// из локальной очереди после перезапуска приложения.
    let messages: [ChatLogMessage]
    
    init(
        id: UUID,
        percent: Double? = nil,
        earnedPoints: Double? = nil,
        maxPoints: Double? = nil,
        gradeCode: String? = nil,
        needsReview: Bool = false,
        aiFeedback: String,
        completedAt: Date,
        breakdowns: [QuestionResultBreakdown] = [],
        messages: [ChatLogMessage] = []
    ) {
        self.id = id
        self.percent = percent
        self.earnedPoints = earnedPoints
        self.maxPoints = maxPoints
        self.gradeCode = gradeCode
        self.needsReview = needsReview
        self.aiFeedback = aiFeedback
        self.completedAt = completedAt
        self.breakdowns = breakdowns
        self.messages = messages
    }
}

/// Карточка попытки для преподавателя/админа: снимок с сервера + лог диалога.
struct AttemptDetail {
    let record: StudentAttemptRecord
    let breakdowns: [QuestionResultBreakdown]
    let messages: [ChatLogMessage]
}
