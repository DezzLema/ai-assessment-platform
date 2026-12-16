import SwiftUI
import UniformTypeIdentifiers

struct AdminQuestionsEditorView: View {
    @EnvironmentObject var themeManager: ThemeManager
    let subject: Subject
    @ObservedObject var adminVM: AdminViewModel
    
    @State private var questions: [TestQuestion] = []
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var editingQuestion: TestQuestion?
    @State private var showCreateSheet = false
    @State private var showGenerationSheet = false
    @State private var lastHandledTerminalJobId: String?
    @State private var selectedAssessmentId: UUID?
    
    private let adminService = RemoteAdminService.shared
    
    init(subject: Subject, adminVM: AdminViewModel) {
        self.subject = subject
        _adminVM = ObservedObject(wrappedValue: adminVM)
        let liveAssessments = adminVM.subjects
            .first(where: { $0.id == subject.id })?
            .assessments ?? []
        let assessments = liveAssessments.isEmpty ? subject.assessments : liveAssessments
        let initial = assessments.first(where: { $0.isDefault }) ?? assessments.first
        _selectedAssessmentId = State(initialValue: initial?.id)
    }

    private var assessments: [Assessment] {
        let live = adminVM.subjects
            .first(where: { $0.id == subject.id })?
            .assessments ?? []
        return live.isEmpty ? subject.assessments : live
    }

    private var selectedAssessment: Assessment? {
        assessments.first(where: { $0.id == selectedAssessmentId })
    }

    private var scopedJob: QuestionGenerationJob? {
        guard let job = adminVM.generationJobs[subject.id],
              jobMatchesSelection(job) else { return nil }
        return job
    }

    private func jobMatchesSelection(_ job: QuestionGenerationJob) -> Bool {
        if let jobAssessmentId = job.assessmentId {
            return jobAssessmentId == selectedAssessmentId
        }
        // Старые задачи без области относятся к тесту по умолчанию.
        return selectedAssessment == nil || selectedAssessment?.isDefault == true
    }

    var body: some View {
        List {
            if let errorMessage {
                Section {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundStyle(.red)
                }
            }
            
            if !assessments.isEmpty {
                Section("Тест") {
                    Picker("Выбранный тест", selection: $selectedAssessmentId) {
                        ForEach(assessments) { assessment in
                            Text(assessment.name).tag(Optional(assessment.id))
                        }
                    }
                    if let selectedAssessment {
                        LabeledContent("Статус", value: selectedAssessment.statusTitle)
                        LabeledContent(
                            "Вопросов в тесте",
                            value: "\(selectedAssessment.questionsCount)"
                        )
                    }
                }
            }

            if let job = adminVM.generationJobs[subject.id], !jobMatchesSelection(job) {
                Section("Генерация вопросов с ИИ") {
                    Text("Задача генерации относится к другому тесту. Переключитесь на него, чтобы следить за ходом и результатом.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            } else if let job = scopedJob {
                Section {
                    QuestionGenerationStatusSummary(
                        job: job,
                        clientError: adminVM.generationErrors[subject.id]
                    )
                    Button {
                        showGenerationSheet = true
                    } label: {
                        Label("Открыть управление генерацией", systemImage: "sparkles")
                    }
                    if job.isTerminal {
                        Button(role: .destructive) {
                            adminVM.dismissGeneration(for: subject.id)
                        } label: {
                            Label("Закрыть результат", systemImage: "xmark.circle")
                        }
                    }
                } header: {
                    Text("Генерация вопросов с ИИ")
                }
            } else {
                Section {
                    if let generationError = adminVM.generationErrors[subject.id] {
                        Text(generationError)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }
                    Text("Вопросы генерируются на сервере по материалам дисциплины. Генерацию можно свернуть, а приложение — закрыть.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                    Button {
                        showGenerationSheet = true
                    } label: {
                        Label("Сгенерировать с ИИ", systemImage: "sparkles")
                    }
                } header: {
                    Text("Генерация вопросов с ИИ")
                }
            }

            if isLoading && questions.isEmpty {
                Section {
                    HStack {
                        Spacer()
                        ProgressView("Загрузка вопросов...")
                        Spacer()
                    }
                }
            } else if questions.isEmpty {
                Section {
                    Text("В банке вопросов пока пусто. Сгенерируйте вопросы с помощью ИИ или нажмите «+», чтобы добавить их вручную.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            } else {
                Section("Вопросы теста (\(questions.count))") {
                    ForEach(questions) { q in
                        Button {
                            editingQuestion = q
                        } label: {
                            VStack(alignment: .leading, spacing: 6) {
                                HStack {
                                    Text("Вопрос №\(q.number)")
                                        .font(.caption.bold())
                                        .foregroundStyle(themeManager.accentColor)
                                    Spacer()
                                    Text("Макс. балл: \(NSDecimalNumber(decimal: q.maxScore).doubleValue, specifier: "%.1f")")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                                
                                Text(q.text)
                                    .font(.subheadline)
                                    .foregroundStyle(.primary)
                                    .lineLimit(3)
                                
                                if !q.points.isEmpty {
                                    Text("Ключевых пунктов оценки: \(q.points.count)")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                        .buttonStyle(.plain)
                    }
                    .onDelete { offsets in
                        Task { await deleteQuestions(at: offsets) }
                    }
                }
            }
        }
        .navigationTitle("Банк вопросов")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showCreateSheet = true
                } label: {
                    Image(systemName: "plus")
                }
            }
        }
        .task {
            await loadQuestions()
        }
        .onChange(of: assessments) { _, _ in
            syncSelection()
        }
        .onChange(of: selectedAssessmentId) { _, _ in
            Task { await loadQuestions() }
        }
        .refreshable {
            await loadQuestions()
        }
        .onChange(of: adminVM.generationJobs[subject.id]) { _, job in
            guard let job,
                  jobMatchesSelection(job),
                  job.isTerminal,
                  job.created > 0,
                  job.jobId != lastHandledTerminalJobId else { return }
            lastHandledTerminalJobId = job.jobId
            Task { await loadQuestions() }
        }
        .sheet(isPresented: $showCreateSheet) {
            QuestionFormSheet(
                subjectId: subject.id,
                assessmentId: selectedAssessmentId,
                assessmentName: selectedAssessment?.name,
                existingQuestion: nil
            ) {
                Task { await loadQuestions() }
            }
        }
        .sheet(item: $editingQuestion) { question in
            QuestionFormSheet(
                subjectId: subject.id,
                assessmentId: selectedAssessmentId,
                assessmentName: selectedAssessment?.name,
                existingQuestion: question
            ) {
                Task { await loadQuestions() }
            }
        }
        .sheet(isPresented: $showGenerationSheet) {
            QuestionGenerationSheet(
                subject: subject,
                assessment: selectedAssessment,
                assessmentId: selectedAssessmentId,
                adminVM: adminVM
            )
        }
    }
    
    private func loadQuestions() async {
        isLoading = true
        errorMessage = nil
        do {
            questions = try await adminService.fetchQuestions(
                for: subject.id,
                assessmentId: selectedAssessmentId
            )
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }

    /// Если список тестов пришёл после открытия экрана или выбранный тест
    /// исчез, возвращаем выбор к тесту по умолчанию (или первому доступному).
    private func syncSelection() {
        guard !assessments.isEmpty else {
            selectedAssessmentId = nil
            return
        }
        if let selectedAssessmentId,
           assessments.contains(where: { $0.id == selectedAssessmentId }) {
            return
        }
        selectedAssessmentId = assessments.first(where: \.isDefault)?.id
            ?? assessments.first?.id
    }
    
    private func deleteQuestions(at offsets: IndexSet) async {
        let targetIDs = offsets.compactMap { index -> UUID? in
            guard questions.indices.contains(index) else { return nil }
            return questions[index].id
        }
        for id in targetIDs {
            do {
                try await adminService.deleteQuestion(subjectId: subject.id, questionId: id)
                questions.removeAll { $0.id == id }
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }
}

private struct QuestionGenerationStatusSummary: View {
    let job: QuestionGenerationJob
    let clientError: String?

    private var primaryMessage: String {
        if job.jobId.isEmpty {
            return "Отправляем задачу на сервер…"
        }
        if let reason = job.pollingPausedReason {
            return reason
        }
        return job.message
    }

    private var serverErrorText: String {
        job.error?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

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
                    Text("Генерация вопросов с ИИ")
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
                    TextField("Количество вопросов", text: $countText)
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
            .navigationTitle("Генерация вопросов с ИИ")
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
    
    struct EditablePoint: Identifiable {
        let id: UUID
        var text: String
        var weight: Double
    }
    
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
