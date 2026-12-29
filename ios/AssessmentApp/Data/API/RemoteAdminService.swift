import Foundation

// Админские запросы к API.
final class RemoteAdminService: AdminServiceProtocol {
    static let shared = RemoteAdminService()
    private let api = APIClient.shared
    private let subjectService = RemoteSubjectService.shared
    
    // Настройки ИИ: модели и промпты.
    func fetchAiConfiguration() async throws -> AiPayloadDto {
        let response: APIEnvelope<AiPayloadDto> = try await api.request(
            endpoint: "/api/mobile/ai",
            method: .get,
            requiresAuth: true
        )
        return response.data
    }
    
    // Коды активных моделей.
    func fetchAvailableModels() async throws -> [String] {
        let payload = try await fetchAiConfiguration()
        let activeModels = (payload.models ?? [])
            .filter { $0.isActive ?? true }
            .map { $0.code }
        return activeModels
    }
    
    // Сервер принимает только generation и evaluation.
    func updateAiModelSetting(purpose: String = "evaluation", modelCode: String) async throws {
        let body = UpdateAiSettingRequestDto(purpose: purpose, modelCode: modelCode)
        try await api.requestVoid(
            endpoint: "/api/mobile/ai/settings",
            method: .patch,
            body: body,
            requiresAuth: true
        )
    }
    
    // Сохраняет текст промпта.
    func updatePromptBody(code: String, bodyText: String) async throws {
        let body = SavePromptRequestDto(body: bodyText)
        try await api.requestVoid(
            endpoint: "/api/mobile/ai/prompts/\(code)",
            method: .put,
            body: body,
            requiresAuth: true
        )
    }

    // Генерация вопросов на сервере.
    func startQuestionGeneration(
        subjectId: UUID,
        count: Int,
        assessmentId: UUID? = nil
    ) async throws -> QuestionGenerationJobDto {
        let body = QuestionGenerationRequestDto(
            count: count,
            assessmentId: assessmentId?.uuidString.lowercased()
        )
        let response: APIEnvelope<QuestionGenerationJobDto> = try await api.request(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/questions/generate",
            method: .post,
            body: body,
            requiresAuth: true
        )
        return response.data
    }

    // Статус задачи генерации.
    func fetchGenerationJob(jobId: String) async throws -> QuestionGenerationJobDto {
        let response: APIEnvelope<QuestionGenerationJobDto> = try await api.request(
            endpoint: "/api/mobile/admin/questions/generate/\(jobId)",
            method: .get,
            requiresAuth: true,
            retries: 0
        )
        return response.data
    }

    // Отменяет задачу генерации.
    func cancelGeneration(jobId: String) async throws -> QuestionGenerationJobDto {
        let response: APIEnvelope<QuestionGenerationJobDto> = try await api.request(
            endpoint: "/api/mobile/admin/questions/generate/\(jobId)/cancel",
            method: .post,
            requiresAuth: true
        )
        return response.data
    }
    
    // Дисциплины и модули.
    func fetchAdminSubjects() async throws -> [Subject] {
        return try await subjectService.fetchSubjects()
    }
    
    // Создаёт предмет с настройками по умолчанию.
    func createSubject(title: String, description: String) async throws -> Subject {
        let body = AdminSubjectRequestDto(
            title: title.trimmingCharacters(in: .whitespacesAndNewlines),
            description: description.trimmingCharacters(in: .whitespacesAndNewlines),
            status: AssessmentStatus.published.rawValue,
            availableFrom: MobileDateParser.format(Date()),
            availableUntil: nil,
            durationMinutes: 20,
            questionsCount: 5,
            maxAttempts: nil,
            passingScore: 60.0
        )
        
        let response: APIEnvelope<SubjectDto> = try await api.request(
            endpoint: "/api/mobile/admin/subjects",
            method: .post,
            body: body,
            requiresAuth: true
        )
        return response.data.toDomain()
    }
    
    // Сохраняет настройки предмета.
    func updateSubjectSettings(_ subject: Subject) async throws {
        let body = AdminSubjectRequestDto(
            title: subject.title,
            description: subject.description,
            status: subject.status.rawValue,
            availableFrom: subject.availableFrom.map { MobileDateParser.format($0) },
            availableUntil: subject.deadline.map { MobileDateParser.format($0) },
            durationMinutes: subject.timeLimitMinutes,
            questionsCount: subject.totalQuestions,
            maxAttempts: subject.maxAttempts,
            passingScore: NSDecimalNumber(decimal: subject.passingScore).doubleValue
        )
        
        try await api.requestVoid(
            endpoint: "/api/mobile/admin/subjects/\(subject.id.uuidString.lowercased())",
            method: .patch,
            body: body,
            requiresAuth: true
        )
    }
    
    // Удаляет предмет.
    func deleteSubject(subjectId: UUID) async throws {
        try await api.requestVoid(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())",
            method: .delete,
            requiresAuth: true
        )
    }
    
    // Вопросы и ключевые пункты предмета.
    func fetchQuestions(for subjectId: UUID, assessmentId: UUID? = nil) async throws -> [TestQuestion] {
        let queryItems = assessmentId.map {
            [URLQueryItem(name: "assessment_id", value: $0.uuidString.lowercased())]
        }
        let response: APIEnvelope<[QuestionDto]> = try await api.request(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/questions",
            method: .get,
            queryItems: queryItems,
            requiresAuth: true
        )
        return response.data.enumerated().map { idx, dto in
            dto.toDomain(number: idx + 1)
        }
    }
    
    // Создаёт вопрос.
    func createQuestion(
        subjectId: UUID,
        text: String,
        type: QuestionType,
        maxScore: Double,
        explanation: String?,
        points: [QuestionPoint],
        assessmentId: UUID? = nil
    ) async throws -> TestQuestion {
        let pointsDto = points.enumerated().map { idx, pt in
            QuestionPointDto(
                id: nil,
                position: idx + 1,
                text: pt.text,
                quote: pt.quote,
                weight: NSDecimalNumber(decimal: pt.weight).doubleValue
            )
        }
        
        let body = AdminQuestionRequestDto(
            text: text.trimmingCharacters(in: .whitespacesAndNewlines),
            type: type.rawValue,
            maxScore: maxScore,
            explanation: explanation?.trimmingCharacters(in: .whitespacesAndNewlines),
            points: pointsDto,
            assessmentId: assessmentId?.uuidString.lowercased()
        )
        
        let response: APIEnvelope<QuestionDto> = try await api.request(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/questions",
            method: .post,
            body: body,
            requiresAuth: true
        )
        return response.data.toDomain(number: 1)
    }
    
    // Обновляет вопрос.
    func updateQuestion(
        subjectId: UUID,
        questionId: UUID,
        text: String,
        type: QuestionType,
        maxScore: Double,
        explanation: String?,
        points: [QuestionPoint],
        assessmentId: UUID? = nil
    ) async throws -> TestQuestion {
        let pointsDto = points.enumerated().map { idx, pt in
            QuestionPointDto(
                id: pt.id.uuidString.lowercased(),
                position: idx + 1,
                text: pt.text,
                quote: pt.quote,
                weight: NSDecimalNumber(decimal: pt.weight).doubleValue
            )
        }
        
        let body = AdminQuestionRequestDto(
            text: text.trimmingCharacters(in: .whitespacesAndNewlines),
            type: type.rawValue,
            maxScore: maxScore,
            explanation: explanation?.trimmingCharacters(in: .whitespacesAndNewlines),
            points: pointsDto,
            assessmentId: assessmentId?.uuidString.lowercased()
        )
        
        let response: APIEnvelope<QuestionDto> = try await api.request(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/questions/\(questionId.uuidString.lowercased())",
            method: .patch,
            body: body,
            requiresAuth: true
        )
        return response.data.toDomain(number: 1)
    }
    
    // Удаляет вопрос.
    func deleteQuestion(subjectId: UUID, questionId: UUID) async throws {
        try await api.requestVoid(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/questions/\(questionId.uuidString.lowercased())",
            method: .delete,
            requiresAuth: true
        )
    }
    
    // Учебные материалы: загрузка файла и удаление.
    func uploadMaterial(subjectId: UUID, title: String, fileType: String) async throws -> StudyMaterial {
        throw APIError.serverError(statusCode: 400, code: "file_required", message: "Выберите файл для загрузки.")
    }
    
    // Загружает файл материала.
    func uploadMaterialFile(
        subjectId: UUID,
        fileURL: URL,
        assessmentId: UUID? = nil
    ) async throws -> StudyMaterial {
        var fields: [String: String] = [:]
        if let assessmentId {
            fields["assessment_id"] = assessmentId.uuidString.lowercased()
        }
        let response: APIEnvelope<MaterialDto> = try await api.uploadMultipart(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/materials",
            fileURL: fileURL,
            fieldName: "file",
            fields: fields
        )
        return response.data.toStudyMaterial()
    }
    
    // Удаляет материал без привязки к тесту.
    func deleteMaterial(materialId: UUID) async throws {
        try await deleteMaterial(materialId: materialId, assessmentId: nil)
    }

    // Удаляет материал, при необходимости с привязкой к тесту.
    func deleteMaterial(materialId: UUID, assessmentId: UUID? = nil) async throws {
        let queryItems = assessmentId.map {
            [URLQueryItem(name: "assessment_id", value: $0.uuidString.lowercased())]
        }
        try await api.requestVoid(
            endpoint: "/api/mobile/admin/materials/\(materialId.uuidString.lowercased())",
            method: .delete,
            queryItems: queryItems,
            requiresAuth: true
        )
    }

    // Тесты предмета.
    func fetchAssessments(subjectId: UUID) async throws -> [Assessment] {
        let response: APIEnvelope<[AssessmentDto]> = try await api.request(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/assessments",
            method: .get,
            requiresAuth: true
        )
        return response.data.map { $0.toDomain() }
    }

    // Создаёт тест.
    func createAssessment(
        subjectId: UUID,
        name: String,
        description: String?,
        code: String?,
        status: AssessmentStatus,
        availableFrom: Date?,
        availableUntil: Date?,
        durationMinutes: Int,
        questionsCount: Int,
        timezone: String?,
        passingScore: Decimal,
        maxAttempts: Int?,
        shuffleQuestions: Bool,
        showResultsImmediately: Bool,
        isDefault: Bool
    ) async throws -> Assessment {
        let body = AdminAssessmentRequestDto(
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            description: description,
            code: code,
            status: status.rawValue,
            availableFrom: Self.isoString(availableFrom),
            availableUntil: Self.isoString(availableUntil),
            durationMinutes: durationMinutes,
            questionsCount: questionsCount,
            timezone: timezone,
            passingScore: NSDecimalNumber(decimal: passingScore).doubleValue,
            maxAttempts: maxAttempts,
            shuffleQuestions: shuffleQuestions,
            showResultsImmediately: showResultsImmediately,
            isDefault: isDefault
        )
        let response: APIEnvelope<AssessmentDto> = try await api.request(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/assessments",
            method: .post,
            body: body,
            requiresAuth: true
        )
        return response.data.toDomain()
    }

    // Обновляет тест готовым телом запроса.
    func updateAssessment(
        assessmentId: UUID,
        request: AdminAssessmentRequestDto
    ) async throws -> Assessment {
        let response: APIEnvelope<AssessmentDto> = try await api.request(
            endpoint: "/api/mobile/admin/assessments/\(assessmentId.uuidString.lowercased())",
            method: .patch,
            body: request,
            requiresAuth: true
        )
        return response.data.toDomain()
    }

    // Обновляет тест из модели.
    func updateAssessment(_ assessment: Assessment) async throws -> Assessment {
        let request = AdminAssessmentRequestDto(
            name: assessment.name,
            description: assessment.description,
            code: assessment.code,
            status: assessment.status.rawValue,
            availableFrom: Self.isoString(assessment.availableFrom),
            availableUntil: Self.isoString(assessment.availableUntil),
            durationMinutes: assessment.durationMinutes,
            questionsCount: assessment.questionsCount,
            timezone: assessment.timezone,
            passingScore: NSDecimalNumber(decimal: assessment.passingScore).doubleValue,
            maxAttempts: assessment.maxAttempts,
            shuffleQuestions: assessment.shuffleQuestions,
            showResultsImmediately: assessment.showResultsImmediately,
            isDefault: assessment.isDefault
        )
        return try await updateAssessment(assessmentId: assessment.id, request: request)
    }

    // Удаляет тест.
    func deleteAssessment(assessmentId: UUID) async throws {
        try await api.requestVoid(
            endpoint: "/api/mobile/admin/assessments/\(assessmentId.uuidString.lowercased())",
            method: .delete,
            requiresAuth: true
        )
    }

    // Дата в ISO8601 без долей секунды.
    private static func isoString(_ date: Date?) -> String? {
        guard let date else { return nil }
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.string(from: date)
    }
    
    // Попытки по предмету.
    func fetchStudentResults(subjectId: UUID?) async throws -> [StudentAttemptRecord] {
        var filter = AdminResultsFilter()
        filter.subjectId = subjectId
        return try await fetchStudentResults(filter: filter)
    }

    // Попытки с фильтрами: менеджер видит все, студент только свои.
    func fetchStudentResults(filter: AdminResultsFilter) async throws -> [StudentAttemptRecord] {
        let response: APIEnvelope<[AttemptDto]> = try await api.request(
            endpoint: "/api/mobile/attempts",
            method: .get,
            queryItems: filter.queryItems,
            requiresAuth: true
        )
        return response.data.map { $0.toStudentAttemptRecord() }
    }

    // Статистика результатов, доступна менеджерам.
    func fetchAdminStats(filter: AdminResultsFilter) async throws -> AdminStatsDto {
        let response: APIEnvelope<AdminStatsDto> = try await api.request(
            endpoint: "/api/mobile/admin/stats",
            method: .get,
            queryItems: filter.queryItems,
            requiresAuth: true
        )
        return response.data
    }
    
    // Все пользователи.
    func fetchAllUsers() async throws -> [UserProfile] {
        let response: APIEnvelope<[UserDto]> = try await api.request(
            endpoint: "/api/mobile/admin/users",
            method: .get,
            requiresAuth: true
        )
        return response.data.map { $0.toDomain() }
    }

    // Меняет роль. Сервер сам проверяет защищённых и последнего администратора.
    func updateUser(userId: UUID, role: UserRole) async throws -> UserProfile {
        let body = AdminUpdateUserRequestDto(
            fullName: nil,
            role: role.rawValue,
            status: nil,
            directionId: nil
        )
        let response: APIEnvelope<UserDto> = try await api.request(
            endpoint: "/api/mobile/admin/users/\(userId.uuidString.lowercased())",
            method: .patch,
            body: body,
            requiresAuth: true
        )
        return response.data.toDomain()
    }
    
    // Создаёт пользователя со случайным паролем.
    func addUser(fullName: String, email: String, direction: String, role: UserRole) async throws -> UserProfile {
        return try await createUserWithPassword(
            fullName: fullName,
            email: email,
            password: "TempPass\(Int.random(in: 1000...9999))!",
            directionId: nil,
            role: role
        )
    }
    
    // Создаёт пользователя с заданным паролем.
    func createUserWithPassword(
        fullName: String,
        email: String,
        password: String,
        directionId: UUID?,
        role: UserRole
    ) async throws -> UserProfile {
        let body = AdminCreateUserRequestDto(
            fullName: fullName.trimmingCharacters(in: .whitespacesAndNewlines),
            email: email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
            password: password,
            role: role.rawValue,
            directionId: directionId?.uuidString.lowercased()
        )
        
        let response: APIEnvelope<UserDto> = try await api.request(
            endpoint: "/api/mobile/admin/users",
            method: .post,
            body: body,
            requiresAuth: true
        )
        return response.data.toDomain()
    }
    
    // Удаляет пользователя.
    func deleteUser(userId: UUID) async throws {
        try await api.requestVoid(
            endpoint: "/api/mobile/admin/users/\(userId.uuidString.lowercased())",
            method: .delete,
            requiresAuth: true
        )
    }
}
