import Foundation

// 1. Сервис авторизации и управления профилем
protocol AuthServiceProtocol {
    func login(email: String, password: String) async throws
    func register(fullName: String, email: String, password: String, direction: String) async throws
    func verifyEmailCode(email: String, code: String) async throws -> UserProfile
    func deleteAccount() async throws
}

// 2. Сервис предметов и статистики (для студента)
protocol SubjectServiceProtocol {
    func fetchSubjects() async throws -> [Subject]
    func fetchMaterials(for subjectId: UUID) async throws -> [StudyMaterial]
}

// 3. Сервис прохождения тестирования и диалога с LLM
protocol TestSessionServiceProtocol {
    func startTest(subjectId: UUID) async throws -> [TestQuestion]
    func submitAnswer(questionId: UUID, answer: String) async throws -> ChatLogMessage
    func skipQuestion(questionId: UUID) async throws
    func finishTest(subjectId: UUID, answers: [TestQuestion]) async throws -> TestResult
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

struct TestResult: Identifiable, Codable {
    let id: UUID
    let score: Int
    let maxScore: Int
    let aiFeedback: String
    let completedAt: Date
}
