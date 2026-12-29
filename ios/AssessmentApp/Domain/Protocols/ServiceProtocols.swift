import Foundation

// Авторизация и управление профилем.
protocol AuthServiceProtocol {
    // Вход по email и паролю.
    func login(email: String, password: String) async throws
    // Начинает регистрацию.
    func register(fullName: String, email: String, password: String, directionId: UUID?, consent: Bool) async throws
    // Подтверждает код из письма.
    func verifyEmailCode(email: String, code: String) async throws -> UserProfile
    // Удаляет аккаунт.
    func deleteAccount() async throws
}

// Предметы и материалы для студента.
protocol SubjectServiceProtocol {
    // Загружает список предметов.
    func fetchSubjects() async throws -> [Subject]
    // Загружает материалы предмета.
    func fetchMaterials(for subjectId: UUID) async throws -> [StudyMaterial]
}

// Локальное прохождение теста и синхронизация попыток.
struct StartedTestSession {
    let attemptId: UUID
    let questions: [TestQuestion]
    let expiresAt: Date?
}

protocol TestSessionServiceProtocol {
    // Создаёт локальную попытку или восстанавливает активную.
    func startTest(subject: Subject) async throws -> StartedTestSession
    // Сохраняет снимок ответов и пытается отправить попытку на сервер.
    func finishTest(attemptId: UUID, expired: Bool) async throws -> TestResult
    // Отправляет все незавершённые снимки.
    func uploadPendingAttempts() async
}

// Преподаватель и админ.
protocol AdminServiceProtocol {
    // Активные модели ИИ.
    func fetchAvailableModels() async throws -> [String]
    // Сохраняет настройки предмета.
    func updateSubjectSettings(_ subject: Subject) async throws
    // Загружает материал.
    func uploadMaterial(subjectId: UUID, title: String, fileType: String) async throws -> StudyMaterial
    // Удаляет материал.
    func deleteMaterial(materialId: UUID) async throws
    // Попытки студентов.
    func fetchStudentResults(subjectId: UUID?) async throws -> [StudentAttemptRecord]
    
    // Только для администратора.
    // Создаёт предмет.
    func createSubject(title: String, description: String) async throws -> Subject
    // Удаляет предмет.
    func deleteSubject(subjectId: UUID) async throws
    // Список пользователей.
    func fetchAllUsers() async throws -> [UserProfile]
    // Создаёт пользователя.
    func addUser(fullName: String, email: String, direction: String, role: UserRole) async throws -> UserProfile
    // Удаляет пользователя.
    func deleteUser(userId: UUID) async throws
}

// Учебный материал.
struct StudyMaterial: Identifiable, Codable {
    let id: UUID
    let title: String
    let fileType: String
    let urlString: String
    var assessmentId: UUID? = nil
}

// Состояние проверки ключевого пункта. unknown — результата ещё нет.
enum PointReviewStatus: String, Codable, CaseIterable {
    case full
    case partial
    case none
    case unknown
    
    // Читает статус с сервера, неизвестное значение даёт nil.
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

// Нормализованный ключевой пункт ответа для отображения.
struct QuestionPointReview: Identifiable, Codable, Hashable {
    let position: Int
    let text: String
    // Вес пункта из конфигурации вопроса.
    let weight: Double
    let status: PointReviewStatus
    let evidence: String?
    
    var id: Int { position }
    var isAccepted: Bool { status.isAccepted }
    var isEvaluated: Bool { status.isEvaluated }
    
    // Сопоставляет пункты с результатами проверки, без результата ставит unknown.
    static func normalize(
        points: [PointReviewPointInput],
        results: [PointReviewResultInput]
    ) -> [QuestionPointReview] {
        let resultsByPosition = Dictionary(
            results.map { ($0.position, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        // Позиция — ключ сопоставления и id для SwiftUI, свободный номер подбираем сами.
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

// Пункт из конфигурации вопроса до сопоставления с результатом.
struct PointReviewPointInput {
    let position: Int?
    let text: String
    let weight: Double?
}

// Результат проверки одного пункта из point_results.
struct PointReviewResultInput {
    let position: Int
    let status: String?
    let evidence: String?
}

// Разбор одного вопроса в результате попытки.
struct QuestionResultBreakdown: Identifiable, Codable {
    let id: UUID
    let position: Int
    let questionText: String
    let userAnswer: String
    // Балл от сервера, nil пока вопрос не проверен.
    let earnedScore: Double?
    let maxScore: Double
    let feedback: String?
    // Проверка ключевых пунктов, пусто если сервер их не присылал.
    let pointReviews: [QuestionPointReview]
    
    // Создаёт разбор вопроса.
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
    
    // Возвращает копию с другой проверкой пунктов.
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
    
    // Старые кэши без pointReviews читаем как пустой список.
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

// Результат попытки. Оценки приходят с сервера, клиент их только показывает.
struct TestResult: Identifiable, Codable {
    let id: UUID
    // Процент с сервера, nil пока оценка не выставлена.
    let percent: Double?
    let earnedPoints: Double?
    let maxPoints: Double?
    let gradeCode: String?
    let needsReview: Bool
    let aiFeedback: String
    let completedAt: Date
    let breakdowns: [QuestionResultBreakdown]
    // Лог диалога, включая восстановленный из локальной очереди.
    let messages: [ChatLogMessage]
    
    // Создаёт результат попытки.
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

// Карточка попытки с разбором и логом для преподавателя.
struct AttemptDetail {
    let record: StudentAttemptRecord
    let breakdowns: [QuestionResultBreakdown]
    let messages: [ChatLogMessage]
}
