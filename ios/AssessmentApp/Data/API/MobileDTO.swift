import Foundation

// MARK: - Универсальная обёртка для JSON-полей произвольной формы (объект {} или массив [])

struct AnyCodable: Codable, Hashable {
    let value: Any

    init(_ value: Any) {
        self.value = value
    }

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

// MARK: - Обёртки ответов и ошибок Laravel (/api/mobile)

struct APIEnvelope<T: Decodable>: Decodable {
    let data: T
}

struct APIMessageResponse: Decodable {
    let message: String?
}

struct APIErrorPayload: Decodable {
    let code: String?
    let message: String?
    let details: AnyCodable?

    var formattedDescription: String {
        var parts: [String] = []
        if let message, !message.isEmpty {
            parts.append(message)
        }
        if let dict = details?.value as? [String: Any] {
            let fieldErrors = dict.compactMap { key, val -> String? in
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
        }
        return parts.isEmpty ? "Неизвестная ошибка сервера" : parts.joined(separator: "\n")
    }
}

// MARK: - Парсинг ISO-8601 дат (с миллисекундами и без)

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

    static func parse(_ string: String?) -> Date? {
        guard let string, !string.isEmpty else { return nil }
        return isoWithFractional.date(from: string) ?? isoStandard.date(from: string)
    }

    static func format(_ date: Date) -> String {
        isoStandard.string(from: date)
    }
}

// MARK: - Auth DTO

struct LoginRequestDto: Encodable {
    let email: String
    let password: String
    let deviceName: String
    let platform: String = "ios"
}

struct RequestVerificationCodeDto: Encodable {
    let email: String
}

struct RequestCodeResponseDto: Decodable {
    let message: String?
    let expiresAt: String?
    let debugCode: String?
}

struct VerifyRegistrationDto: Encodable {
    let email: String
    let code: String
    let fullName: String
    let password: String
    let directionId: String?
    let deviceName: String
    let platform: String = "ios"
}

struct UpdateProfileDto: Encodable {
    let fullName: String?
    let directionId: String?
}

struct AuthDataDto: Decodable {
    let token: String
    let tokenType: String?
    let user: UserDto
}

// MARK: - User & Direction DTO

struct DirectionDto: Decodable {
    let id: String
    let code: String?
    let title: String
    let description: String?
    let sortOrder: Int?
    let isActive: Bool?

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

// MARK: - Subject, Question, Material & AI DTO

struct QuestionPointDto: Codable {
    let id: String?
    let position: Int?
    let text: String
    let quote: String?
    let weight: Double?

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

struct QuestionDto: Decodable {
    let id: String
    let subjectId: String?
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

    func toDomain(number: Int) -> TestQuestion {
        let qUUID = UUID(uuidString: id) ?? UUID()
        let sUUID = subjectId.flatMap { UUID(uuidString: $0) }
        let qType = QuestionType(rawValue: type ?? "open") ?? .open
        let mappedPoints = (points ?? []).enumerated().map { idx, pt in
            pt.toDomain(fallbackIndex: idx)
        }

        return TestQuestion(
            id: qUUID,
            subjectId: sUUID,
            number: number,
            text: text,
            type: qType,
            maxScore: Decimal(maxScore ?? 1.0),
            explanation: explanation,
            points: mappedPoints,
            userAnswer: "",
            answerFormat: .text,
            status: .notAnswered
        )
    }
}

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
            systemPrompt: defaultPrompt
        )
    }
}

struct MaterialDto: Decodable {
    let id: String
    let subjectId: String?
    let originalName: String
    let mimeType: String?
    let sizeBytes: Int64?
    let checksumSha256: String?
    let status: String?
    let createdAt: String?
    let downloadUrl: String?

    func toStudyMaterial() -> StudyMaterial {
        let ext = (originalName as NSString).pathExtension.uppercased()
        return StudyMaterial(
            id: UUID(uuidString: id) ?? UUID(),
            title: originalName,
            fileType: ext.isEmpty ? (mimeType ?? "FILE") : ext,
            urlString: downloadUrl ?? "/api/mobile/materials/\(id)/download"
        )
    }

    func toMetadata(fallbackSubjectId: UUID) -> MaterialMetadata {
        MaterialMetadata(
            id: UUID(uuidString: id) ?? UUID(),
            subjectId: subjectId.flatMap { UUID(uuidString: $0) } ?? fallbackSubjectId,
            originalName: originalName,
            mimeType: mimeType ?? "application/octet-stream",
            sizeBytes: sizeBytes ?? 0,
            checksumSha256: checksumSha256 ?? "",
            status: status ?? "uploaded",
            createdAt: MobileDateParser.parse(createdAt)
        )
    }
}

struct AiModelDto: Decodable {
    let id: String
    let code: String
    let provider: String?
    let modelKey: String?
    let displayName: String
    let isActive: Bool?
}

struct AiSettingDto: Decodable {
    let purpose: String
    let modelCode: String
    let parameters: AnyCodable?
}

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

struct AiPayloadDto: Decodable {
    let models: [AiModelDto]?
    let settings: [AiSettingDto]?
    let prompts: [PromptDto]?
}

struct BootstrapDto: Decodable {
    let serverTime: String?
    let user: UserDto
    let directions: [DirectionDto]?
    let subjects: [SubjectDto]?
    let ai: AiPayloadDto?
}

// MARK: - Attempts & Dialog Messages DTO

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
}

struct AttemptQuestionSnapshotDto: Codable {
    let questionId: String
    let position: Int
    let text: String
    let maxScore: Double
    let userAnswer: String
    let status: String
    let earnedScore: Double?
    let feedback: String?
    let points: [QuestionPointDto]?
}

struct AttemptResultSnapshotDto: Codable {
    let questions: [AttemptQuestionSnapshotDto]
    let summaryFeedback: String?
}

struct SubmitAttemptRequestDto: Encodable {
    let id: String
    let subjectId: String
    let assessmentId: String?
    let attemptNumber: Int
    let status: String
    let startedAt: String
    let expiresAt: String
    let submittedAt: String
    let finishedAt: String
    let durationSeconds: Int
    let earnedPoints: Double
    let maxPoints: Double
    let percent: Double
    let gradeCode: String?
    let needsReview: Bool
    let source: String = "ios"
    let result: AttemptResultSnapshotDto
    let messages: [AttemptMessageDto]
}

struct AttemptDto: Decodable {
    let id: String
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
    let messages: [AttemptMessageDto]?

    func toStudentAttemptRecord() -> StudentAttemptRecord {
        let pct = Int((percent ?? 0).rounded())
        let completed = MobileDateParser.parse(finishedAt)
            ?? MobileDateParser.parse(submittedAt)
            ?? Date()

        let summary: String
        if let explicitSummary = result?.summaryFeedback, !explicitSummary.isEmpty {
            summary = explicitSummary
        } else if let qs = result?.questions, !qs.isEmpty {
            let answered = qs.filter { $0.status == "submitted" }.count
            summary = "Отвечено на \(answered) из \(qs.count) вопросов. Результат: \(pct)%"
        } else {
            summary = "Балл: \(pct)%"
        }

        return StudentAttemptRecord(
            id: UUID(uuidString: id) ?? UUID(),
            userId: userId.flatMap { UUID(uuidString: $0) },
            studentName: userName ?? userEmail ?? "Пользователь",
            direction: "",
            subjectId: subjectId.flatMap { UUID(uuidString: $0) },
            subjectTitle: subjectTitle ?? "Дисциплина",
            attemptNumber: attemptNumber ?? 1,
            status: AttemptStatus(rawValue: status ?? "graded") ?? .graded,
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

// MARK: - Admin Requests DTO

struct AdminCreateUserRequestDto: Encodable {
    let fullName: String
    let email: String
    let password: String
    let role: String
    let directionId: String?
}

struct AdminUpdateUserRequestDto: Encodable {
    let fullName: String?
    let role: String?
    let status: String?
    let directionId: String?
}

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
}

struct AdminQuestionRequestDto: Encodable {
    let text: String
    let type: String
    let maxScore: Double
    let explanation: String?
    let points: [QuestionPointDto]
}

struct UpdateAiSettingRequestDto: Encodable {
    let purpose: String
    let modelCode: String
}

struct SavePromptRequestDto: Encodable {
    let body: String
}
