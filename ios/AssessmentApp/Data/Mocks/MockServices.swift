import Foundation

final class MockAuthService: AuthServiceProtocol {
    private var pendingUser: UserProfile?
    
    func login(email: String, password: String) async throws {
        try await Task.sleep(for: .milliseconds(400))
        guard password.count >= 4 else {
            throw NSError(domain: "Auth", code: 400, userInfo: [NSLocalizedDescriptionKey: "Пароль должен содержать минимум 4 символа"])
        }
        pendingUser = UserProfile(
            id: UUID(),
            fullName: "Иванов Иван Иванович",
            email: email,
            isEmailVerified: false,
            direction: OrganizationBrand.current.availableDirections.first ?? "",
            role: .studentOrEmployee
        )
    }
    
    func register(fullName: String, email: String, password: String, direction: String) async throws {
        try await Task.sleep(for: .milliseconds(400))
        guard password.count >= 4 else {
            throw NSError(domain: "Auth", code: 400, userInfo: [NSLocalizedDescriptionKey: "Пароль должен содержать минимум 4 символа"])
        }
        pendingUser = UserProfile(
            id: UUID(),
            fullName: fullName,
            email: email,
            isEmailVerified: false,
            direction: direction,
            role: .studentOrEmployee
        )
    }
    
    func verifyEmailCode(email: String, code: String) async throws -> UserProfile {
        try await Task.sleep(for: .milliseconds(400))
        guard code.count == 4 else {
            throw NSError(domain: "Auth", code: 400, userInfo: [NSLocalizedDescriptionKey: "Неверный код подтверждения (введите любые 4 цифры)"])
        }
        var user = pendingUser ?? UserProfile(
            id: UUID(),
            fullName: "Студент Кафедры ВТ",
            email: email,
            isEmailVerified: true,
            direction: OrganizationBrand.current.availableDirections.first ?? "",
            role: .studentOrEmployee
        )
        user.isEmailVerified = true
        return user
    }
    
    func deleteAccount() async throws {
        try await Task.sleep(for: .milliseconds(400))
        pendingUser = nil
    }
}

final class MockAssessmentService: SubjectServiceProtocol, TestSessionServiceProtocol, AdminServiceProtocol {
    static let shared = MockAssessmentService()
    
    // Постоянные UUID для предметов и вопросов, чтобы черновики переживали перезапуск приложения
    private static let subject1Id = UUID(uuidString: "11111111-1111-1111-1111-111111111111")!
    private static let subject2Id = UUID(uuidString: "22222222-2222-2222-2222-222222222222")!
    
    private var subjects: [Subject] = [
        Subject(
            id: subject1Id,
            title: "Тестирование программного обеспечения",
            description: "Зачет по дисциплине: виды тестирования, тест-дизайн, модульное и интеграционное тестирование.",
            deadline: Calendar.current.date(byAdding: .day, value: 3, to: Date()),
            availableFrom: Date(),
            timeLimitMinutes: 20,
            totalQuestions: 4,
            completedAttempts: 1,
            bestScore: 85,
            selectedModel: "GPT-4o / GigaChat-Pro",
            systemPrompt: "Ты строгий преподаватель кафедры ВТ. Задавай уточняющие вопросы по тест-дизайну и оценивай глубину понимания."
        ),
        Subject(
            id: subject2Id,
            title: "АМПС (Экзамен)",
            description: "Архитектура микропроцессорных систем: прерывания, конвейеризация, организация кэш-памяти.",
            deadline: Calendar.current.date(byAdding: .day, value: 7, to: Date()),
            availableFrom: Date(),
            timeLimitMinutes: 30,
            totalQuestions: 4,
            completedAttempts: 0,
            bestScore: nil,
            selectedModel: "YandexGPT Pro 4",
            systemPrompt: "Проверяй знание регистров, прерываний и архитектуры шины данных. Не принимай поверхностные ответы."
        )
    ]
    
    private var users: [UserProfile] = [
        UserProfile(id: UUID(), fullName: "Петров Алексей Сергеевич", email: "petrov@edu.ru", isEmailVerified: true, direction: "09.03.01 Информатика и вычислительная техника", role: .studentOrEmployee),
        UserProfile(id: UUID(), fullName: "Смирнова Елена Викторовна", email: "smirnova@edu.ru", isEmailVerified: true, direction: "09.03.04 Программная инженерия", role: .studentOrEmployee),
        UserProfile(id: UUID(), fullName: "Игонин Дмитрий Андреевич", email: "igonin@edu.ru", isEmailVerified: true, direction: "Кафедра ВТ", role: .teacherOrStaff)
    ]
    
    func fetchSubjects() async throws -> [Subject] {
        try await Task.sleep(for: .milliseconds(200))
        return subjects
    }
    
    func fetchMaterials(for subjectId: UUID) async throws -> [StudyMaterial] {
        return [
            StudyMaterial(id: UUID(), title: "Конспект лекций (Модуль 1–3)", fileType: "PDF", urlString: "https://example.com/lectures.pdf"),
            StudyMaterial(id: UUID(), title: "Методические указания к сдаче", fileType: "DOCX", urlString: "https://example.com/guide.docx")
        ]
    }
    
    func startTest(subjectId: UUID) async throws -> [TestQuestion] {
        try await Task.sleep(for: .milliseconds(200))
        return [
            TestQuestion(id: UUID(uuidString: "00000001-0000-0000-0000-000000000001")!, number: 1, text: "В чем ключевое отличие верификации от валидации в процессе разработки ПО?", userAnswer: "", status: .unanswered),
            TestQuestion(id: UUID(uuidString: "00000002-0000-0000-0000-000000000002")!, number: 2, text: "Объясните принцип работы техники граничных значений при составлении тест-кейсов.", userAnswer: "", status: .unanswered),
            TestQuestion(id: UUID(uuidString: "00000003-0000-0000-0000-000000000003")!, number: 3, text: "Что такое пирамида тестирования и почему модульных тестов должно быть больше, чем E2E?", userAnswer: "", status: .unanswered),
            TestQuestion(id: UUID(uuidString: "00000004-0000-0000-0000-000000000004")!, number: 4, text: "Как регрессионное тестирование помогает при рефакторинге легаси-кода?", userAnswer: "", status: .unanswered)
        ]
    }
    
    func submitAnswer(questionId: UUID, answer: String) async throws -> ChatLogMessage {
        try await Task.sleep(for: .milliseconds(400))
        return ChatLogMessage(
            id: UUID(),
            questionId: questionId,
            sender: .aiModel,
            text: "Ответ принят и залогирован. Хорошо раскрыта суть понятия; уточните при случае, как это применяется на практике в CI/CD.",
            timestamp: Date()
        )
    }
    
    func skipQuestion(questionId: UUID) async throws {}
    
    func finishTest(subjectId: UUID, answers: [TestQuestion]) async throws -> TestResult {
        try await Task.sleep(for: .milliseconds(300))
        let answeredCount = answers.filter { $0.status == .answered }.count
        let score = Int((Double(answeredCount) / Double(max(answers.count, 1))) * 100)
        return TestResult(
            id: UUID(),
            score: score,
            maxScore: 100,
            aiFeedback: "Вы ответили на \(answeredCount) из \(answers.count) вопросов. Диалог с моделью успешно сохранен в систему кафедры.",
            completedAt: Date()
        )
    }
    
    // MARK: - AdminServiceProtocol
    
    func fetchAvailableModels() async throws -> [String] {
        return ["GPT-4o / GigaChat-Pro", "YandexGPT Pro 4", "Qwen 2.5 72B (Локальный сервер)", "Llama 3.3 70B"]
    }
    
    func updateSubjectSettings(_ subject: Subject) async throws {
        if let idx = subjects.firstIndex(where: { $0.id == subject.id }) {
            subjects[idx] = subject
        }
    }
    
    func uploadMaterial(subjectId: UUID, title: String, fileType: String) async throws -> StudyMaterial {
        return StudyMaterial(id: UUID(), title: title, fileType: fileType, urlString: "https://example.com/\(title)")
    }
    
    func deleteMaterial(materialId: UUID) async throws {}
    
    func fetchStudentResults(subjectId: UUID?) async throws -> [StudentAttemptRecord] {
        return [
            StudentAttemptRecord(
                id: UUID(),
                studentName: "Петров Алексей Сергеевич",
                direction: "09.03.01 ИВТ",
                subjectTitle: "Тестирование программного обеспечения",
                score: 92,
                completedAt: Date().addingTimeInterval(-3600),
                dialogSummary: "Ответил на 4/4 вопросов. Уверенно объяснил пирамиду тестирования и техники тест-дизайна."
            ),
            StudentAttemptRecord(
                id: UUID(),
                studentName: "Смирнова Елена Викторовна",
                direction: "09.03.04 Программная инженерия",
                subjectTitle: "АМПС (Экзамен)",
                score: 74,
                completedAt: Date().addingTimeInterval(-86400),
                dialogSummary: "Ответила на 3/4 вопросов. Затруднилась с вопросом про когерентность кэш-памяти."
            )
        ]
    }
    
    func createSubject(title: String, description: String) async throws -> Subject {
        let newSubject = Subject(
            id: UUID(),
            title: title,
            description: description,
            deadline: Calendar.current.date(byAdding: .day, value: 14, to: Date()),
            availableFrom: Date(),
            timeLimitMinutes: 25,
            totalQuestions: 4,
            completedAttempts: 0,
            bestScore: nil,
            selectedModel: "GPT-4o / GigaChat-Pro",
            systemPrompt: "Оценивай ответы студента объективно по 100-балльной шкале."
        )
        subjects.append(newSubject)
        return newSubject
    }
    
    func deleteSubject(subjectId: UUID) async throws {
        subjects.removeAll { $0.id == subjectId }
    }
    
    func fetchAllUsers() async throws -> [UserProfile] {
        return users
    }
    
    func addUser(fullName: String, email: String, direction: String, role: UserRole) async throws -> UserProfile {
        let user = UserProfile(id: UUID(), fullName: fullName, email: email, isEmailVerified: true, direction: direction, role: role)
        users.append(user)
        return user
    }
    
    func deleteUser(userId: UUID) async throws {
        users.removeAll { $0.id == userId }
    }
}
