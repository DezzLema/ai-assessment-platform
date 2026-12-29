import SwiftUI
import UniformTypeIdentifiers

// Вкладка вопросов: предмет, тест, банк вопросов.
struct AdminQuestionsTabView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var adminVM: AdminViewModel

    @State private var selectedSubjectId: UUID?
    @State private var selectedAssessmentId: UUID?
    @State private var assessments: [Assessment] = []
    @State private var questions: [TestQuestion] = []
    @State private var isLoadingQuestions = false
    @State private var questionsError: String?
    @State private var isLoadingAssessments = false

    @State private var showQuestionForm = false
    @State private var questionDraft = ""
    @State private var editingQuestion: TestQuestion?
    @State private var isSavingQuestion = false
    @State private var showGenerationSheet = false
    @State private var lastHandledTerminalJobId: String?

    private let adminService = RemoteAdminService.shared

    private var subjects: [Subject] { adminVM.subjects }

    private var selectedSubject: Subject? {
        subjects.first(where: { $0.id == selectedSubjectId })
    }

    private var selectedAssessment: Assessment? {
        assessments.first(where: { $0.id == selectedAssessmentId })
    }

    private var step: Int {
        if selectedSubjectId == nil { return 1 }
        if selectedAssessmentId == nil { return 2 }
        return 3
    }

    private var scopedJob: QuestionGenerationJob? {
        guard let subject = selectedSubject,
              let job = adminVM.generationJobs[subject.id],
              jobMatchesSelection(job) else { return nil }
        return job
    }

    // Задача относится к выбранному тесту.
    private func jobMatchesSelection(_ job: QuestionGenerationJob) -> Bool {
        if let jobAssessmentId = job.assessmentId {
            return jobAssessmentId == selectedAssessmentId
        }
        return selectedAssessment == nil || selectedAssessment?.isDefault == true
    }

    // Один из трёх шагов и загрузка вопросов после генерации.
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                switch step {
                case 1:
                    subjectStep
                case 2:
                    testStep
                default:
                    questionsStep
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .background(Color(.systemGroupedBackground))
        .onChange(of: adminVM.generationJobs[selectedSubjectId ?? UUID()]) { _, job in
            guard let job,
                  jobMatchesSelection(job),
                  job.isTerminal,
                  job.created > 0,
                  job.jobId != lastHandledTerminalJobId else { return }
            lastHandledTerminalJobId = job.jobId
            Task { await loadQuestions() }
        }
        .sheet(isPresented: $showGenerationSheet) {
            if let subject = selectedSubject {
                QuestionGenerationSheet(
                    subject: subject,
                    assessment: selectedAssessment,
                    assessmentId: selectedAssessmentId,
                    adminVM: adminVM
                )
            }
        }
    }

    // Шаг 1: выбор предмета.
    private var subjectStep: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Выберите предмет, затем тест внутри него:")
                .font(.subheadline)
                .foregroundStyle(.secondary)

            if subjects.isEmpty {
                Text("Предметов пока нет. Создайте предмет на вкладке «Предметы».")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 8)
            } else {
                ForEach(subjects) { subject in
                    Button {
                        selectSubject(subject)
                    } label: {
                        HStack(spacing: 10) {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(subject.title)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                Text("Тестов: \(subject.assessments.count)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption)
                                .foregroundStyle(.tertiary)
                        }
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color(.secondarySystemGroupedBackground))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("questions-subject-\(subject.id.uuidString)")
                }
            }
        }
    }

    // Шаг 2: выбор теста.
    private var testStep: some View {
        VStack(alignment: .leading, spacing: 10) {
            Button {
                selectedSubjectId = nil
                selectedAssessmentId = nil
                assessments = []
                questions = []
            } label: {
                Label("Назад", systemImage: "chevron.left")
                    .font(.subheadline)
            }
            .buttonStyle(.plain)
            .foregroundStyle(themeManager.accentColor)
            .accessibilityIdentifier("questions-back-button")

            if let subject = selectedSubject {
                Text("Предмет: \(subject.title)")
                    .font(.headline)
            }

            Text("Выберите тест:")
                .font(.subheadline)
                .foregroundStyle(.secondary)

            if isLoadingAssessments {
                ProgressView()
                    .padding(.vertical, 8)
            } else if assessments.isEmpty {
                Text("В этом предмете пока нет тестов. Создайте тест на вкладке «Предметы».")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 8)
            } else {
                ForEach(assessments) { assessment in
                    Button {
                        selectedAssessmentId = assessment.id
                        Task { await loadQuestions() }
                    } label: {
                        HStack(spacing: 10) {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(assessment.name)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                Text("\(assessment.questionsCount) вопросов · \(assessment.durationMinutes) мин")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption)
                                .foregroundStyle(.tertiary)
                        }
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color(.secondarySystemGroupedBackground))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("questions-test-\(assessment.id.uuidString)")
                }
            }
        }
    }

    // Шаг 3: банк вопросов.
    private var questionsStep: some View {
        VStack(alignment: .leading, spacing: 12) {
            Button {
                selectedAssessmentId = nil
                questions = []
                resetQuestionForm()
            } label: {
                Label("Назад", systemImage: "chevron.left")
                    .font(.subheadline)
            }
            .buttonStyle(.plain)
            .foregroundStyle(themeManager.accentColor)
            .accessibilityIdentifier("questions-back-button")

            if let subject = selectedSubject, let assessment = selectedAssessment {
                Text("\(subject.title) / Тест: \(assessment.name)")
                    .font(.headline)
            }

            HStack(spacing: 10) {
                Button {
                    toggleQuestionForm()
                } label: {
                    Text(showQuestionForm ? "Скрыть форму" : "Добавить вопрос")
                        .font(.subheadline.weight(.semibold))
                }
                .buttonStyle(.borderedProminent)
                .accessibilityIdentifier("questions-add-question-button")

                Button {
                    showGenerationSheet = true
                } label: {
                    Label("Сгенерировать ИИ", systemImage: "sparkles")
                        .font(.subheadline.weight(.semibold))
                }
                .buttonStyle(.bordered)
                .accessibilityIdentifier("questions-generate-button")
            }

            if showQuestionForm {
                questionForm
            }

            if let questionsError {
                Text(questionsError)
                    .font(.caption)
                    .foregroundStyle(.red)
            }

            if let job = scopedJob {
                QuestionGenerationStatusSummary(
                    job: job,
                    clientError: adminVM.generationErrors[selectedSubject?.id ?? UUID()]
                )
            }

            if isLoadingQuestions && questions.isEmpty {
                HStack {
                    Spacer()
                    ProgressView("Загрузка вопросов...")
                    Spacer()
                }
                .padding(.vertical, 12)
            } else if questions.isEmpty {
                Text("Вопросов пока нет. Добавьте вопрос вручную или сгенерируйте их с помощью ИИ.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 8)
            } else {
                Text("Вопросы теста (\(questions.count)):")
                    .font(.headline)
                    .padding(.top, 4)

                let inTest = min(selectedAssessment?.questionsCount ?? questions.count, questions.count)
                Text("В тест попадёт \(inTest) случайных вопросов")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                ForEach(questions) { question in
                    questionCard(question)
                }
            }
        }
    }

    // Форма добавления или правки вопроса.
    private var questionForm: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(editingQuestion == nil ? "Новый вопрос" : "Редактирование вопроса")
                .font(.headline)

            TextEditor(text: $questionDraft)
                .frame(minHeight: 90)
                .padding(6)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 8))
                .overlay(alignment: .topLeading) {
                    if questionDraft.isEmpty {
                        Text("Текст вопроса")
                            .font(.body)
                            .foregroundStyle(.tertiary)
                            .padding(.horizontal, 11)
                            .padding(.vertical, 14)
                            .allowsHitTesting(false)
                    }
                }
                .accessibilityIdentifier("question-text-field")

            HStack(spacing: 10) {
                Button {
                    saveQuestion()
                } label: {
                    HStack {
                        if isSavingQuestion { ProgressView() }
                        Text(editingQuestion == nil ? "Добавить" : "Сохранить")
                    }
                    .font(.subheadline.weight(.semibold))
                }
                .buttonStyle(.borderedProminent)
                .disabled(
                    questionDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                        || isSavingQuestion
                )
                .accessibilityIdentifier("question-form-save-button")

                Button("Отмена") {
                    resetQuestionForm()
                }
                .buttonStyle(.bordered)
                .accessibilityIdentifier("question-form-cancel-button")
            }
        }
        .padding(12)
        .background(Color(.tertiarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    // Карточка вопроса с кнопками правки и удаления.
    private func questionCard(_ question: TestQuestion) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 6) {
                Text(question.text)
                    .font(.subheadline)
                    .foregroundStyle(.primary)
                    .frame(maxWidth: .infinity, alignment: .leading)

                if question.isGenerated == true {
                    Text("ИИ")
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(themeManager.accentColor.opacity(0.15))
                        .foregroundStyle(themeManager.accentColor)
                        .clipShape(Capsule())
                        .accessibilityIdentifier("question-ai-badge-\(question.id.uuidString)")
                }
            }

            HStack(spacing: 12) {
                Button("Изменить") {
                    startEditing(question)
                }
                .buttonStyle(.borderless)
                .font(.caption)
                .foregroundStyle(themeManager.accentColor)
                .accessibilityIdentifier("question-edit-\(question.id.uuidString)")

                Button(role: .destructive) {
                    deleteQuestion(question)
                } label: {
                    Text("Удалить")
                        .font(.caption)
                        .foregroundStyle(.red)
                }
                .buttonStyle(.borderless)
                .accessibilityIdentifier("question-delete-\(question.id.uuidString)")
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    // Выбирает предмет и подгружает его тесты.
    private func selectSubject(_ subject: Subject) {
        selectedSubjectId = subject.id
        selectedAssessmentId = nil
        questions = []
        questionsError = nil
        assessments = []
        isLoadingAssessments = true
        Task {
            do {
                assessments = try await adminVM.loadAssessments(for: subject.id)
            } catch {
                assessments = adminVM.subjects
                    .first(where: { $0.id == subject.id })?
                    .assessments ?? []
                questionsError = error.localizedDescription
            }
            isLoadingAssessments = false
        }
    }

    // Загружает вопросы выбранного теста.
    private func loadQuestions() async {
        guard let subjectId = selectedSubjectId else { return }
        isLoadingQuestions = true
        questionsError = nil
        do {
            questions = try await adminService.fetchQuestions(
                for: subjectId,
                assessmentId: selectedAssessmentId
            )
        } catch {
            questionsError = error.localizedDescription
        }
        isLoadingQuestions = false
    }

    // Открывает или закрывает форму вопроса.
    private func toggleQuestionForm() {
        if showQuestionForm {
            resetQuestionForm()
        } else {
            editingQuestion = nil
            questionDraft = ""
            withAnimation(.easeInOut(duration: 0.15)) {
                showQuestionForm = true
            }
        }
    }

    // Очищает форму.
    private func resetQuestionForm() {
        withAnimation(.easeInOut(duration: 0.15)) {
            showQuestionForm = false
        }
        editingQuestion = nil
        questionDraft = ""
    }

    // Заполняет форму для правки.
    private func startEditing(_ question: TestQuestion) {
        editingQuestion = question
        questionDraft = question.text
        withAnimation(.easeInOut(duration: 0.15)) {
            showQuestionForm = true
        }
    }

    // Создаёт или обновляет вопрос.
    private func saveQuestion() {
        guard let subjectId = selectedSubjectId else { return }
        let text = questionDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        isSavingQuestion = true
        questionsError = nil

        Task {
            do {
                if let existing = editingQuestion {
                    _ = try await adminService.updateQuestion(
                        subjectId: subjectId,
                        questionId: existing.id,
                        text: text,
                        type: existing.type,
                        maxScore: NSDecimalNumber(decimal: existing.maxScore).doubleValue,
                        explanation: existing.explanation,
                        points: existing.points,
                        assessmentId: selectedAssessmentId
                    )
                } else {
                    _ = try await adminService.createQuestion(
                        subjectId: subjectId,
                        text: text,
                        type: .open,
                        maxScore: 1.0,
                        explanation: nil,
                        points: [],
                        assessmentId: selectedAssessmentId
                    )
                }
                isSavingQuestion = false
                resetQuestionForm()
                await loadQuestions()
            } catch {
                isSavingQuestion = false
                questionsError = error.localizedDescription
            }
        }
    }

    // Удаляет вопрос.
    private func deleteQuestion(_ question: TestQuestion) {
        guard let subjectId = selectedSubjectId else { return }
        Task {
            do {
                try await adminService.deleteQuestion(subjectId: subjectId, questionId: question.id)
                questions.removeAll { $0.id == question.id }
            } catch {
                questionsError = error.localizedDescription
            }
        }
    }
}

// Краткий статус задачи генерации.
private struct QuestionGenerationStatusSummary: View {
    let job: QuestionGenerationJob
    let clientError: String?

    // Главный текст статуса.
    private var primaryMessage: String {
        if job.jobId.isEmpty {
            return "Отправляем задачу на сервер…"
        }
        if let reason = job.pollingPausedReason {
            return reason
        }
        return job.message
    }

    // Ошибка сервера без пробелов.
    private var serverErrorText: String {
        job.error?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    // Заголовок, прогресс и ошибки.
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text(job.title)
                    .font(.subheadline.weight(.semibold))
                Spacer()
                if job.isActive && job.pollingPausedReason == nil {
                    ProgressView()
                        .controlSize(.small)
                }
            }

            Text(primaryMessage)
                .font(.caption)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)

            if job.requested > 0 || job.created > 0 {
                if job.isActive, let progress = job.progress {
                    ProgressView(value: progress)
                }
                if job.requested > 0 {
                    Text("Создано \(job.created) из \(job.requested).")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                } else {
                    Text("Создано: \(job.created).")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }

            if job.isPartial {
                Label("Частичный результат", systemImage: "exclamationmark.triangle")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.orange)
            }

            if !job.isTerminal && !serverErrorText.isEmpty {
                Text(serverErrorText)
                    .font(.caption)
                    .foregroundStyle(.red)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let clientError, !clientError.isEmpty {
                Text(clientError)
                    .font(.caption)
                    .foregroundStyle(.red)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.vertical, 2)
    }
}

// Лист генерации вопросов по материалам теста.
private struct QuestionGenerationSheet: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject var adminVM: AdminViewModel
    let subject: Subject
    let assessment: Assessment?
    let assessmentId: UUID?

    private let subjectService = RemoteSubjectService.shared

    @State private var countText: String
    @State private var materials: [StudyMaterial] = []
    @State private var isLoadingMaterials = false
    @State private var materialsError: String?
    @State private var hasLoadedMaterials = false
    @State private var showFileImporter = false
    @State private var isUploadingMaterial = false
    @State private var uploadError: String?
    @State private var uploadedMaterialTitle: String?

    // Количество вопросов по умолчанию.
    init(
        subject: Subject,
        assessment: Assessment?,
        assessmentId: UUID?,
        adminVM: AdminViewModel
    ) {
        self.subject = subject
        self.assessment = assessment
        self.assessmentId = assessmentId
        _adminVM = ObservedObject(wrappedValue: adminVM)
        let questionCount = assessment?.questionsCount ?? subject.totalQuestions
        let defaultCount = questionCount > 0 ? min(questionCount, 50) : 10
        _countText = State(initialValue: String(defaultCount))
    }

    private var subjectJob: QuestionGenerationJob? {
        adminVM.generationJobs[subject.id]
    }

    private var job: QuestionGenerationJob? {
        guard let subjectJob, jobMatchesSelection(subjectJob) else { return nil }
        return subjectJob
    }

    // Задача относится к выбранному тесту.
    private func jobMatchesSelection(_ job: QuestionGenerationJob) -> Bool {
        if let jobAssessmentId = job.assessmentId {
            return jobAssessmentId == assessmentId
        }
        // Старые задачи без области относятся к тесту по умолчанию.
        return assessment == nil || assessment?.isDefault == true
    }

    private var isStarting: Bool {
        adminVM.startingGenerationSubjectIds.contains(subject.id)
    }

    private var isCancelling: Bool {
        adminVM.cancellingGenerationSubjectIds.contains(subject.id)
    }

    private var count: Int? {
        guard let value = Int(countText), (1...50).contains(value) else { return nil }
        return value
    }

    private var hasUnfinishedJob: Bool {
        guard let subjectJob else { return false }
        return !subjectJob.isTerminal
    }

    private var hasUnfinishedJobInOtherAssessment: Bool {
        guard let subjectJob, !jobMatchesSelection(subjectJob) else { return false }
        return !subjectJob.isTerminal
    }

    private var isCountLocked: Bool {
        isStarting || hasUnfinishedJob
    }

    private var canStart: Bool {
        count != nil && !isCountLocked && hasLoadedMaterials && !materials.isEmpty && !isUploadingMaterial
    }

    private var allowedMaterialTypes: [UTType] {
        var types: [UTType] = [.pdf, .plainText]
        if let docx = UTType(filenameExtension: "docx") {
            types.append(docx)
        }
        if let markdown = UTType(filenameExtension: "md") {
            types.append(markdown)
        }
        return types
    }

    private var canCancel: Bool {
        guard let subjectJob else { return false }
        return subjectJob.isActive && !subjectJob.jobId.isEmpty && !isCancelling
    }

    private var modelText: String {
        let code = adminVM.selectedGenerationModelCode.trimmingCharacters(in: .whitespacesAndNewlines)
        return code.isEmpty ? "Не выбрана" : code
    }

    private var promptText: String {
        let code = adminVM.activeGenerationPromptCode.trimmingCharacters(in: .whitespacesAndNewlines)
        return code.isEmpty ? "question_generation" : code
    }

    // Настройки, материалы и запуск генерации.
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    LabeledContent("Модель", value: modelText)
                    LabeledContent("Промпт", value: promptText)
                } header: {
                    Text("Настройки ИИ")
                } footer: {
                    Text("Модель и промпт задаются глобально для всех дисциплин.")
                }

                Section {
                    Text("Вопросы генерируются на сервере по загруженным материалам выбранного теста и сохраняются в банк вместе с ключевыми пунктами оценки.")
                        .font(.subheadline)
                    Text("Задачу можно свернуть, а приложение — закрыть. Закрытие окна не отменяет генерацию.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                } header: {
                    Text("Генерация вопросов")
                }

                Section {
                    if isLoadingMaterials {
                        HStack {
                            ProgressView()
                            Text("Загрузка материалов…")
                                .foregroundStyle(.secondary)
                        }
                    } else if let materialsError {
                        Text(materialsError)
                            .font(.caption)
                            .foregroundStyle(.red)
                        Button("Повторить загрузку") {
                            Task { await loadMaterials() }
                        }
                    } else if materials.isEmpty {
                        Text("У выбранного теста нет загруженных материалов. Добавьте файл, чтобы запустить генерацию.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(materials) { material in
                            Label(material.title, systemImage: "doc.text")
                                .accessibilityIdentifier("generation-material-\(material.id.uuidString.lowercased())")
                        }
                    }

                    Button {
                        uploadError = nil
                        showFileImporter = true
                    } label: {
                        HStack {
                            Label("Добавить файл", systemImage: "folder.badge.plus")
                            if isUploadingMaterial {
                                Spacer()
                                ProgressView()
                            }
                        }
                    }
                    .disabled(isUploadingMaterial || isStarting)
                    .accessibilityIdentifier("generation-add-file")

                    if let uploadedMaterialTitle {
                        Label("Файл загружен: \(uploadedMaterialTitle)", systemImage: "checkmark.circle.fill")
                            .font(.caption)
                            .foregroundStyle(.green)
                            .accessibilityIdentifier("generation-upload-status")
                    }
                    if let uploadError {
                        Text(uploadError)
                            .font(.caption)
                            .foregroundStyle(.red)
                            .accessibilityIdentifier("generation-upload-error")
                    }
                } header: {
                    Text(assessment == nil ? "Материалы дисциплины" : "Материалы теста")
                } footer: {
                    Text("Выберите PDF, DOCX, TXT или MD-файл с устройства или из приложения «Файлы». После загрузки можно запускать генерацию.")
                }

                Section {
                    TextField("Сколько вопросов создать", text: $countText)
                        .keyboardType(.numberPad)
                        .disabled(isCountLocked)
                        .onChange(of: countText) { _, newValue in
                            let filtered = String(newValue.filter { $0.isNumber }.prefix(3))
                            if filtered != newValue {
                                countText = filtered
                            }
                        }

                    if let count {
                        Text("Будет сгенерировано до \(count) вопросов.")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    } else {
                        Text("Укажите целое число от 1 до 50.")
                            .font(.caption)
                            .foregroundStyle(.red)
                    }

                    Button {
                        guard let count else { return }
                        Task {
                            await adminVM.startGeneration(
                                for: subject.id,
                                count: count,
                                assessmentId: assessmentId
                            )
                        }
                    } label: {
                        HStack {
                            Label("Сгенерировать", systemImage: "sparkles")
                            if isStarting {
                                Spacer()
                                ProgressView()
                            }
                        }
                    }
                    .disabled(!canStart)
                } header: {
                    Text("Параметры")
                } footer: {
                    Text("От 1 до 50 вопросов. Уже созданные вопросы будут дополнены новыми.")
                    if hasUnfinishedJobInOtherAssessment {
                        Text("В другом или удалённом тесте ещё идёт генерация. Дождитесь её завершения или отмените её ниже.")
                    }
                }

                Section {
                    if let job {
                        QuestionGenerationStatusSummary(
                            job: job,
                            clientError: adminVM.generationErrors[subject.id]
                        )

                        if !job.isTerminal && !job.jobId.isEmpty {
                            Button {
                                adminVM.retryGenerationPolling(for: subject.id)
                            } label: {
                                Label("Проверить статус снова", systemImage: "arrow.clockwise")
                            }
                        }

                        if job.isUnknownStatus || job.pollingPausedReason != nil {
                            Button(role: .destructive) {
                                adminVM.resetGeneration(for: subject.id)
                            } label: {
                                Label("Сбросить задачу", systemImage: "trash")
                            }
                        }
                    } else if subjectJob != nil {
                        Text("Задача генерации относится к другому тесту.")
                            .foregroundStyle(.secondary)
                    } else {
                        Text("Задача ещё не запущена.")
                            .foregroundStyle(.secondary)
                        if let generationError = adminVM.generationErrors[subject.id] {
                            Text(generationError)
                                .font(.caption)
                                .foregroundStyle(.red)
                        }
                    }

                    Button(role: .destructive) {
                        Task { await adminVM.cancelGeneration(for: subject.id) }
                    } label: {
                        HStack {
                            Label("Отменить", systemImage: "stop.circle")
                            if isCancelling {
                                Spacer()
                                ProgressView()
                            }
                        }
                    }
                    .disabled(!canCancel)
                } header: {
                    Text("Ход генерации")
                } footer: {
                    if let subjectJob, subjectJob.isActive && !subjectJob.jobId.isEmpty {
                        Text("Отмена остановит задачу. Уже созданные вопросы сохранятся.")
                    }
                    if let job,
                       !job.jobId.isEmpty,
                       job.isUnknownStatus || job.pollingPausedReason != nil {
                        Text("Сброс прекратит отслеживание задачи в приложении, но не отменит её на сервере. Если генерация ещё идёт, вопросы появятся в банке позже.")
                    }
                }
            }
            .navigationTitle("Генерация вопросов")
            .navigationBarTitleDisplayMode(.inline)
            .task { await loadMaterials() }
            .fileImporter(
                isPresented: $showFileImporter,
                allowedContentTypes: allowedMaterialTypes,
                allowsMultipleSelection: false
            ) { result in
                switch result {
                case .success(let urls):
                    if let url = urls.first {
                        Task { await uploadMaterial(from: url) }
                    }
                case .failure(let error):
                    uploadError = "Не удалось выбрать файл: \(error.localizedDescription)"
                }
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(job?.isTerminal == true ? "Закрыть" : "Свернуть") {
                        if let job, job.isTerminal {
                            adminVM.dismissGeneration(for: subject.id)
                        }
                        dismiss()
                    }
                }
            }
        }
    }

    // Загружает материалы выбранного теста.
    private func loadMaterials() async {
        isLoadingMaterials = true
        materialsError = nil
        do {
            materials = try await subjectService.fetchMaterials(
                for: subject.id,
                assessmentId: assessmentId
            )
        } catch {
            materialsError = "Не удалось загрузить материалы: \(error.localizedDescription)"
        }
        hasLoadedMaterials = true
        isLoadingMaterials = false
    }

    // Загружает выбранный файл как материал.
    private func uploadMaterial(from url: URL) async {
        isUploadingMaterial = true
        uploadError = nil
        uploadedMaterialTitle = nil
        do {
            let material = try await adminVM.uploadMaterialFile(
                subjectId: subject.id,
                fileURL: url,
                assessmentId: assessmentId
            )
            uploadedMaterialTitle = material.title
            await loadMaterials()
        } catch {
            uploadError = "Не удалось загрузить файл: \(error.localizedDescription)"
        }
        isUploadingMaterial = false
    }
}

// Форма вопроса с баллом и ключевыми пунктами.
private struct QuestionFormSheet: View {
    @Environment(\.dismiss) private var dismiss
    let subjectId: UUID
    let assessmentId: UUID?
    let assessmentName: String?
    let existingQuestion: TestQuestion?
    let onSaved: () -> Void
    
    @State private var text: String
    @State private var maxScore: Double
    @State private var explanation: String
    @State private var points: [EditablePoint]
    @State private var isSaving = false
    @State private var errorMessage: String?
    
    // Ключевой пункт в форме.
    struct EditablePoint: Identifiable {
        let id: UUID
        var text: String
        var weight: Double
    }
    
    // Заполняет форму из существующего вопроса.
    init(
        subjectId: UUID,
        assessmentId: UUID?,
        assessmentName: String?,
        existingQuestion: TestQuestion?,
        onSaved: @escaping () -> Void
    ) {
        self.subjectId = subjectId
        self.assessmentId = assessmentId
        self.assessmentName = assessmentName
        self.existingQuestion = existingQuestion
        self.onSaved = onSaved
        
        _text = State(initialValue: existingQuestion?.text ?? "")
        _maxScore = State(initialValue: existingQuestion.map { NSDecimalNumber(decimal: $0.maxScore).doubleValue } ?? 1.0)
        _explanation = State(initialValue: existingQuestion?.explanation ?? "")
        _points = State(initialValue: (existingQuestion?.points ?? []).map {
            EditablePoint(id: $0.id, text: $0.text, weight: NSDecimalNumber(decimal: $0.weight).doubleValue)
        })
    }
    
    // Поля вопроса и кнопка сохранения.
    var body: some View {
        NavigationStack {
            Form {
                if let errorMessage {
                    Section {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }
                }

                if assessmentId != nil || assessmentName != nil {
                    Section {
                        LabeledContent(
                            "Тест",
                            value: assessmentName ?? "Тест по умолчанию"
                        )
                    }
                }
                
                Section("Формулировка вопроса") {
                    TextEditor(text: $text)
                        .frame(minHeight: 100)
                    
                    Stepper("Максимальный балл: \(maxScore, specifier: "%.1f")", value: $maxScore, in: 0.5...20.0, step: 0.5)
                }
                
                Section("Эталонное пояснение для ИИ (необязательно)") {
                    TextEditor(text: $explanation)
                        .frame(minHeight: 70)
                }
                
                Section {
                    ForEach($points) { $point in
                        VStack(alignment: .leading, spacing: 6) {
                            TextField("Критерий / ключевой тезис ответа", text: $point.text)
                            Stepper("Вес пункта: \(point.weight, specifier: "%.1f")", value: $point.weight, in: 0.5...10.0, step: 0.5)
                                .font(.caption)
                        }
                        .padding(.vertical, 2)
                    }
                    .onDelete { offsets in
                        points.remove(atOffsets: offsets)
                    }
                    
                    Button {
                        points.append(EditablePoint(id: UUID(), text: "", weight: 1.0))
                    } label: {
                        Label("Добавить ключевой пункт", systemImage: "plus.circle")
                    }
                } header: {
                    Text("Ключевые пункты для ИИ-оценки")
                } footer: {
                    Text("ИИ проверяет наличие каждого ключевого пункта в ответе студента.")
                }
            }
            .navigationTitle(existingQuestion == nil ? "Новый вопрос" : "Редактирование вопроса")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Отмена") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button {
                        Task { await save() }
                    } label: {
                        if isSaving {
                            ProgressView()
                        } else {
                            Text("Сохранить").fontWeight(.semibold)
                        }
                    }
                    .disabled(isSaving || text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }
    
    // Отправляет вопрос на сервер.
    private func save() async {
        isSaving = true
        errorMessage = nil
        let domainPoints = points.enumerated()
            .filter { !$0.element.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .map { idx, pt in
                QuestionPoint(
                    id: pt.id,
                    position: idx + 1,
                    text: pt.text.trimmingCharacters(in: .whitespacesAndNewlines),
                    quote: nil,
                    weight: Decimal(pt.weight)
                )
            }
        
        do {
            if let existing = existingQuestion {
                _ = try await RemoteAdminService.shared.updateQuestion(
                    subjectId: subjectId,
                    questionId: existing.id,
                    text: text,
                    type: existing.type,
                    maxScore: maxScore,
                    explanation: explanation.isEmpty ? nil : explanation,
                    points: domainPoints,
                    assessmentId: assessmentId
                )
            } else {
                _ = try await RemoteAdminService.shared.createQuestion(
                    subjectId: subjectId,
                    text: text,
                    type: .open,
                    maxScore: maxScore,
                    explanation: explanation.isEmpty ? nil : explanation,
                    points: domainPoints,
                    assessmentId: assessmentId
                )
            }
            onSaved()
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
        isSaving = false
    }
}
