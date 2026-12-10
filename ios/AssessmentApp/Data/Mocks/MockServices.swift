#if DEBUG
import Foundation

// Заглушки только для SwiftUI Preview и тестов. Боевые экраны всегда получают
// Remote*-сервисы (AssessmentAppApp → AuthViewModel, ContentView → DashboardViewModel,
// AdminPanelView → AdminViewModel, TestSessionView → TestSessionViewModel).
// Не подключайте Mock*-сервисы в продовые вьюмодели: данные должны идти в /api/mobile.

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
            email: email.lowercased(),
            isEmailVerified: false,
            directionId: nil,
            directionTitle: OrganizationBrand.current.availableDirections.first ?? "",
            role: .student,
            status: .active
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
            email: email.lowercased(),
            isEmailVerified: false,
            directionId: nil,
            directionTitle: direction,
            role: .student,
            status: .active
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
            email: email.lowercased(),
            isEmailVerified: true,
            directionId: nil,
            directionTitle: OrganizationBrand.current.availableDirections.first ?? "",
            role: .student,
            status: .active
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
    
    private static let subject1Id = UUID(uuidString: "11111111-1111-1111-1111-111111111111")!
    private static let subject2Id = UUID(uuidString: "22222222-2222-2222-2222-222222222222")!
    
    private var subjects: [Subject] = [
        Subject(
            id: subject1Id,
            assessmentId: UUID(uuidString: "aaaa1111-1111-1111-1111-111111111111"),
            code: "SW-TEST",
            title: "Тестирование программного обеспечения",
            description: "Зачет по дисциплине: виды тестирования, тест-дизайн, модульное и интеграционное тестирование.",
            status: .published,
            availableFrom: Date(),
            deadline: Calendar.current.date(byAdding: .day, value: 3, to: Date()),
            timeLimitMinutes: 20,
            totalQuestions: 4,
            maxAttempts: nil,
            passingScore: 60.0,
            timezone: "Europe/Samara",
            shuffleQuestions: true,
            showResultsImmediately: true,
            completedAttempts: 1,
            bestScore: 85,
            selectedModel: "GPT-4o / GigaChat-Pro",
            systemPrompt: "Ты строгий преподаватель кафедры ВТ. Задавай уточняющие вопросы по тест-дизайну и оценивай глубину понимания."
        ),
        Subject(
            id: subject2Id,
            assessmentId: UUID(uuidString: "aaaa2222-2222-2222-2222-222222222222"),
            code: "AMPS-EXAM",
            title: "АМПС (Экзамен)",
            description: "Архитектура микропроцессорных систем: прерывания, конвейеризация, организация кэш-памяти.",
            status: .published,
            availableFrom: Date(),
            deadline: Calendar.current.date(byAdding: .day, value: 7, to: Date()),
            timeLimitMinutes: 30,
            totalQuestions: 4,
            maxAttempts: 2,
            passingScore: 60.0,
            timezone: "Europe/Samara",
            shuffleQuestions: true,
            showResultsImmediately: true,
            completedAttempts: 0,
            bestScore: nil,
            selectedModel: "YandexGPT Pro 4",
            systemPrompt: "Проверяй знание регистров, прерываний и архитектуры шины данных. Не принимай поверхностные ответы."
        )
    ]
    
    private var users: [UserProfile] = [
        UserProfile(
            id: UUID(),
            fullName: "Петров Алексей Сергеевич",
            email: "petrov@edu.ru",
            isEmailVerified: true,
            directionId: nil,
            directionTitle: "09.03.01 Информатика и вычислительная техника",
            role: .student,
            status: .active
        ),
        UserProfile(
            id: UUID(),
            fullName: "Смирнова Елена Викторовна",
            email: "smirnova@edu.ru",
            isEmailVerified: true,
            directionId: nil,
            directionTitle: "09.03.04 Программная инженерия",
            role: .student,
            status: .active
        ),
        UserProfile(
            id: UUID(),
            fullName: "Игонин Дмитрий Андреевич",
            email: "igonin@edu.ru",
            isEmailVerified: true,
            directionId: nil,
            directionTitle: "Кафедра ВТ",
            role: .teacher,
            status: .active
        )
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
    
    func startTest(subject: Subject) async throws -> [TestQuestion] {
        try await Task.sleep(for: .milliseconds(200))
        var bank = [
            TestQuestion(
                id: UUID(uuidString: "00000001-0000-0000-0000-000000000001")!,
                subjectId: subject.id,
                number: 1,
                text: "В чем ключевое отличие верификации от валидации в процессе разработки ПО?",
                type: .open,
                maxScore: 1.0,
                explanation: nil,
                points: [],
                userAnswer: "",
                answerFormat: .text,
                status: .notAnswered
            ),
            TestQuestion(
                id: UUID(uuidString: "00000002-0000-0000-0000-000000000002")!,
                subjectId: subject.id,
                number: 2,
                text: "Объясните принцип работы техники граничных значений при составлении тест-кейсов.",
                type: .open,
                maxScore: 1.0,
                explanation: nil,
                points: [],
                userAnswer: "",
                answerFormat: .text,
                status: .notAnswered
            ),
            TestQuestion(
                id: UUID(uuidString: "00000003-0000-0000-0000-000000000003")!,
                subjectId: subject.id,
                number: 3,
                text: "Что такое пирамида тестирования и почему модульных тестов должно быть больше, чем E2E?",
                type: .open,
                maxScore: 1.0,
                explanation: nil,
                points: [],
                userAnswer: "",
                answerFormat: .text,
                status: .notAnswered
            ),
            TestQuestion(
                id: UUID(uuidString: "00000004-0000-0000-0000-000000000004")!,
                subjectId: subject.id,
                number: 4,
                text: "Как регрессионное тестирование помогает при рефакторинге легаси-кода?",
                type: .open,
                maxScore: 1.0,
                explanation: nil,
                points: [],
                userAnswer: "",
                answerFormat: .text,
                status: .notAnswered
            )
        ]
        
        // Те же правила, что и в боевом сервисе: перемешать и взять questions_count.
        if subject.shuffleQuestions {
            bank.shuffle()
        }
        let requested = subject.totalQuestions > 0 ? min(subject.totalQuestions, bank.count) : bank.count
        return Array(bank.prefix(requested)).enumerated().map { idx, question in
            TestQuestion(
                id: question.id,
                subjectId: question.subjectId ?? subject.id,
                number: idx + 1,
                text: question.text,
                type: question.type,
                maxScore: question.maxScore,
                explanation: question.explanation,
                points: question.points,
                userAnswer: "",
                answerFormat: .text,
                status: .notAnswered
            )
        }
    }
    
    func submitAnswer(questionId: UUID, answer: String) async throws -> ChatLogMessage {
        try await Task.sleep(for: .milliseconds(400))
        return ChatLogMessage(
            id: UUID(),
            attemptId: nil,
            questionId: questionId,
            sequence: 2,
            role: .assistant,
            messageType: .feedback,
            text: "Ответ принят и залогирован. Хорошо раскрыта суть понятия; уточните при случае, как это применяется на практике в CI/CD.",
            contentFormat: .text,
            timestamp: Date()
        )
    }
    
    func skipQuestion(questionId: UUID) async throws {}
    
    func finishTest(subjectId: UUID, answers: [TestQuestion]) async throws -> TestResult {
        try await Task.sleep(for: .milliseconds(300))
        let answeredCount = answers.filter { $0.status == .submitted }.count
        let score = Int((Double(answeredCount) / Double(max(answers.count, 1))) * 100)
        return TestResult(
            id: UUID(),
            percent: Double(score),
            aiFeedback: "Вы ответили на \(answeredCount) из \(answers.count) вопросов. Диалог с моделью успешно сохранен в систему.",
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
                userId: nil,
                studentName: "Петров Алексей Сергеевич",
                direction: "09.03.01 ИВТ",
                subjectId: MockAssessmentService.subject1Id,
                subjectTitle: "Тестирование программного обеспечения",
                attemptNumber: 1,
                status: .graded,
                earnedPoints: 3.68,
                maxPoints: 4.0,
                score: 92,
                gradeCode: OrganizationBrand.current == .ritg ? "A" : "5",
                needsReview: false,
                startedAt: Date().addingTimeInterval(-4200),
                completedAt: Date().addingTimeInterval(-3600),
                dialogSummary: "Ответил на 4/4 вопросов. Уверенно объяснил пирамиду тестирования и техники тест-дизайна."
            ),
            StudentAttemptRecord(
                id: UUID(),
                userId: nil,
                studentName: "Смирнова Елена Викторовна",
                direction: "09.03.04 Программная инженерия",
                subjectId: MockAssessmentService.subject2Id,
                subjectTitle: "АМПС (Экзамен)",
                attemptNumber: 1,
                status: .graded,
                earnedPoints: 2.96,
                maxPoints: 4.0,
                score: 74,
                gradeCode: OrganizationBrand.current == .ritg ? "B" : "4",
                needsReview: false,
                startedAt: Date().addingTimeInterval(-87600),
                completedAt: Date().addingTimeInterval(-86400),
                dialogSummary: "Ответила на 3/4 вопросов. Затруднилась с вопросом про когерентность кэш-памяти."
            )
        ]
    }
    
    func createSubject(title: String, description: String) async throws -> Subject {
        let newSubject = Subject(
            id: UUID(),
            assessmentId: UUID(),
            code: nil,
            title: title,
            description: description,
            status: .published,
            availableFrom: Date(),
            deadline: Calendar.current.date(byAdding: .day, value: 14, to: Date()),
            timeLimitMinutes: 25,
            totalQuestions: 4,
            maxAttempts: nil,
            passingScore: 60.0,
            timezone: "Europe/Samara",
            shuffleQuestions: true,
            showResultsImmediately: true,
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
        let user = UserProfile(
            id: UUID(),
            fullName: fullName,
            email: email.lowercased(),
            isEmailVerified: true,
            directionId: nil,
            directionTitle: direction,
            role: role,
            status: .active
        )
        users.append(user)
        return user
    }
    
    func deleteUser(userId: UUID) async throws {
        users.removeAll { $0.id == userId }
    }
}
#endif
