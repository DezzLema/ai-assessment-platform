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
