import Foundation

// Обёртка для JSON-поля произвольной формы: объект или массив.

// Произвольное JSON-значение.
struct AnyCodable: Codable, Hashable {
    let value: Any

    init(_ value: Any) {
        self.value = value
    }

    // Читает значение любого типа.
    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            value = NSNull()
        } else if let bool = try? container.decode(Bool.self) {
            value = bool
        } else if let int = try? container.decode(Int.self) {
            value = int
        } else if let double = try? container.decode(Double.self) {
            value = double
        } else if let string = try? container.decode(String.self) {
            value = string
        } else if let array = try? container.decode([AnyCodable].self) {
            value = array.map { $0.value }
        } else if let dict = try? container.decode([String: AnyCodable].self) {
            value = dict.mapValues { $0.value }
        } else {
            value = NSNull()
        }
    }

    // Пишет значение обратно в JSON.
    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch value {
        case is NSNull:
            try container.encodeNil()
        case let bool as Bool:
            try container.encode(bool)
        case let int as Int:
            try container.encode(int)
        case let double as Double:
            try container.encode(double)
        case let string as String:
            try container.encode(string)
        case let array as [Any]:
            try container.encode(array.map { AnyCodable($0) })
        case let dict as [String: Any]:
            try container.encode(dict.mapValues { AnyCodable($0) })
        default:
            try container.encodeNil()
        }
    }

    static func == (lhs: AnyCodable, rhs: AnyCodable) -> Bool {
        String(describing: lhs.value) == String(describing: rhs.value)
    }

    func hash(into hasher: inout Hasher) {
        hasher.combine(String(describing: value))
    }
}

// Обёртки ответов и ошибок Laravel.

// Ответ API с полем data.
struct APIEnvelope<T: Decodable>: Decodable {
    let data: T
}

// Ответ с текстовым сообщением.
struct APIMessageResponse: Decodable {
    let message: String?
}

// Ошибка сервера в формате Laravel.
struct APIErrorPayload: Decodable {
    let code: String?
    let message: String?
    let details: AnyCodable?
    // Валидация Laravel приходит в errors, без неё виден только общий текст.
    let errors: [String: AnyCodable]?

    // Собирает текст ошибки из всех полей.
    var formattedDescription: String {
        var parts: [String] = []
        if let message, !message.isEmpty {
            parts.append(message)
        }
        if let dict = details?.value as? [String: Any] {
            let fieldErrors = dict.compactMap { key, val -> String? in
                // Ошибки валидации лежат во вложенном details.errors.
                if key == "errors", let nested = val as? [String: Any] {
                    return nil
                }
                if let list = val as? [String], let first = list.first {
                    return "• \(first)"
                } else if let str = val as? String {
                    return "• \(str)"
                }
                return nil
            }
            if !fieldErrors.isEmpty {
                parts.append(fieldErrors.joined(separator: "\n"))
            }
            if let nested = dict["errors"] as? [String: Any] {
                let nestedErrors = nested
                    .sorted { $0.key < $1.key }
                    .compactMap { _, value -> String? in
                        if let list = value as? [Any], let first = list.first as? String {
                            return "• \(first)"
                        }
                        return value as? String
                    }
                    .map { $0.hasPrefix("• ") ? $0 : "• \($0)" }
                if !nestedErrors.isEmpty {
                    parts.append(nestedErrors.joined(separator: "\n"))
                }
            }
        }
        if let errors, !errors.isEmpty {
            let validationErrors = errors
                .sorted { $0.key < $1.key }
                .compactMap { _, value -> String? in
                    if let list = value.value as? [Any], let first = list.first {
                        return first as? String
                    }
                    return value.value as? String
                }
                .map { "• \($0)" }
            if !validationErrors.isEmpty {
                parts.append(validationErrors.joined(separator: "\n"))
            }
        }
        return parts.isEmpty ? "Неизвестная ошибка сервера" : parts.joined(separator: "\n")
    }
}

// Парсинг ISO-8601 дат.

enum MobileDateParser {
    private static let isoWithFractional: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()

    private static let isoStandard: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        return f
    }()

    // Разбирает дату с долями секунды или без.
    static func parse(_ string: String?) -> Date? {
        guard let string, !string.isEmpty else { return nil }
        return isoWithFractional.date(from: string) ?? isoStandard.date(from: string)
    }

    // Форматирует дату в ISO-8601.
    static func format(_ date: Date) -> String {
        isoStandard.string(from: date)
    }
}

// Запросы авторизации.

// Вход по email и паролю.
struct LoginRequestDto: Encodable {
    let email: String
    let password: String
    let deviceName: String
    let platform: String = "ios"

    // Сервер ждёт snake_case, как Android-клиент.
    enum CodingKeys: String, CodingKey {
        case email
        case password
        case deviceName = "device_name"
        case platform
    }
}

// Запрос кода подтверждения.
struct RequestVerificationCodeDto: Encodable {
    let email: String
}

// Ответ с кодом подтверждения.
struct RequestCodeResponseDto: Decodable {
    let message: String?
    let expiresAt: String?
    let debugCode: String?
}

// Завершение регистрации.
struct VerifyRegistrationDto: Encodable {
    let email: String
    let code: String
    let fullName: String
    let password: String
    // Сервер проверяет пароль правилом confirmed, поэтому дублируем его.
    let passwordConfirmation: String
    let directionId: String?
    let deviceName: String
    let consent: Bool
    let platform: String = "ios"

    // Создаёт запрос с подтверждением пароля.
    init(
        email: String,
        code: String,
        fullName: String,
        password: String,
        directionId: String?,
        deviceName: String,
        consent: Bool
    ) {
        self.email = email
        self.code = code
        self.fullName = fullName
        self.password = password
        self.passwordConfirmation = password
        self.directionId = directionId
        self.deviceName = deviceName
        self.consent = consent
    }

    enum CodingKeys: String, CodingKey {
        case email
        case code
        case fullName = "full_name"
        case password
        case passwordConfirmation = "password_confirmation"
        case directionId = "direction_id"
        case deviceName = "device_name"
        case consent
        case platform
    }
}

// Обновление ФИО и направления.
struct UpdateProfileDto: Encodable {
    let fullName: String?
    let directionId: String?

    enum CodingKeys: String, CodingKey {
        case fullName = "full_name"
        case directionId = "direction_id"
    }
}

// Ответ входа с токеном и профилем.
struct AuthDataDto: Decodable {
    let token: String
    let tokenType: String?
    let user: UserDto
}

// Профиль и направления.

// Направление из API.
struct DirectionDto: Decodable {
    let id: String
    let code: String?
    let title: String
    let description: String?
    let sortOrder: Int?
    let isActive: Bool?

    // Возвращает направление.
    func toDomain() -> Direction {
        Direction(
            id: UUID(uuidString: id) ?? UUID(),
            code: code,
            title: title,
            description: description,
            sortOrder: sortOrder ?? 0,
            isActive: isActive ?? true
        )
    }
}

// Пользователь из API.
struct UserDto: Decodable {
    let id: String
    let email: String
    let fullName: String
    let role: String
    let status: String?
    let directionId: String?
    let direction: DirectionDto?
    let emailVerified: Bool?
    let isProtected: Bool?
    let createdAt: String?
    let updatedAt: String?

    // Возвращает профиль. Если направление не пришло, берём название из справочника.
    func toDomain(fallbackDirections: [Direction] = []) -> UserProfile {
        let parsedRole: UserRole
        switch role.lowercased() {
        case "admin": parsedRole = .admin
        case "teacher", "staff": parsedRole = .teacher
        default: parsedRole = .student
        }

        let parsedStatus = UserStatus(rawValue: (status ?? "active").lowercased()) ?? .active
        let dirUUID = directionId.flatMap { UUID(uuidString: $0) }
        let resolvedDirTitle = direction?.title
            ?? fallbackDirections.first(where: { $0.id == dirUUID })?.title
            ?? OrganizationBrand.current.availableDirections.first
            ?? "Не указано"

        return UserProfile(
            id: UUID(uuidString: id) ?? UUID(),
            fullName: fullName,
            email: email.lowercased(),
            isEmailVerified: emailVerified ?? true,
            directionId: dirUUID,
            directionTitle: resolvedDirTitle,
            role: parsedRole,
            status: parsedStatus
        )
    }
}

// Предметы, вопросы, материалы и ИИ.

// Ключевой пункт вопроса.
struct QuestionPointDto: Codable {
    let id: String?
    let position: Int?
    let text: String
    let quote: String?
    let weight: Double?

    // Возвращает пункт, позицию подставляет, если она не пришла.
    func toDomain(fallbackIndex: Int) -> QuestionPoint {
        QuestionPoint(
            id: id.flatMap { UUID(uuidString: $0) } ?? UUID(),
            position: position ?? (fallbackIndex + 1),
            text: text,
            quote: quote,
            weight: Decimal(weight ?? 1.0)
        )
    }
}

// Вопрос из API.
struct QuestionDto: Decodable {
    let id: String
    let subjectId: String?
    let assessmentId: String?
    let text: String
    let type: String?
    let maxScore: Double?
    let explanation: String?
    let isGenerated: Bool?
    let generationModelCode: String?
    let promptCode: String?
    let status: String?
    let version: Int?
    let points: [QuestionPointDto]?

    // Возвращает вопрос для экрана.
    func toDomain(number: Int) -> TestQuestion {
        let qUUID = UUID(uuidString: id) ?? UUID()
        let sUUID = subjectId.flatMap { UUID(uuidString: $0) }
        let qType = QuestionType(rawValue: type ?? "open") ?? .open
        let mappedPoints = (points ?? []).enumerated().map { idx, pt in
            pt.toDomain(fallbackIndex: idx)
        }

        return TestQuestion(
            id: qUUID,
            assessmentId: assessmentId.flatMap { UUID(uuidString: $0) },
            subjectId: sUUID,
            number: number,
            text: text,
            type: qType,
            maxScore: Decimal(maxScore ?? 1.0),
            explanation: explanation,
            points: mappedPoints,
            isGenerated: isGenerated ?? false,
            userAnswer: "",
            answerFormat: .text,
            status: .notAnswered
        )
    }
}

// Тест предмета.
struct AssessmentDto: Decodable {
    let id: String
    let subjectId: String
    let name: String
    let description: String?
    let isDefault: Bool?
    let code: String?
    let status: String?
    let availableFrom: String?
    let availableUntil: String?
    let durationMinutes: Int?
    let questionsCount: Int?
    let timezone: String?
    let passingScore: Double?
    let maxAttempts: Int?
    let shuffleQuestions: Bool?
    let showResultsImmediately: Bool?
    let questionsTotal: Int?
    let materialsTotal: Int?
    let createdBy: FlexibleStringID?
    let publishedAt: String?
    let createdAt: String?
    let updatedAt: String?

    // Возвращает тест.
    func toDomain() -> Assessment {
        Assessment(
            id: UUID(uuidString: id) ?? UUID(),
            subjectId: UUID(uuidString: subjectId) ?? UUID(),
            name: name,
            description: description,
            isDefault: isDefault ?? false,
            code: code,
            status: AssessmentStatus(rawValue: (status ?? "draft").lowercased()) ?? .draft,
            availableFrom: MobileDateParser.parse(availableFrom),
            availableUntil: MobileDateParser.parse(availableUntil),
            durationMinutes: durationMinutes ?? 20,
            questionsCount: questionsCount ?? 10,
            timezone: timezone ?? "Europe/Samara",
            passingScore: Decimal(passingScore ?? 60.0),
            maxAttempts: maxAttempts,
            shuffleQuestions: shuffleQuestions ?? true,
            showResultsImmediately: showResultsImmediately ?? true,
            questionsTotal: questionsTotal ?? 0,
            materialsTotal: materialsTotal ?? 0,
            createdBy: createdBy?.value,
            publishedAt: MobileDateParser.parse(publishedAt),
            createdAt: MobileDateParser.parse(createdAt),
            updatedAt: MobileDateParser.parse(updatedAt)
        )
    }
}

// ID создателя: сервер может прислать число или строку.
struct FlexibleStringID: Decodable {
    let value: String

    // Принимает строку или число.
    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if let string = try? container.decode(String.self) {
            value = string
        } else if let int = try? container.decode(Int.self) {
            value = String(int)
        } else {
            throw DecodingError.typeMismatch(
                String.self,
                DecodingError.Context(
                    codingPath: container.codingPath,
                    debugDescription: "Ожидалась строка или целое число"
                )
            )
        }
    }
}

// Тело запроса создания или изменения теста.
struct AdminAssessmentRequestDto: Encodable {
    let name: String?
    let description: String?
    let code: String?
    let status: String?
    let availableFrom: String?
    let availableUntil: String?
    let durationMinutes: Int?
    let questionsCount: Int?
    let timezone: String?
    let passingScore: Double?
    let maxAttempts: Int?
    let shuffleQuestions: Bool?
    let showResultsImmediately: Bool?
    let isDefault: Bool?

    enum CodingKeys: String, CodingKey {
        case name
        case description
        case code
        case status
        case availableFrom = "available_from"
        case availableUntil = "available_until"
        case durationMinutes = "duration_minutes"
        case questionsCount = "questions_count"
        case timezone
        case passingScore = "passing_score"
        case maxAttempts = "max_attempts"
        case shuffleQuestions = "shuffle_questions"
        case showResultsImmediately = "show_results_immediately"
        case isDefault = "is_default"
    }

    // Nullable-поля отправляем явно, иначе их не очистить через PATCH.
    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encodeIfPresent(name, forKey: .name)
        try container.encode(description, forKey: .description)
        try container.encode(code, forKey: .code)
        try container.encodeIfPresent(status, forKey: .status)
        try container.encode(availableFrom, forKey: .availableFrom)
        try container.encode(availableUntil, forKey: .availableUntil)
        try container.encodeIfPresent(durationMinutes, forKey: .durationMinutes)
        try container.encodeIfPresent(questionsCount, forKey: .questionsCount)
        try container.encodeIfPresent(timezone, forKey: .timezone)
        try container.encodeIfPresent(passingScore, forKey: .passingScore)
        try container.encode(maxAttempts, forKey: .maxAttempts)
        try container.encodeIfPresent(shuffleQuestions, forKey: .shuffleQuestions)
        try container.encodeIfPresent(showResultsImmediately, forKey: .showResultsImmediately)
        try container.encodeIfPresent(isDefault, forKey: .isDefault)
    }
}

// Предмет из API.
struct SubjectDto: Decodable {
    let id: String
    let assessmentId: String?
    let code: String?
    let title: String
    let description: String?
    let isActive: Bool?
    let status: String?
    let maxAttempts: Int?
    let availableFrom: String?
    let availableUntil: String?
    let durationMinutes: Int?
    let questionsCount: Int?
    let timezone: String?
    let passingScore: Double?
    let shuffleQuestions: Bool?
    let showResultsImmediately: Bool?
    let questionsTotal: Int?
    let questions: [QuestionDto]?
    let assessments: [AssessmentDto]?

    // Возвращает предмет вместе с тестами.
    func toDomain(
        defaultModel: String = "",
        defaultPrompt: String = "",
        completedAttempts: Int = 0,
        bestScore: Int? = nil
    ) -> Subject {
        let sUUID = UUID(uuidString: id) ?? UUID()
        let aUUID = assessmentId.flatMap { UUID(uuidString: $0) }
        let parsedStatus = AssessmentStatus(rawValue: (status ?? "published").lowercased()) ?? .published

        return Subject(
            id: sUUID,
            assessmentId: aUUID,
            code: code,
            title: title,
            description: description ?? "",
            status: parsedStatus,
            availableFrom: MobileDateParser.parse(availableFrom),
            deadline: MobileDateParser.parse(availableUntil),
            timeLimitMinutes: durationMinutes ?? 20,
            totalQuestions: questionsCount ?? (questions?.count ?? 10),
            maxAttempts: maxAttempts,
            passingScore: Decimal(passingScore ?? 60.0),
            timezone: timezone ?? "Europe/Samara",
            shuffleQuestions: shuffleQuestions ?? true,
            showResultsImmediately: showResultsImmediately ?? true,
            completedAttempts: completedAttempts,
            bestScore: bestScore,
            selectedModel: defaultModel,
            systemPrompt: defaultPrompt,
            assessments: (assessments ?? []).map { $0.toDomain() }
        )
    }
}

// Материал из API.
struct MaterialDto: Decodable {
    let id: String
    let subjectId: String?
    let assessmentId: String?
    let originalName: String
    let mimeType: String?
    let sizeBytes: Int64?
    let checksumSha256: String?
    let status: String?
    let createdAt: String?
    let downloadUrl: String?

    // Возвращает материал для списка.
    func toStudyMaterial() -> StudyMaterial {
        let ext = (originalName as NSString).pathExtension.uppercased()
        return StudyMaterial(
            id: UUID(uuidString: id) ?? UUID(),
            title: originalName,
            fileType: ext.isEmpty ? (mimeType ?? "FILE") : ext,
            urlString: downloadUrl ?? "/api/mobile/materials/\(id)/download",
            assessmentId: assessmentId.flatMap { UUID(uuidString: $0) }
        )
    }

    // Возвращает полные метаданные файла.
    func toMetadata(fallbackSubjectId: UUID) -> MaterialMetadata {
        MaterialMetadata(
            id: UUID(uuidString: id) ?? UUID(),
            subjectId: subjectId.flatMap { UUID(uuidString: $0) } ?? fallbackSubjectId,
            assessmentId: assessmentId.flatMap { UUID(uuidString: $0) },
            originalName: originalName,
            mimeType: mimeType ?? "application/octet-stream",
            sizeBytes: sizeBytes ?? 0,
            checksumSha256: checksumSha256 ?? "",
            status: status ?? "uploaded",
            createdAt: MobileDateParser.parse(createdAt)
        )
    }
}

// Модель ИИ.
struct AiModelDto: Decodable {
    let id: String
    let code: String
    let provider: String?
    let modelKey: String?
    let displayName: String
    let isActive: Bool?
}

// Выбранная модель для назначения.
struct AiSettingDto: Decodable {
    let purpose: String
    let modelCode: String
    let parameters: AnyCodable?
}

// Промпт.
struct PromptDto: Decodable {
    let code: String
    let purpose: String?
    let title: String
    let description: String?
    let isActive: Bool?
    let version: Int?
    let body: String?
    let variables: AnyCodable?
}

// Настройки ИИ целиком.
struct AiPayloadDto: Decodable {
    let models: [AiModelDto]?
    let settings: [AiSettingDto]?
    let prompts: [PromptDto]?
    let hasApiKey: Bool?
    let apiKeyHint: String?
}

// Ответ /api/mobile/bootstrap.
struct BootstrapDto: Decodable {
    let serverTime: String?
    let user: UserDto
    let directions: [DirectionDto]?
    let subjects: [SubjectDto]?
    let ai: AiPayloadDto?
}

// Попытки и сообщения диалога.

// Сообщение диалога из API.
struct AttemptMessageDto: Codable {
    let id: String?
    let sequence: Int
    let role: String
    let messageType: String
    let questionId: String?
    let content: String
    let contentFormat: String
    let metadata: [String: AnyCodable]?
    let createdAt: String?

    // Возвращает сообщение для экрана.
    func toChatLogMessage(attemptId: UUID?) -> ChatLogMessage {
        ChatLogMessage(
            id: id.flatMap { UUID(uuidString: $0) } ?? UUID(),
            attemptId: attemptId,
            questionId: questionId.flatMap { UUID(uuidString: $0) },
            sequence: sequence,
            role: MessageRole(rawValue: role) ?? .assistant,
            messageType: MessageType(rawValue: messageType) ?? .feedback,
            text: content,
            contentFormat: ContentFormat(rawValue: contentFormat) ?? .text,
            timestamp: MobileDateParser.parse(createdAt) ?? Date()
        )
    }
}

// Сообщение диалога в теле запроса попытки, поля в snake_case.
struct AttemptMessageRequestDto: Encodable {
    let id: String
    let sequence: Int
    let role: String
    let messageType: String
    let questionId: String?
    let content: String
    let contentFormat: String
    let metadata: [String: AnyCodable]?

    enum CodingKeys: String, CodingKey {
        case id
        case sequence
        case role
        case messageType = "message_type"
        case questionId = "question_id"
        case content
        case contentFormat = "content_format"
        case metadata
    }
}

// Вопрос в снимке попытки. Имена полей совпадают с вебом и Android.
struct AttemptQuestionSnapshotDto: Codable {
    let questionId: String
    let position: Int
    let text: String
    let maxScore: Double
    let answer: String
    let answerStatus: String
    let score: Double?
    let feedback: String?
    let points: [QuestionPointDto]?
    let needsReview: Bool?
    let pointResults: [PointResultSnapshotDto]?
}

// Снимок результата попытки.
struct AttemptResultSnapshotDto: Codable {
    let attemptNumber: Int?
    let assessment: AttemptSettingsSnapshotDto?
    let questions: [AttemptQuestionSnapshotDto]
    let summaryFeedback: String?
}

// Результат проверки ключевого пункта.
struct PointResultSnapshotDto: Codable {
    let position: Int
    let status: String
    let evidence: String?
}

// Тело запроса попытки.
struct SubmitAttemptRequestDto: Encodable {
    let id: String
    let subjectId: String
    let assessmentId: String?
    let attemptNumber: Int
    let status: String
    let startedAt: String
    let expiresAt: String
    let submittedAt: String?
    let finishedAt: String?
    let durationSeconds: Int?
    // Баллы, процент и оценку считает сервер, поля оставлены для совместимости.
    let earnedPoints: Double?
    let maxPoints: Double?
    let percent: Double?
    let gradeCode: String?
    let needsReview: Bool
    let settings: AttemptSettingsSnapshotDto?
    let result: AttemptResultSnapshotDto
    let messages: [AttemptMessageRequestDto]

    enum CodingKeys: String, CodingKey {
        case id
        case subjectId = "subject_id"
        case assessmentId = "assessment_id"
        case attemptNumber = "attempt_number"
        case status
        case startedAt = "started_at"
        case expiresAt = "expires_at"
        case submittedAt = "submitted_at"
        case finishedAt = "finished_at"
        case durationSeconds = "duration_seconds"
        case earnedPoints = "earned_points"
        case maxPoints = "max_points"
        case percent
        case gradeCode = "grade_code"
        case needsReview = "needs_review"
        case settings
        case result
        case messages
    }
}

// Снимок параметров теста в теле попытки.
struct AttemptSettingsSnapshotDto: Codable {
    let id: String
    let title: String
    let questionsCount: Int
    let durationMinutes: Int
    let availableUntil: String?
    let status: String
    let passingScore: Double?
}

// Попытка из API.
struct AttemptDto: Decodable {
    let id: String
    let assessmentId: String?
    let userId: String?
    let userName: String?
    let userEmail: String?
    let subjectId: String?
    let subjectTitle: String?
    let attemptNumber: Int?
    let status: String?
    let startedAt: String?
    let expiresAt: String?
    let submittedAt: String?
    let finishedAt: String?
    let durationSeconds: Int?
    let earnedPoints: Double?
    let maxPoints: Double?
    let percent: Double?
    let gradeCode: String?
    let needsReview: Bool?
    let source: String?
    let result: AttemptResultSnapshotDto?
    // Вопросы попытки из attempt_questions, старые ответы отдают их в result.
    let questions: [AttemptQuestionSnapshotDto]?
    let messages: [AttemptMessageDto]?

    // Вопросы в одном виде: сначала серверные, затем снимок result.
    var attemptQuestions: [AttemptQuestionSnapshotDto] {
        if let questions, !questions.isEmpty {
            return questions
        }
        return result?.questions ?? []
    }

    // Вопрос отвечен: статус answered или submitted, либо есть текст ответа.
    private static func isAnswered(_ question: AttemptQuestionSnapshotDto) -> Bool {
        if question.answerStatus == "answered" || question.answerStatus == "submitted" {
            return true
        }
        return !question.answer.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    // Возвращает строку истории попыток.
    func toStudentAttemptRecord() -> StudentAttemptRecord {
        // Процент берём только с сервера: клиент не пересчитывает итог.
        let pct = percent.map { Int($0.rounded()) }
        let completed = MobileDateParser.parse(finishedAt)
            ?? MobileDateParser.parse(submittedAt)
            ?? Date()

        let states = attemptQuestions
        let summary: String
        if let explicitSummary = result?.summaryFeedback, !explicitSummary.isEmpty {
            summary = explicitSummary
        } else if !states.isEmpty {
            let answered = states.filter(Self.isAnswered).count
            if let score = pct {
                summary = "Отвечено на \(answered) из \(states.count) вопросов. Результат: \(score)%"
            } else {
                summary = "Отвечено на \(answered) из \(states.count) вопросов. Оценка ещё не выставлена сервером."
            }
        } else if let score = pct {
            summary = "Балл: \(score)%"
        } else {
            summary = "Попытка ожидает проверки преподавателем."
        }

        return StudentAttemptRecord(
            id: UUID(uuidString: id) ?? UUID(),
            assessmentId: assessmentId.flatMap { UUID(uuidString: $0) },
            userId: userId.flatMap { UUID(uuidString: $0) },
            studentName: userName ?? userEmail ?? "Пользователь",
            direction: "",
            subjectId: subjectId.flatMap { UUID(uuidString: $0) },
            subjectTitle: subjectTitle ?? "Дисциплина",
            attemptNumber: attemptNumber ?? 1,
            status: AttemptStatus(rawValue: status ?? "in_progress") ?? .inProgress,
            earnedPoints: earnedPoints.map { Decimal($0) },
            maxPoints: maxPoints.map { Decimal($0) },
            score: pct,
            gradeCode: gradeCode,
            needsReview: needsReview ?? false,
            startedAt: MobileDateParser.parse(startedAt),
            completedAt: completed,
            dialogSummary: summary
        )
    }
}

// Терпимое декодирование снимка попытки.
// Поле result пишут три клиента, поэтому отсутствие привычных ключей не должно
// ломать декодирование всего списка попыток.

extension AttemptQuestionSnapshotDto {
    private enum SnapshotKeys: String, CodingKey {
        case questionId
        case position
        case text
        case maxScore
        case answer
        case answerStatus
        case score
        case feedback
        case points
        case needsReview
        case pointResults
    }

    // Ключи прошлых iOS-сборок.
    private enum LegacySnapshotKeys: String, CodingKey {
        case userAnswer
        case status
        case earnedScore
    }

    // Читает снимок, подставляя запасные ключи старых сборок.
    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: SnapshotKeys.self)
        let legacy = try decoder.container(keyedBy: LegacySnapshotKeys.self)

        self.questionId = (try container.decodeIfPresent(String.self, forKey: .questionId)) ?? ""
        self.position = (try container.decodeIfPresent(Int.self, forKey: .position)) ?? 0
        self.text = (try container.decodeIfPresent(String.self, forKey: .text)) ?? ""
        self.maxScore = (try container.decodeIfPresent(Double.self, forKey: .maxScore)) ?? 0
        self.answer = try (container.decodeIfPresent(String.self, forKey: .answer)
            ?? legacy.decodeIfPresent(String.self, forKey: .userAnswer))
            ?? ""
        self.answerStatus = try (container.decodeIfPresent(String.self, forKey: .answerStatus)
            ?? legacy.decodeIfPresent(String.self, forKey: .status))
            ?? "not_answered"
        self.score = try (container.decodeIfPresent(Double.self, forKey: .score)
            ?? legacy.decodeIfPresent(Double.self, forKey: .earnedScore))
        self.feedback = try? container.decodeIfPresent(String.self, forKey: .feedback)
        self.points = try? container.decodeIfPresent([QuestionPointDto].self, forKey: .points)
        self.needsReview = try? container.decodeIfPresent(Bool.self, forKey: .needsReview)
        self.pointResults = try? container.decodeIfPresent([PointResultSnapshotDto].self, forKey: .pointResults)
    }
}

extension AttemptResultSnapshotDto {
    private enum ResultKeys: String, CodingKey {
        case attemptNumber
        case assessment
        case questions
        case summaryFeedback
    }

    // Старый result может быть не объектом, тогда возвращаем пустой снимок.
    init(from decoder: Decoder) throws {
        // Отсутствие объекта не считается ошибкой.
        guard let container = try? decoder.container(keyedBy: ResultKeys.self) else {
            self.attemptNumber = nil
            self.assessment = nil
            self.questions = []
            self.summaryFeedback = nil
            return
        }
        self.attemptNumber = try? container.decodeIfPresent(Int.self, forKey: .attemptNumber)
        self.assessment = try? container.decodeIfPresent(AttemptSettingsSnapshotDto.self, forKey: .assessment)
        self.questions = (try? container.decodeIfPresent(
            [AttemptQuestionSnapshotDto].self,
            forKey: .questions
        )) ?? []
        self.summaryFeedback = try? container.decodeIfPresent(String.self, forKey: .summaryFeedback)
    }
}

// Запросы админки.

// Создание пользователя.
struct AdminCreateUserRequestDto: Encodable {
    let fullName: String
    let email: String
    let password: String
    let role: String
    let directionId: String?

    enum CodingKeys: String, CodingKey {
        case fullName = "full_name"
        case email
        case password
        case role
        case directionId = "direction_id"
    }
}

// Изменение пользователя.
struct AdminUpdateUserRequestDto: Encodable {
    let fullName: String?
    let role: String?
    let status: String?
    let directionId: String?

    enum CodingKeys: String, CodingKey {
        case fullName = "full_name"
        case role
        case status
        case directionId = "direction_id"
    }
}

// Создание или изменение предмета.
struct AdminSubjectRequestDto: Encodable {
    let title: String
    let description: String
    let status: String?
    let availableFrom: String?
    let availableUntil: String?
    let durationMinutes: Int?
    let questionsCount: Int?
    let maxAttempts: Int?
    let passingScore: Double?

    enum CodingKeys: String, CodingKey {
        case title
        case description
        case status
        case availableFrom = "available_from"
        case availableUntil = "available_until"
        case durationMinutes = "duration_minutes"
        case questionsCount = "questions_count"
        case maxAttempts = "max_attempts"
        case passingScore = "passing_score"
    }
}

// Создание или изменение вопроса.
struct AdminQuestionRequestDto: Encodable {
    let text: String
    let type: String
    let maxScore: Double
    let explanation: String?
    let points: [QuestionPointDto]
    let assessmentId: String?

    // Создаёт запрос вопроса.
    init(
        text: String,
        type: String,
        maxScore: Double,
        explanation: String?,
        points: [QuestionPointDto],
        assessmentId: String? = nil
    ) {
        self.text = text
        self.type = type
        self.maxScore = maxScore
        self.explanation = explanation
        self.points = points
        self.assessmentId = assessmentId
    }

    enum CodingKeys: String, CodingKey {
        case text
        case type
        case maxScore = "max_score"
        case explanation
        case points
        case assessmentId = "assessment_id"
    }
}

// Модель ИИ для назначения.
struct UpdateAiSettingRequestDto: Encodable {
    let purpose: String
    let modelCode: String

    enum CodingKeys: String, CodingKey {
        case purpose
        case modelCode = "model_code"
    }
}

// Текст промпта.
struct SavePromptRequestDto: Encodable {
    let body: String
}

// Генерация вопросов на сервере.

// Запрос генерации.
struct QuestionGenerationRequestDto: Encodable {
    let count: Int
    let assessmentId: String?

    // Создаёт запрос генерации.
    init(count: Int, assessmentId: String? = nil) {
        self.count = count
        self.assessmentId = assessmentId
    }

    enum CodingKeys: String, CodingKey {
        case count
        case assessmentId = "assessment_id"
    }
}

// Статус задачи генерации.
struct QuestionGenerationJobDto: Decodable {
    let jobId: String
    let status: String?
    let requested: Int?
    let created: Int?
    let skipped: Int?
    let error: String?
}
