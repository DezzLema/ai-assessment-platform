import Foundation

// Роли из ТЗ
enum UserRole: String, Codable, CaseIterable, Identifiable {
    case studentOrEmployee = "user" // Пользак
    case teacherOrStaff = "staff"   // Препод/Сотрудник
    case admin = "admin"            // Админ
    
    var id: String { rawValue }
    
    var displayName: String {
        switch self {
        case .studentOrEmployee: return OrganizationBrand.current.userRoleTitle
        case .teacherOrStaff: return "Преподаватель / Сотрудник"
        case .admin: return "Администратор"
        }
    }
}

// Профиль пользователя
struct UserProfile: Identifiable, Codable {
    let id: UUID
    var fullName: String            // ФИО
    var email: String               // Почта
    var isEmailVerified: Bool       // Подтверждение по коду
    var direction: String           // Направление (с возможностью выбора)
    var role: UserRole
}

// Предмет / Дисциплина (расширено настройками Препода/Админа из ТЗ)
struct Subject: Identifiable, Codable {
    let id: UUID
    var title: String
    var description: String
    var deadline: Date?
    var availableFrom: Date?        // Ограничение доступа по дате (начало)
    var timeLimitMinutes: Int
    var totalQuestions: Int
    var completedAttempts: Int
    var bestScore: Int?
    
    // Настройки LLM для Препода/Админа
    var selectedModel: String
    var systemPrompt: String
}

// Статус вопроса
enum QuestionStatus: String, Codable {
    case unanswered
    case skipped
    case answered
}

// Вопрос теста
struct TestQuestion: Identifiable, Codable {
    let id: UUID
    let number: Int
    let text: String
    var userAnswer: String
    var status: QuestionStatus
}

// Логирование диалога (вопросы и ответы пользователя и модели)
struct ChatLogMessage: Identifiable, Codable {
    let id: UUID
    let questionId: UUID
    let sender: SenderType
    let text: String
    let timestamp: Date
    
    enum SenderType: String, Codable {
        case user
        case aiModel
    }
}

// Запись о попытке сдачи студента (для просмотра результатов Преподом/Админом)
struct StudentAttemptRecord: Identifiable, Codable {
    let id: UUID
    let studentName: String
    let direction: String
    let subjectTitle: String
    let score: Int
    let completedAt: Date
    let dialogSummary: String
}
