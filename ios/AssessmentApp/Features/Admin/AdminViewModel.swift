import Foundation
import Combine

enum AdminAssessmentValidationError: LocalizedError {
    case invalid(String)

    var errorDescription: String? {
        switch self {
        case .invalid(let message):
            return message
        }
    }
}

struct QuestionGenerationJob: Equatable, Identifiable {
    let jobId: String
    let subjectId: UUID
    var assessmentId: UUID?
    var status: String
    var requested: Int
    var created: Int
    var skipped: Int
    var error: String?
    var connectionUnstable: Bool
    var pollingPausedReason: String?
    var isRestored: Bool

    var id: String {
        jobId.isEmpty ? "\(subjectId.uuidString)-starting" : jobId
    }

    var isActive: Bool {
        status == "queued" || status == "running"
    }

    var isDone: Bool {
        status == "done"
    }

    var isFailed: Bool {
        status == "failed"
    }

    var isCancelled: Bool {
        status == "cancelled"
    }

    var isTerminal: Bool {
        isDone || isFailed || isCancelled
    }

    var isUnknownStatus: Bool {
        !isActive && !isTerminal
    }

    var isPartial: Bool {
        isDone && created > 0 && !serverErrorText.isEmpty
    }

    var progress: Double? {
        guard requested > 0 else { return nil }
        return min(1, max(0, Double(created) / Double(requested)))
    }

    var title: String {
        if pollingPausedReason != nil {
            return "Отслеживание приостановлено"
        }
        if isRestored && isActive {
            return "Проверяем статус задачи…"
        }
        switch status {
        case "queued":
            return "Задача в очереди"
        case "running":
            return "Генерация выполняется"
        case "done":
            return "Генерация завершена"
        case "failed":
            return "Генерация завершилась с ошибкой"
        case "cancelled":
            return "Генерация отменена"
        default:
            return "Неизвестный статус задачи"
        }
    }

    var message: String {
        if isDone {
            var lines: [String] = []
            if requested > 0 {
                lines.append("Готово: добавлено \(created) из \(requested).")
            } else {
                lines.append("Готово: добавлено вопросов: \(created).")
            }
            if skipped > 0 {
                lines.append("Пропущено: \(skipped).")
            }
            if !serverErrorText.isEmpty {
                lines.append(serverErrorText)
            }
            return lines.joined(separator: "\n")
        }

        if isFailed {
            var lines = ["Не удалось сгенерировать вопросы."]
            if created > 0 {
                lines.append("Уже сохранено вопросов: \(created).")
            }
            if !serverErrorText.isEmpty {
                lines.append(serverErrorText)
            }
            return lines.joined(separator: "\n")
        }

        if isCancelled {
            if !serverErrorText.isEmpty {
                return serverErrorText
            }
            return "Генерация отменена. Уже созданные вопросы сохранены."
        }

        if connectionUnstable && isActive {
            return "Связь нестабильна — продолжаем ждать ответа сервера…"
        }

        if isRestored && isActive {
            return "Проверяем статус задачи…"
        }

        if isActive {
            if requested > 0 {
                return "Генерация выполняется на сервере. Создано \(created) из \(requested)."
            }
            return "Генерация выполняется на сервере."
        }

        if status == "unknown" {
            return "Сервер не сообщил статус задачи. Проверьте статус снова или сбросьте задачу."
        }
        return "Неизвестный статус задачи: «\(status)». Проверьте статус снова или сбросьте задачу."
    }

    private var serverErrorText: String {
        error?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    init(
        jobId: String,
        subjectId: UUID,
        status: String,
        requested: Int = 0,
        created: Int = 0,
        skipped: Int = 0,
        error: String? = nil,
        isRestored: Bool = false,
        assessmentId: UUID? = nil
    ) {
        self.jobId = jobId
        self.subjectId = subjectId
        self.assessmentId = assessmentId
        self.status = status
        self.requested = requested
        self.created = created
        self.skipped = skipped
        self.error = error
        self.connectionUnstable = false
        self.pollingPausedReason = nil
        self.isRestored = isRestored
    }

    init(
        dto: QuestionGenerationJobDto,
        subjectId: UUID,
        fallbackJobId: String = "",
        assessmentId: UUID? = nil
    ) {
        let dtoStatus = dto.status?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        self.init(
            jobId: dto.jobId.isEmpty ? fallbackJobId : dto.jobId,
            subjectId: subjectId,
            status: dtoStatus.isEmpty ? "unknown" : dtoStatus,
            requested: dto.requested ?? 0,
            created: dto.created ?? 0,
            skipped: dto.skipped ?? 0,
            error: dto.error,
            assessmentId: assessmentId
        )
    }

    init(restoredJobId: String, subjectId: UUID, assessmentId: UUID? = nil) {
        self.init(
            jobId: restoredJobId,
            subjectId: subjectId,
            status: "queued",
            isRestored: true,
            assessmentId: assessmentId
        )
    }
}

@MainActor
final class AdminViewModel: ObservableObject {
    @Published var subjects: [Subject] = []
    @Published var availableModels: [String] = []
    @Published var availableModelInfos: [AiModelDto] = []
    @Published var aiPrompts: [PromptDto] = []
    @Published var selectedGenerationModelCode: String = ""
    @Published var activeGenerationPromptCode: String = "question_generation"
    @Published var activeGenerationPromptBody: String = ""
    @Published var selectedGradingModelCode: String = ""
    @Published var activeGradingPromptCode: String = "answer_evaluation"
    @Published var activeGradingPromptBody: String = ""
    @Published var aiHasApiKey: Bool = false
    @Published var aiApiKeyHint: String?
    @Published var isSavingAiApiKey = false
    @Published var isLoadingAiModels = false
    @Published var aiApiKeyMessage: String?
    @Published var aiApiKeyError: String?

    @Published var generationJobs: [UUID: QuestionGenerationJob] = [:]
    @Published var generationErrors: [UUID: String] = [:]
    @Published var startingGenerationSubjectIds: Set<UUID> = []
    @Published var cancellingGenerationSubjectIds: Set<UUID> = []
    @Published var isSavingSubjectSettings = false

    @Published var studentResults: [StudentAttemptRecord] = []
    @Published var resultsFilter = AdminResultsFilter()
    @Published var stats: AdminStatsDto?
    @Published var isLoadingResults = false
    @Published var resultsErrorMessage: String?
    @Published var statsDirectionOptions: [AdminDirectionStatsDto] = []
    @Published var statsStudentOptions: [AdminStudentStatsDto] = []
    @Published var users: [UserProfile] = []
    @Published var isLoading = false
    @Published var errorMessage: String?

    private let adminService = RemoteAdminService.shared
    private let subjectService = RemoteSubjectService.shared

    private let generationJobsDefaultsKey = "ai-assessment.admin.generationJobs"
    private let generationAssessmentIdsDefaultsKey = "ai-assessment.admin.generationAssessmentIds"
    private let generationPollInterval: TimeInterval = 2
    private let generationSilenceTimeout: TimeInterval = 10 * 60
    private let generationTotalTimeout: TimeInterval = 30 * 60

    private var loadedGenerationModelCode = ""
    private var loadedGenerationPromptBody = ""
    private var loadedGradingModelCode = ""
    private var loadedGradingPromptBody = ""
    private var generationPollingHandles: [UUID: GenerationPollingHandle] = [:]

    private struct GenerationPollingHandle {
        let token: UUID
        let task: Task<Void, Never>
    }

    func loadAllData(includeUsers: Bool = true, includeAi: Bool = true) async {
        isLoading = true
        errorMessage = nil

        do {
            subjects = try await subjectService.fetchSubjects()

            removeDeletedSubjectGenerationState()
            restoreGenerationJobs()

            // Отказ по попыткам не должен скрывать остальные разделы админки.
            await loadResults()

            if includeUsers {
                users = (try? await adminService.fetchAllUsers()) ?? []
            }
        } catch {
            errorMessage = error.localizedDescription
        }

        if includeAi, let aiError = await loadAiConfiguration() {
            errorMessage = mergeError(errorMessage, with: aiError)
        }

        isLoading = false
    }

    private func mergeError(_ current: String?, with new: String) -> String {
        guard let current, !current.isEmpty else { return new }
        return "\(current)\n\(new)"
    }

    private func loadAiConfiguration() async -> String? {
        do {
            let aiConfig = try await adminService.fetchAiConfiguration()
            applyAiConfiguration(aiConfig)
            return nil
        } catch {
            return "Не удалось загрузить настройки ИИ: \(error.localizedDescription)"
        }
    }

    /// Ручное обновление списка моделей/настроек ИИ с сервера
    /// (кнопка «Обновить список», как в Android).
    func reloadAiModels() async {
        isLoadingAiModels = true
        if let aiError = await loadAiConfiguration() {
            errorMessage = mergeError(errorMessage, with: aiError)
        }
        isLoadingAiModels = false
    }

    private func applyAiConfiguration(_ aiConfig: AiPayloadDto) {
        let modelInfos = (aiConfig.models ?? [])
            .filter { $0.isActive ?? true }
        availableModelInfos = modelInfos
        let models = modelInfos.map { $0.code }
        availableModels = models
        aiPrompts = aiConfig.prompts ?? []
        aiHasApiKey = aiConfig.hasApiKey ?? false
        aiApiKeyHint = aiConfig.apiKeyHint

        if let generationSetting = aiConfig.settings?.first(where: { $0.purpose == "generation" }) {
            selectedGenerationModelCode = generationSetting.modelCode
        } else if let firstModel = models.first {
            selectedGenerationModelCode = firstModel
        } else {
            selectedGenerationModelCode = ""
        }

        if let gradingSetting = aiConfig.settings?.first(where: { $0.purpose == "evaluation" }) {
            selectedGradingModelCode = gradingSetting.modelCode
        } else if let firstModel = models.first {
            selectedGradingModelCode = firstModel
        } else {
            selectedGradingModelCode = ""
        }

        if let generationPrompt = prompt(code: "question_generation", purpose: "generation") {
            activeGenerationPromptCode = generationPrompt.code
            activeGenerationPromptBody = generationPrompt.body ?? ""
        } else {
            activeGenerationPromptCode = "question_generation"
            activeGenerationPromptBody = ""
        }

        if let gradingPrompt = prompt(code: "answer_evaluation", purpose: "evaluation") {
            activeGradingPromptCode = gradingPrompt.code
            activeGradingPromptBody = gradingPrompt.body ?? ""
        } else {
            activeGradingPromptCode = "answer_evaluation"
            activeGradingPromptBody = ""
        }

        loadedGenerationModelCode = selectedGenerationModelCode
        loadedGenerationPromptBody = activeGenerationPromptBody
        loadedGradingModelCode = selectedGradingModelCode
        loadedGradingPromptBody = activeGradingPromptBody
    }

    private func prompt(code: String, purpose: String) -> PromptDto? {
        if let exact = aiPrompts.first(where: { $0.code == code }) {
            return exact
        }
        return aiPrompts.first(where: { $0.purpose == purpose })
    }

    // MARK: - Результаты и статистика

    /// Загружает статистику и попытки с текущими фильтрами. Если один из
    /// запросов не удался, второй всё равно обновляется, а ошибка показывается
    /// отдельно от общих ошибок админки.
    func loadResults() async {
        let filter = resultsFilter
        isLoadingResults = true
        resultsErrorMessage = nil
        var errors: [String] = []

        do {
            let newStats = try await adminService.fetchAdminStats(filter: filter)
            stats = newStats
            if filter.isEmpty {
                statsDirectionOptions = newStats.directions
                statsStudentOptions = newStats.students
            }
        } catch {
            errors.append("Не удалось загрузить статистику: \(error.localizedDescription)")
        }

        do {
            studentResults = try await adminService.fetchStudentResults(filter: filter)
        } catch {
            errors.append("Не удалось загрузить попытки: \(error.localizedDescription)")
        }

        resultsErrorMessage = errors.isEmpty ? nil : errors.joined(separator: "\n")
        isLoadingResults = false
    }

    func resetResultsFilter() async {
        resultsFilter = AdminResultsFilter()
        await loadResults()
    }

    // MARK: - Пользователи

    /// Меняет роль существующего пользователя через PATCH. Ошибки сервера
    /// (защищённый администратор, последний администратор, собственная роль)
    /// возвращаются в UI без подмены локальным состоянием.
    func updateUserRole(_ user: UserProfile, to role: UserRole) async -> String? {
        guard role != user.role else { return nil }
        do {
            let updated = try await adminService.updateUser(userId: user.id, role: role)
            if let idx = users.firstIndex(where: { $0.id == user.id }) {
                users[idx] = updated
            }
            return nil
        } catch {
            let message = "Не удалось изменить роль: \(error.localizedDescription)"
            errorMessage = message
            return message
        }
    }

    // MARK: - Сохранение дисциплины и глобальных настроек ИИ

    func saveSubjectSettings(_ updated: Subject) async -> String? {
        guard !isSavingSubjectSettings else {
            return "Сохранение уже выполняется."
        }
        errorMessage = nil
        isSavingSubjectSettings = true
        defer { isSavingSubjectSettings = false }

        do {
            try await adminService.updateSubjectSettings(updated)
        } catch {
            return recordSaveError("Не удалось сохранить параметры дисциплины: \(error.localizedDescription)")
        }

        if let idx = subjects.firstIndex(where: { $0.id == updated.id }) {
            var merged = updated
            // Тесты предмета сохраняются отдельными запросами. Не затираем
            // локальный список (и его счётчики) устаревшей копией экрана.
            merged.assessments = subjects[idx].assessments
            subjects[idx] = merged
        }
        return nil
    }

    // MARK: - CRUD тестов предмета

    /// Загружает тесты предмета для админских форм и обновляет локальный список.
    func loadAssessments(for subjectId: UUID) async throws -> [Assessment] {
        let fetched = try await adminService.fetchAssessments(subjectId: subjectId)
        applyAssessments(fetched, for: subjectId)
        return subjects.first(where: { $0.id == subjectId })?.assessments ?? fetched
    }

    func createAssessment(for subjectId: UUID, from draft: Assessment) async throws -> Assessment {
        let request = try validatedAssessmentRequest(from: draft)
        let created = try await adminService.createAssessment(
            subjectId: subjectId,
            name: request.name ?? "",
            description: request.description,
            code: request.code,
            status: draft.status,
            availableFrom: draft.availableFrom,
            availableUntil: draft.availableUntil,
            durationMinutes: request.durationMinutes ?? draft.durationMinutes,
            questionsCount: request.questionsCount ?? draft.questionsCount,
            timezone: request.timezone,
            passingScore: draft.passingScore,
            maxAttempts: request.maxAttempts,
            shuffleQuestions: draft.shuffleQuestions,
            showResultsImmediately: draft.showResultsImmediately,
            isDefault: draft.isDefault
        )
        upsertAssessment(created, for: subjectId)
        if let fetched = try? await adminService.fetchAssessments(subjectId: subjectId) {
            applyAssessments(fetched, for: subjectId)
        }
        return subjects.first(where: { $0.id == subjectId })?
            .assessments.first(where: { $0.id == created.id }) ?? created
    }

    func updateAssessment(_ assessment: Assessment) async throws -> Assessment {
        let request = try validatedAssessmentRequest(from: assessment)
        let updated = try await adminService.updateAssessment(
            assessmentId: assessment.id,
            request: request
        )
        upsertAssessment(updated, for: updated.subjectId)
        if let fetched = try? await adminService.fetchAssessments(subjectId: updated.subjectId) {
            applyAssessments(fetched, for: updated.subjectId)
        }
        return subjects.first(where: { $0.id == updated.subjectId })?
            .assessments.first(where: { $0.id == updated.id }) ?? updated
    }

    func deleteAssessment(_ assessment: Assessment) async throws {
        if assessment.isDefault {
            throw AdminAssessmentValidationError.invalid(
                "Нельзя удалить тест по умолчанию. Сначала назначьте другой тест основным."
            )
        }
        if let completedAttempts = assessment.completedAttempts, completedAttempts > 0 {
            throw AdminAssessmentValidationError.invalid(
                "Нельзя удалить тест, по которому уже есть попытки студентов."
            )
        }
        if let subject = subjects.first(where: { $0.id == assessment.subjectId }),
           subject.assessments.count <= 1 {
            throw AdminAssessmentValidationError.invalid("У дисциплины должен остаться хотя бы один тест.")
        }

        try await adminService.deleteAssessment(assessmentId: assessment.id)
        if let idx = subjects.firstIndex(where: { $0.id == assessment.subjectId }) {
            subjects[idx].assessments.removeAll(where: { $0.id == assessment.id })
        }
        if let fetched = try? await adminService.fetchAssessments(subjectId: assessment.subjectId) {
            applyAssessments(fetched, for: assessment.subjectId)
        }
    }

    func validatedAssessmentRequest(
        from assessment: Assessment
    ) throws -> AdminAssessmentRequestDto {
        let name = assessment.name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty else {
            throw AdminAssessmentValidationError.invalid("Укажите название теста.")
        }
        guard (1...1440).contains(assessment.durationMinutes) else {
            throw AdminAssessmentValidationError.invalid("Длительность теста должна быть от 1 до 1440 минут.")
        }
        guard (1...500).contains(assessment.questionsCount) else {
            throw AdminAssessmentValidationError.invalid("Количество вопросов должно быть от 1 до 500.")
        }
        guard assessment.passingScore >= 0, assessment.passingScore <= 100 else {
            throw AdminAssessmentValidationError.invalid("Проходной балл должен быть от 0 до 100.")
        }
        if let maxAttempts = assessment.maxAttempts, maxAttempts < 1 {
            throw AdminAssessmentValidationError.invalid("Лимит попыток должен быть не меньше 1.")
        }
        if let from = assessment.availableFrom,
           let until = assessment.availableUntil,
           until < from {
            throw AdminAssessmentValidationError.invalid(
                "Дата окончания теста не может быть раньше даты начала."
            )
        }
        let timezone = assessment.timezone.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !timezone.isEmpty else {
            throw AdminAssessmentValidationError.invalid("Укажите часовой пояс теста.")
        }

        return AdminAssessmentRequestDto(
            name: name,
            description: Self.normalizedOptionalText(assessment.description),
            code: Self.normalizedOptionalText(assessment.code),
            status: assessment.status.rawValue,
            availableFrom: Self.isoString(assessment.availableFrom),
            availableUntil: Self.isoString(assessment.availableUntil),
            durationMinutes: assessment.durationMinutes,
            questionsCount: assessment.questionsCount,
            timezone: timezone,
            passingScore: NSDecimalNumber(decimal: assessment.passingScore).doubleValue,
            maxAttempts: assessment.maxAttempts,
            shuffleQuestions: assessment.shuffleQuestions,
            showResultsImmediately: assessment.showResultsImmediately,
            isDefault: assessment.isDefault
        )
    }

    private static func normalizedOptionalText(_ value: String?) -> String? {
        guard let value else { return nil }
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    private static func isoString(_ date: Date?) -> String? {
        guard let date else { return nil }
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.string(from: date)
    }

    private func upsertAssessment(_ assessment: Assessment, for subjectId: UUID) {
        guard let idx = subjects.firstIndex(where: { $0.id == subjectId }) else { return }
        if let assessmentIdx = subjects[idx].assessments.firstIndex(where: { $0.id == assessment.id }) {
            let old = subjects[idx].assessments[assessmentIdx]
            var merged = assessment
            merged.completedAttempts = assessment.completedAttempts ?? old.completedAttempts
            merged.bestScore = assessment.bestScore ?? old.bestScore
            subjects[idx].assessments[assessmentIdx] = merged
        } else {
            subjects[idx].assessments.append(assessment)
        }
    }

    private func applyAssessments(_ fetched: [Assessment], for subjectId: UUID) {
        guard let idx = subjects.firstIndex(where: { $0.id == subjectId }) else { return }
        let existing = Dictionary(
            uniqueKeysWithValues: subjects[idx].assessments.map { ($0.id, $0) }
        )
        subjects[idx].assessments = fetched.map { fetchedAssessment in
            var merged = fetchedAssessment
            if let old = existing[fetchedAssessment.id] {
                merged.completedAttempts = fetchedAssessment.completedAttempts ?? old.completedAttempts
                merged.bestScore = fetchedAssessment.bestScore ?? old.bestScore
            }
            return merged
        }
    }

    /// Глобальные настройки ИИ сохраняются отдельно от параметров дисциплины.
    func saveAiConfiguration() async -> String? {
        guard !isSavingSubjectSettings else {
            return "Сохранение уже выполняется."
        }

        let generationModelChanged = selectedGenerationModelCode != loadedGenerationModelCode
        let generationPromptChanged = activeGenerationPromptBody != loadedGenerationPromptBody
        let gradingModelChanged = selectedGradingModelCode != loadedGradingModelCode
        let gradingPromptChanged = activeGradingPromptBody != loadedGradingPromptBody

        if generationModelChanged && selectedGenerationModelCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return recordSaveError("Выберите модель для генерации вопросов.")
        }
        if generationPromptChanged {
            if activeGenerationPromptCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return recordSaveError("Не выбран системный промпт генерации вопросов.")
            }
            if activeGenerationPromptBody.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return recordSaveError("Системный промпт генерации вопросов не может быть пустым.")
            }
        }
        if gradingModelChanged && selectedGradingModelCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return recordSaveError("Выберите модель для проверки ответов.")
        }
        if gradingPromptChanged {
            if activeGradingPromptCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return recordSaveError("Не выбран системный промпт проверки ответов.")
            }
            if activeGradingPromptBody.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return recordSaveError("Системный промпт проверки ответов не может быть пустым.")
            }
        }

        errorMessage = nil
        isSavingSubjectSettings = true
        defer { isSavingSubjectSettings = false }

        if generationModelChanged {
            do {
                try await adminService.updateAiModelSetting(
                    purpose: "generation",
                    modelCode: selectedGenerationModelCode
                )
                loadedGenerationModelCode = selectedGenerationModelCode
            } catch {
                return recordSaveError("Не удалось сохранить модель генерации вопросов: \(error.localizedDescription)")
            }
        }

        if generationPromptChanged {
            do {
                try await adminService.updatePromptBody(
                    code: activeGenerationPromptCode,
                    bodyText: activeGenerationPromptBody
                )
                loadedGenerationPromptBody = activeGenerationPromptBody
            } catch {
                return recordSaveError("Не удалось сохранить промпт генерации вопросов: \(error.localizedDescription)")
            }
        }

        if gradingModelChanged {
            do {
                try await adminService.updateAiModelSetting(
                    purpose: "evaluation",
                    modelCode: selectedGradingModelCode
                )
                loadedGradingModelCode = selectedGradingModelCode
            } catch {
                return recordSaveError("Не удалось сохранить модель проверки ответов: \(error.localizedDescription)")
            }
        }

        if gradingPromptChanged {
            do {
                try await adminService.updatePromptBody(
                    code: activeGradingPromptCode,
                    bodyText: activeGradingPromptBody
                )
                loadedGradingPromptBody = activeGradingPromptBody
            } catch {
                return recordSaveError("Не удалось сохранить промпт проверки ответов: \(error.localizedDescription)")
            }
        }

        return nil
    }

    private func recordSaveError(_ message: String) -> String {
        errorMessage = message
        return message
    }

    // MARK: - API-ключ модели

    /// Ключ модели живёт только на сервере: локально не сохраняем и не логируем.
    @discardableResult
    func saveAiApiKey(_ key: String) async -> Bool {
        let trimmed = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            aiApiKeyMessage = nil
            aiApiKeyError = "Введите API-ключ."
            return false
        }
        guard !isSavingAiApiKey else { return false }

        aiApiKeyMessage = nil
        aiApiKeyError = nil
        isSavingAiApiKey = true
        defer { isSavingAiApiKey = false }

        do {
            let status = try await adminService.updateAiApiKey(trimmed)
            aiHasApiKey = status.hasApiKey ?? true
            aiApiKeyHint = status.apiKeyHint
            aiApiKeyMessage = "Ключ сохранён на сервере."
            return true
        } catch {
            aiApiKeyError = "Не удалось сохранить ключ: \(error.localizedDescription)"
            return false
        }
    }

    @discardableResult
    func removeAiApiKey() async -> Bool {
        guard !isSavingAiApiKey else { return false }

        aiApiKeyMessage = nil
        aiApiKeyError = nil
        isSavingAiApiKey = true
        defer { isSavingAiApiKey = false }

        do {
            let status = try await adminService.updateAiApiKey(nil)
            aiHasApiKey = status.hasApiKey ?? false
            aiApiKeyHint = status.apiKeyHint
            aiApiKeyMessage = status.hasApiKey == true
                ? "Сохранённый ключ удалён, используется ключ сервера."
                : "Сохранённый ключ удалён."
            return true
        } catch {
            aiApiKeyError = "Не удалось удалить ключ: \(error.localizedDescription)"
            return false
        }
    }

    // MARK: - Генерация вопросов

    func startGeneration(for subjectId: UUID, count: Int, assessmentId: UUID? = nil) async {
        guard (1...50).contains(count) else {
            generationErrors[subjectId] = "Укажите количество вопросов от 1 до 50."
            return
        }
        guard let subject = subjects.first(where: { $0.id == subjectId }) else { return }
        if let assessmentId,
           !subject.assessments.contains(where: { $0.id == assessmentId }) {
            generationErrors[subjectId] = "Выбранный тест не найден у дисциплины."
            return
        }
        guard !startingGenerationSubjectIds.contains(subjectId) else { return }

        if let existingJob = generationJobs[subjectId], !existingJob.isTerminal {
            if existingJob.jobId.isEmpty {
                generationErrors[subjectId] = "Задача генерации уже запускается. Дождитесь ответа сервера."
            } else {
                generationErrors[subjectId] = "Предыдущая задача генерации не завершена (в том числе в другом тесте). Дождитесь её завершения или отмените её."
            }
            return
        }

        let previousJob = generationJobs[subjectId]
        startingGenerationSubjectIds.insert(subjectId)
        generationErrors.removeValue(forKey: subjectId)
        generationJobs[subjectId] = QuestionGenerationJob(
            jobId: "",
            subjectId: subjectId,
            status: "queued",
            requested: count,
            assessmentId: assessmentId
        )
        defer { startingGenerationSubjectIds.remove(subjectId) }

        do {
            let dto = try await adminService.startQuestionGeneration(
                subjectId: subjectId,
                count: count,
                assessmentId: assessmentId
            )

            guard subjects.contains(where: { $0.id == subjectId }),
                  let currentJob = generationJobs[subjectId],
                  currentJob.jobId.isEmpty else {
                return
            }

            let jobId = dto.jobId.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !jobId.isEmpty else {
                rollbackStartingGeneration(for: subjectId, previousJob: previousJob)
                generationErrors[subjectId] = "Сервер не вернул идентификатор задачи генерации."
                return
            }

            let job = QuestionGenerationJob(
                dto: dto,
                subjectId: subjectId,
                fallbackJobId: jobId,
                assessmentId: assessmentId
            )
            applyGenerationJob(job)

            if job.isUnknownStatus {
                pauseUnknownGeneration(for: subjectId, jobId: job.jobId, status: job.status)
            } else if job.isActive {
                startGenerationPolling(for: subjectId, jobId: job.jobId, immediate: false)
            }
        } catch {
            if subjects.contains(where: { $0.id == subjectId }),
               let currentJob = generationJobs[subjectId],
               currentJob.jobId.isEmpty {
                rollbackStartingGeneration(for: subjectId, previousJob: previousJob)
                generationErrors[subjectId] = "Не удалось запустить генерацию вопросов: \(error.localizedDescription)"
            }
        }
    }

    private func rollbackStartingGeneration(for subjectId: UUID, previousJob: QuestionGenerationJob?) {
        if let previousJob {
            generationJobs[subjectId] = previousJob
        } else {
            generationJobs.removeValue(forKey: subjectId)
        }
    }

    func cancelGeneration(for subjectId: UUID) async {
        guard let currentJob = generationJobs[subjectId] else {
            generationErrors[subjectId] = "Задача генерации не найдена."
            return
        }
        guard !currentJob.jobId.isEmpty else {
            generationErrors[subjectId] = "Задача ещё запускается. Повторите отмену после получения идентификатора."
            return
        }
        guard currentJob.isActive else {
            generationErrors[subjectId] = "Отменить можно только незавершённую задачу."
            return
        }
        guard !cancellingGenerationSubjectIds.contains(subjectId) else { return }

        cancellingGenerationSubjectIds.insert(subjectId)
        generationErrors.removeValue(forKey: subjectId)
        defer { cancellingGenerationSubjectIds.remove(subjectId) }

        do {
            let dto = try await adminService.cancelGeneration(jobId: currentJob.jobId)

            guard subjects.contains(where: { $0.id == subjectId }),
                  generationJobs[subjectId]?.jobId == currentJob.jobId else {
                return
            }

            let job = QuestionGenerationJob(
                dto: dto,
                subjectId: subjectId,
                fallbackJobId: currentJob.jobId,
                assessmentId: currentJob.assessmentId
            )
            applyGenerationJob(job)

            if job.isUnknownStatus {
                pauseUnknownGeneration(for: subjectId, jobId: job.jobId, status: job.status)
                stopGenerationPolling(for: subjectId)
            } else if job.isTerminal {
                stopGenerationPolling(for: subjectId)
            } else if job.isActive, generationPollingHandles[subjectId] == nil {
                startGenerationPolling(for: subjectId, jobId: job.jobId, immediate: false)
            }
        } catch {
            if subjects.contains(where: { $0.id == subjectId }),
               generationJobs[subjectId]?.jobId == currentJob.jobId {
                generationErrors[subjectId] = "Не удалось отменить генерацию вопросов: \(error.localizedDescription)"
            }
        }
    }

    func dismissGeneration(for subjectId: UUID) {
        guard let job = generationJobs[subjectId], job.isTerminal else { return }
        stopGenerationPolling(for: subjectId)
        generationJobs.removeValue(forKey: subjectId)
        generationErrors.removeValue(forKey: subjectId)
        removePersistedGenerationJob(for: subjectId)
    }

    func retryGenerationPolling(for subjectId: UUID) {
        guard subjects.contains(where: { $0.id == subjectId }),
              let job = generationJobs[subjectId],
              !job.jobId.isEmpty,
              !job.isTerminal else {
            return
        }

        generationErrors.removeValue(forKey: subjectId)
        guard var updatedJob = generationJobs[subjectId], updatedJob.jobId == job.jobId else { return }
        updatedJob.pollingPausedReason = nil
        updatedJob.connectionUnstable = false
        generationJobs[subjectId] = updatedJob

        startGenerationPolling(for: subjectId, jobId: job.jobId, immediate: true)
    }

    func resetGeneration(for subjectId: UUID) {
        guard let job = generationJobs[subjectId],
              job.isUnknownStatus || job.pollingPausedReason != nil else {
            return
        }
        stopGenerationPolling(for: subjectId)
        generationJobs.removeValue(forKey: subjectId)
        generationErrors.removeValue(forKey: subjectId)
        removePersistedGenerationJob(for: subjectId)
    }

    private func startGenerationPolling(for subjectId: UUID, jobId: String, immediate: Bool) {
        stopGenerationPolling(for: subjectId)

        let token = UUID()
        let task = Task { [weak self] in
            guard let self else { return }
            await self.pollGeneration(
                subjectId: subjectId,
                jobId: jobId,
                token: token,
                immediate: immediate
            )
        }
        generationPollingHandles[subjectId] = GenerationPollingHandle(token: token, task: task)
    }

    private func stopGenerationPolling(for subjectId: UUID) {
        guard let handle = generationPollingHandles.removeValue(forKey: subjectId) else { return }
        handle.task.cancel()
    }

    private func finishGenerationPolling(for subjectId: UUID, token: UUID) {
        guard let handle = generationPollingHandles[subjectId], handle.token == token else { return }
        generationPollingHandles.removeValue(forKey: subjectId)
    }

    private func pollGeneration(
        subjectId: UUID,
        jobId: String,
        token: UUID,
        immediate: Bool
    ) async {
        let startedAt = Date()
        var lastResponseAt = Date()
        var sleepBeforeFirstAttempt = !immediate

        defer {
            finishGenerationPolling(for: subjectId, token: token)
        }

        while !Task.isCancelled {
            if sleepBeforeFirstAttempt {
                try? await Task.sleep(nanoseconds: UInt64(generationPollInterval * 1_000_000_000))
                sleepBeforeFirstAttempt = false
                if Task.isCancelled { return }
            }

            guard generationPollingHandles[subjectId]?.token == token,
                  generationJobs[subjectId]?.jobId == jobId else {
                return
            }

            let now = Date()
            if now.timeIntervalSince(lastResponseAt) >= generationSilenceTimeout {
                pauseGeneration(
                    for: subjectId,
                    jobId: jobId,
                    reason: "Более 10 минут нет ответа сервера. Автоматическое обновление приостановлено — задача не отменена."
                )
                return
            }
            if now.timeIntervalSince(startedAt) >= generationTotalTimeout {
                pauseGeneration(
                    for: subjectId,
                    jobId: jobId,
                    reason: "Ожидание статуса длится более 30 минут. Автоматическое обновление приостановлено — задача не отменена."
                )
                return
            }

            do {
                let dto = try await adminService.fetchGenerationJob(jobId: jobId)

                guard !Task.isCancelled,
                      generationPollingHandles[subjectId]?.token == token,
                      generationJobs[subjectId]?.jobId == jobId else {
                    return
                }

                lastResponseAt = Date()
                let job = QuestionGenerationJob(
                    dto: dto,
                    subjectId: subjectId,
                    fallbackJobId: jobId,
                    assessmentId: generationJobs[subjectId]?.assessmentId
                )
                applyGenerationJob(job)

                if job.isTerminal {
                    return
                }
                if job.isUnknownStatus {
                    pauseUnknownGeneration(for: subjectId, jobId: job.jobId, status: job.status)
                    return
                }
                if Date().timeIntervalSince(startedAt) >= generationTotalTimeout {
                    pauseGeneration(
                        for: subjectId,
                        jobId: jobId,
                        reason: "Ожидание статуса длится более 30 минут. Автоматическое обновление приостановлено — задача не отменена."
                    )
                    return
                }
            } catch {
                guard !Task.isCancelled,
                      generationPollingHandles[subjectId]?.token == token,
                      generationJobs[subjectId]?.jobId == jobId else {
                    return
                }

                if isTransientPollingError(error) {
                    if var job = generationJobs[subjectId], job.jobId == jobId {
                        job.connectionUnstable = true
                        generationJobs[subjectId] = job
                    }
                } else {
                    pauseGeneration(
                        for: subjectId,
                        jobId: jobId,
                        reason: "Автоматическое обновление остановлено: \(pollingErrorMessage(for: error))"
                    )
                    return
                }
            }
        }
    }

    private func isTransientPollingError(_ error: Error) -> Bool {
        guard let apiError = error as? APIError else {
            return true
        }
        switch apiError {
        case .networkFailure, .decodingError:
            return true
        case .serverError(let statusCode, _, _):
            return statusCode == 408
                || statusCode == 409
                || statusCode == 425
                || statusCode == 429
                || (500...599).contains(statusCode)
        case .invalidURL, .unauthorized:
            return false
        }
    }

    private func pollingErrorMessage(for error: Error) -> String {
        if let apiError = error as? APIError {
            return apiError.localizedDescription
        }
        return error.localizedDescription
    }

    private func pauseUnknownGeneration(for subjectId: UUID, jobId: String, status: String) {
        pauseGeneration(
            for: subjectId,
            jobId: jobId,
            reason: status == "unknown"
                ? "Сервер не сообщил статус задачи. Автоматическое обновление остановлено. Проверьте статус снова или сбросьте задачу."
                : "Сервер вернул неизвестный статус задачи «\(status)». Автоматическое обновление остановлено. Проверьте статус снова или сбросьте задачу."
        )
    }

    private func pauseGeneration(for subjectId: UUID, jobId: String, reason: String) {
        guard var job = generationJobs[subjectId], job.jobId == jobId else { return }
        job.connectionUnstable = false
        job.pollingPausedReason = reason
        generationJobs[subjectId] = job
    }

    private func applyGenerationJob(_ job: QuestionGenerationJob) {
        guard subjects.contains(where: { $0.id == job.subjectId }) else { return }

        var applied = job
        applied.connectionUnstable = false
        applied.pollingPausedReason = nil
        applied.isRestored = false
        generationJobs[job.subjectId] = applied

        if applied.isTerminal || applied.jobId.isEmpty {
            removePersistedGenerationJob(for: applied.subjectId)
        } else {
            persistGenerationJob(applied)
        }
    }

    // MARK: - Хранение незавершённых задач

    private func persistGenerationJob(_ job: QuestionGenerationJob) {
        guard !job.jobId.isEmpty else { return }
        var stored = loadPersistedGenerationJobs()
        stored[job.subjectId.uuidString] = job.jobId
        savePersistedGenerationJobs(stored)

        let key = job.subjectId.uuidString
        var scopes = loadPersistedGenerationAssessmentIds()
        if let assessmentId = job.assessmentId {
            scopes[key] = assessmentId.uuidString.lowercased()
        } else {
            scopes.removeValue(forKey: key)
        }
        savePersistedGenerationAssessmentIds(scopes)
    }

    private func removePersistedGenerationJob(for subjectId: UUID) {
        let key = subjectId.uuidString
        var stored = loadPersistedGenerationJobs()
        let removedJob = stored.removeValue(forKey: key) != nil
        if removedJob {
            savePersistedGenerationJobs(stored)
        }

        var scopes = loadPersistedGenerationAssessmentIds()
        if scopes.removeValue(forKey: key) != nil {
            savePersistedGenerationAssessmentIds(scopes)
        }
    }

    private func loadPersistedGenerationJobs() -> [String: String] {
        let raw = UserDefaults.standard.dictionary(forKey: generationJobsDefaultsKey) ?? [:]
        return raw.compactMapValues { $0 as? String }
    }

    private func savePersistedGenerationJobs(_ stored: [String: String]) {
        if stored.isEmpty {
            UserDefaults.standard.removeObject(forKey: generationJobsDefaultsKey)
        } else {
            UserDefaults.standard.set(stored, forKey: generationJobsDefaultsKey)
        }
    }

    private func loadPersistedGenerationAssessmentIds() -> [String: String] {
        let raw = UserDefaults.standard.dictionary(forKey: generationAssessmentIdsDefaultsKey) ?? [:]
        return raw.compactMapValues { $0 as? String }
    }

    private func savePersistedGenerationAssessmentIds(_ stored: [String: String]) {
        if stored.isEmpty {
            UserDefaults.standard.removeObject(forKey: generationAssessmentIdsDefaultsKey)
        } else {
            UserDefaults.standard.set(stored, forKey: generationAssessmentIdsDefaultsKey)
        }
    }

    private func removeDeletedSubjectGenerationState() {
        let subjectIds = Set(subjects.map { $0.id })

        for subjectId in Array(generationJobs.keys) where !subjectIds.contains(subjectId) {
            discardGenerationState(for: subjectId)
        }
        for subjectId in Array(generationErrors.keys) where !subjectIds.contains(subjectId) {
            generationErrors.removeValue(forKey: subjectId)
        }
        startingGenerationSubjectIds = Set(startingGenerationSubjectIds.filter { subjectIds.contains($0) })
        cancellingGenerationSubjectIds = Set(cancellingGenerationSubjectIds.filter { subjectIds.contains($0) })

        var stored = loadPersistedGenerationJobs()
        var storedChanged = false
        for key in Array(stored.keys) {
            guard let subjectId = UUID(uuidString: key), subjectIds.contains(subjectId) else {
                stored.removeValue(forKey: key)
                storedChanged = true
                continue
            }
            if stored[key]?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true {
                stored.removeValue(forKey: key)
                storedChanged = true
            }
        }
        if storedChanged {
            savePersistedGenerationJobs(stored)
        }

        var scopes = loadPersistedGenerationAssessmentIds()
        var scopesChanged = false
        for key in Array(scopes.keys) {
            guard let subjectId = UUID(uuidString: key),
                  subjectIds.contains(subjectId),
                  stored[key] != nil else {
                scopes.removeValue(forKey: key)
                scopesChanged = true
                continue
            }
        }
        if scopesChanged {
            savePersistedGenerationAssessmentIds(scopes)
        }
    }

    private func restoreGenerationJobs() {
        let subjectIds = Set(subjects.map { $0.id })
        let stored = loadPersistedGenerationJobs()

        for key in Array(stored.keys) {
            guard let subjectId = UUID(uuidString: key),
                  subjectIds.contains(subjectId),
                  let jobId = stored[key],
                  !jobId.isEmpty,
                  generationJobs[subjectId] == nil else {
                continue
            }

            let assessmentIds = loadPersistedGenerationAssessmentIds()
            let assessmentId = assessmentIds[key].flatMap(UUID.init(uuidString:))
            generationJobs[subjectId] = QuestionGenerationJob(
                restoredJobId: jobId,
                subjectId: subjectId,
                assessmentId: assessmentId
            )
            startGenerationPolling(for: subjectId, jobId: jobId, immediate: true)
        }
    }

    private func discardGenerationState(for subjectId: UUID) {
        stopGenerationPolling(for: subjectId)
        generationJobs.removeValue(forKey: subjectId)
        generationErrors.removeValue(forKey: subjectId)
        startingGenerationSubjectIds.remove(subjectId)
        cancellingGenerationSubjectIds.remove(subjectId)
        removePersistedGenerationJob(for: subjectId)
    }

    // MARK: - Дисциплины, материалы и пользователи

    func createSubject(title: String, description: String) async {
        errorMessage = nil
        do {
            let created = try await adminService.createSubject(title: title, description: description)
            subjects.append(created)
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func deleteSubject(at offsets: IndexSet) async {
        for idx in offsets {
            let subj = subjects[idx]
            do {
                try await adminService.deleteSubject(subjectId: subj.id)
                subjects.remove(at: idx)
                discardGenerationState(for: subj.id)
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }

    func fetchMaterials(for subjectId: UUID, assessmentId: UUID? = nil) async -> [StudyMaterial] {
        (try? await subjectService.fetchMaterials(for: subjectId, assessmentId: assessmentId)) ?? []
    }

    func uploadMaterialFile(
        subjectId: UUID,
        fileURL: URL,
        assessmentId: UUID? = nil
    ) async throws -> StudyMaterial {
        try await adminService.uploadMaterialFile(
            subjectId: subjectId,
            fileURL: fileURL,
            assessmentId: assessmentId
        )
    }

    func deleteMaterial(materialId: UUID, assessmentId: UUID? = nil) async throws {
        try await adminService.deleteMaterial(materialId: materialId, assessmentId: assessmentId)
    }

    /// Скачивание материала во временный файл для предпросмотра/шаринга.
    func downloadMaterial(_ material: StudyMaterial) async throws -> URL {
        try await subjectService.downloadMaterialToTempFile(material)
    }

    func addUser(fullName: String, email: String, password: String, directionId: UUID?, role: UserRole) async {
        errorMessage = nil
        do {
            let user = try await adminService.createUserWithPassword(
                fullName: fullName,
                email: email,
                password: password,
                directionId: directionId,
                role: role
            )
            users.append(user)
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func deleteUser(at offsets: IndexSet) async {
        for idx in offsets {
            let user = users[idx]
            do {
                try await adminService.deleteUser(userId: user.id)
                users.remove(at: idx)
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }
}
