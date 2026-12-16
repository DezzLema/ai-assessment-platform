import SwiftUI
import SwiftData
import UniformTypeIdentifiers

enum AdminSection: String, CaseIterable, Identifiable {
    case users
    case subjects
    case questions
    case results
    case ai

    var id: String { rawValue }

    var title: String {
        switch self {
        case .users: return "Пользователи"
        case .subjects: return "Предметы"
        case .questions: return "Вопросы"
        case .results: return "Результаты"
        case .ai: return "ИИ"
        }
    }

    var systemImage: String {
        switch self {
        case .users: return "person.2"
        case .subjects: return "book"
        case .questions: return "list.bullet.rectangle.portrait"
        case .results: return "chart.bar"
        case .ai: return "sparkles"
        }
    }
}

struct AdminPanelView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    @StateObject private var adminVM = AdminViewModel()
    
    @State private var selectedSection: AdminSection = .subjects
    @State private var showAddSubjectSheet = false
    @State private var showAddUserSheet = false
    @State private var showResultsFilterSheet = false
    @State private var roleErrorMessage: String?
    
    var isAdmin: Bool {
        authViewModel.currentUser?.role == .admin
    }

    private var visibleSections: [AdminSection] {
        AdminSection.allCases.filter { isAdmin || $0 != .users }
    }
    
    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                adminTabsBar
                .background(themeManager.cardBackgroundColor)
                
                if let error = adminVM.errorMessage {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.red)
                        .padding(.horizontal)
                        .padding(.top, 6)
                }
                
                switch selectedSection {
                case .subjects:
                    subjectsManagementList
                case .users:
                    if isAdmin {
                        usersManagementList
                    } else {
                        questionsTab
                    }
                case .questions:
                    questionsTab
                case .results:
                    resultsList
                case .ai:
                    aiSettingsTab
                }
            }
            .background(themeManager.backgroundColor)
            .navigationTitle(isAdmin ? "Админ-панель" : "Панель преподавателя")
            .toolbar {
                if isAdmin && selectedSection == .subjects {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { showAddSubjectSheet = true } label: {
                            Image(systemName: "plus")
                        }
                    }
                }
                if isAdmin && selectedSection == .users {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { showAddUserSheet = true } label: {
                            Image(systemName: "person.badge.plus")
                        }
                    }
                }
                if selectedSection == .results {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button {
                            showResultsFilterSheet = true
                        } label: {
                            Image(systemName: "line.3.horizontal.decrease.circle")
                        }
                        .accessibilityLabel("Фильтры результатов")
                        .accessibilityIdentifier("results-filter-button")
                    }
                }
            }
            .task {
                await adminVM.loadAllData(includeUsers: isAdmin)
            }
            .refreshable {
                await adminVM.loadAllData(includeUsers: isAdmin)
            }
            .sheet(isPresented: $showAddSubjectSheet) {
                AddSubjectSheet(adminVM: adminVM)
                    .presentationDetents([.medium])
            }
            .sheet(isPresented: $showAddUserSheet) {
                AddUserSheet(adminVM: adminVM)
                    .presentationDetents([.medium, .large])
            }
            .sheet(isPresented: $showResultsFilterSheet) {
                ResultsFilterSheet(adminVM: adminVM)
                    .presentationDetents([.medium, .large])
            }
            .alert(
                "Не удалось изменить роль",
                isPresented: Binding(
                    get: { roleErrorMessage != nil },
                    set: { if !$0 { roleErrorMessage = nil } }
                )
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(roleErrorMessage ?? "")
            }
        }
    }

    private var adminTabsBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 4) {
                ForEach(visibleSections) { section in
                    Button {
                        selectedSection = section
                    } label: {
                        VStack(spacing: 4) {
                            Image(systemName: section.systemImage)
                                .font(.caption)
                            Text(section.title)
                                .font(.caption.weight(selectedSection == section ? .semibold : .regular))
                        }
                        .frame(minWidth: 68)
                        .padding(.vertical, 8)
                        .padding(.horizontal, 4)
                        .foregroundStyle(
                            selectedSection == section ? themeManager.accentColor : Color.secondary
                        )
                        .overlay(alignment: .bottom) {
                            if selectedSection == section {
                                Rectangle()
                                    .fill(themeManager.accentColor)
                                    .frame(height: 2)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("admin-tab-\(section.rawValue)")
                    .accessibilityAddTraits(selectedSection == section ? .isSelected : [])
                }
            }
            .padding(.horizontal, 8)
        }
        .padding(.vertical, 4)
    }
    
    // 1. Настройка предметов (Преподаватель + Админ, создание/удаление только Админ)
    private var subjectsManagementList: some View {
        List {
            ForEach(adminVM.subjects) { subject in
                NavigationLink(destination: SubjectSettingsEditorView(subject: subject, adminVM: adminVM)) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(subject.title)
                            .font(.headline)
                        Text("Вопросов: \(subject.totalQuestions) • Таймер: \(subject.timeLimitMinutes) мин")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 4)
                }
            }
            .onDelete(perform: isAdmin ? { offsets in
                Task { await adminVM.deleteSubject(at: offsets) }
            } : nil)
        }
    }

    // 2. Банк вопросов по дисциплинам. Редактор открывается отдельным экраном.
    private var questionsTab: some View {
        List {
            if adminVM.subjects.isEmpty {
                ContentUnavailableView(
                    "Нет дисциплин",
                    systemImage: "list.bullet.rectangle.portrait",
                    description: Text("Сначала добавьте дисциплину в разделе «Предметы».")
                )
                .listRowBackground(Color.clear)
            } else {
                ForEach(adminVM.subjects) { subject in
                    NavigationLink(destination: AdminQuestionsEditorView(subject: subject, adminVM: adminVM)) {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(subject.title)
                                .font(.headline)
                            Text("Вопросов: \(subject.totalQuestions)")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 4)
                    }
                }
            }
        }
    }

    // 3. Глобальные настройки моделей и промптов ИИ.
    private var aiSettingsTab: some View {
        List {
            Section("Генерация вопросов — глобально") {
                if adminVM.availableModels.isEmpty {
                    Text("Модели недоступны")
                        .foregroundStyle(.secondary)
                } else {
                    Picker("Модель", selection: $adminVM.selectedGenerationModelCode) {
                        ForEach(adminVM.availableModels, id: \.self) { model in
                            Text(model).tag(model)
                        }
                    }
                    .accessibilityIdentifier("ai-generation-model-picker")
                }
                TextEditor(text: $adminVM.activeGenerationPromptBody)
                    .frame(minHeight: 120)
                    .font(.system(.footnote, design: .monospaced))
                    .accessibilityIdentifier("ai-generation-prompt-editor")
            }

            Section("Проверка ответов — глобально") {
                if !adminVM.availableModels.isEmpty {
                    Picker("Модель", selection: $adminVM.selectedGradingModelCode) {
                        ForEach(adminVM.availableModels, id: \.self) { model in
                            Text(model).tag(model)
                        }
                    }
                    .accessibilityIdentifier("ai-grading-model-picker")
                }
                TextEditor(text: $adminVM.activeGradingPromptBody)
                    .frame(minHeight: 120)
                    .font(.system(.footnote, design: .monospaced))
                    .accessibilityIdentifier("ai-grading-prompt-editor")
            }

            Section {
                Button {
                    Task { _ = await adminVM.saveAiConfiguration() }
                } label: {
                    if adminVM.isSavingSubjectSettings {
                        ProgressView()
                    } else {
                        Text("Сохранить настройки ИИ")
                    }
                }
                .disabled(adminVM.isSavingSubjectSettings)
                .accessibilityIdentifier("ai-save-button")
            }
        }
            .refreshable {
                await adminVM.loadAllData(includeUsers: isAdmin)
            }
            .onChange(of: isAdmin) { _, newValue in
                if !newValue && selectedSection == .users {
                    selectedSection = .subjects
                }
            }
        }
    
    // 4. Результаты: сводка, распределение оценок, разрезы и попытки.
    private var resultsList: some View {
        List {
            if let error = adminVM.resultsErrorMessage {
                Section {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.red)
                }
            }

            if adminVM.resultsFilter.isEmpty == false {
                Section {
                    HStack {
                        Label("Фильтры применены", systemImage: "line.3.horizontal.decrease.circle.fill")
                            .font(.caption.weight(.semibold))
                        Spacer()
                        Button("Сбросить") {
                            Task { await adminVM.resetResultsFilter() }
                        }
                        .font(.caption)
                        .accessibilityIdentifier("results-filter-reset")
                    }
                }
            }

            if let stats = adminVM.stats {
                Section("Сводка") {
                    LazyVGrid(
                        columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)],
                        spacing: 10
                    ) {
                        statCard(title: "Попытки", value: "\(stats.totals.attempts)", id: "stats-attempts")
                        statCard(title: "Студенты", value: "\(stats.totals.students)", id: "stats-students")
                        statCard(
                            title: "Средний балл",
                            value: formatPercent(stats.totals.averagePercent),
                            id: "stats-average"
                        )
                        statCard(
                            title: "Требуют проверки",
                            value: "\(stats.totals.needsReview)",
                            id: "stats-needs-review"
                        )
                    }
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                }

                Section("Распределение оценок") {
                    ForEach([5, 4, 3, 2], id: \.self) { grade in
                        HStack {
                            Text("\(grade) — \(gradeTitle(grade))")
                            Spacer()
                            Text("\(stats.totals.gradeCount(grade))")
                                .font(.body.monospacedDigit().bold())
                        }
                        .accessibilityIdentifier("grade-distribution-\(grade)")
                    }
                }

                Section("По дисциплинам") {
                    if stats.subjects.isEmpty {
                        Text("Нет данных")
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(Array(stats.subjects.enumerated()), id: \.offset) { _, item in
                            breakdownRow(
                                title: item.title ?? item.id ?? "Без названия",
                                subtitle: "Попыток: \(item.attempts) • Студентов: \(item.students)",
                                value: formatPercent(item.averagePercent)
                            )
                        }
                    }
                }

                Section("По направлениям") {
                    if stats.directions.isEmpty {
                        Text("Нет данных")
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(Array(stats.directions.enumerated()), id: \.offset) { _, item in
                            breakdownRow(
                                title: item.title ?? item.id ?? "Без направления",
                                subtitle: "Попыток: \(item.attempts) • Студентов: \(item.students)",
                                value: formatPercent(item.averagePercent)
                            )
                        }
                    }
                }

                Section("По студентам") {
                    if stats.students.isEmpty {
                        Text("Нет данных")
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(Array(stats.students.enumerated()), id: \.offset) { _, item in
                            VStack(alignment: .leading, spacing: 4) {
                                breakdownRow(
                                    title: item.fullName,
                                    subtitle: "Попыток: \(item.attempts) • Лучший: \(formatPercent(item.bestPercent))",
                                    value: formatPercent(item.averagePercent)
                                )
                                if let last = item.lastAttemptAt {
                                    Text("Последняя попытка: \(last)")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                }
            } else if adminVM.isLoadingResults {
                Section {
                    HStack {
                        ProgressView()
                        Text("Загрузка результатов…")
                    }
                }
            }

            Section("Попытки") {
                if adminVM.studentResults.isEmpty {
                    Text("Попыток нет")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(adminVM.studentResults) { record in
                        NavigationLink(destination: AdminAttemptDetailView(record: record)) {
                            VStack(alignment: .leading, spacing: 6) {
                                HStack {
                                    Text(record.studentName)
                                        .font(.headline)
                                    Spacer()
                                    HStack(spacing: 6) {
                                        if let score = record.score {
                                            Text("\(score)%")
                                                .font(.subheadline.bold())
                                                .foregroundStyle(themeManager.accentColor)
                                        } else {
                                            Text("Ожидает проверки")
                                                .font(.caption2.bold())
                                                .foregroundStyle(.orange)
                                        }
                                        if let grade = record.gradeCode, !grade.isEmpty {
                                            Text("(\(grade))")
                                                .font(.caption.bold())
                                                .foregroundStyle(.secondary)
                                        }
                                    }
                                }

                                Text("\(record.subjectTitle) • Попытка №\(record.attemptNumber)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)

                                if record.needsReview {
                                    Label("Требует проверки", systemImage: "exclamationmark.triangle.fill")
                                        .font(.caption2.bold())
                                        .foregroundStyle(.orange)
                                }

                                Text(record.dialogSummary)
                                    .font(.subheadline)
                                    .padding(.top, 2)
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }
            }
        }
        .refreshable { await adminVM.loadResults() }
        .overlay {
            if adminVM.isLoadingResults && adminVM.stats == nil {
                ProgressView()
            }
        }
    }
    
    // 5. Управление пользователями (Только Админ)
    private var usersManagementList: some View {
        List {
            ForEach(adminVM.users) { user in
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(user.fullName)
                            .font(.headline)
                        Spacer()
                        Menu {
                            ForEach(UserRole.allCases) { role in
                                Button {
                                    Task {
                                        if let error = await adminVM.updateUserRole(user, to: role) {
                                            roleErrorMessage = error
                                        }
                                    }
                                } label: {
                                    if role == user.role {
                                        Label(role.displayName, systemImage: "checkmark")
                                    } else {
                                        Text(role.displayName)
                                    }
                                }
                            }
                        } label: {
                            HStack(spacing: 3) {
                                Text(user.role.displayName)
                                Image(systemName: "chevron.down")
                                    .font(.caption2)
                            }
                            .font(.caption2.weight(.semibold))
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(themeManager.accentColor.opacity(0.15))
                            .clipShape(Capsule())
                        }
                        .accessibilityLabel("Роль пользователя \(user.fullName): \(user.role.displayName)")
                        .accessibilityIdentifier("user-role-\(user.id.uuidString.lowercased())")
                    }
                    Text(user.email)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .padding(.vertical, 2)
            }
            .onDelete { offsets in
                Task { await adminVM.deleteUser(at: offsets) }
            }
        }
    }

    private func statCard(title: String, value: String, id: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.title3.bold())
                .foregroundStyle(themeManager.accentColor)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background(themeManager.accentColor.opacity(0.08))
        .clipShape(RoundedRectangle(cornerRadius: 10))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(title): \(value)")
        .accessibilityIdentifier(id)
    }

    private func breakdownRow(title: String, subtitle: String, value: String) -> some View {
        HStack(alignment: .firstTextBaseline) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.subheadline.weight(.semibold))
                Text(subtitle)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            Text(value)
                .font(.subheadline.monospacedDigit().bold())
        }
    }

    private func formatPercent(_ value: Double) -> String {
        String(format: "%.1f%%", value)
    }

    private func gradeTitle(_ grade: Int) -> String {
        switch grade {
        case 5: return "Отлично"
        case 4: return "Хорошо"
        case 3: return "Удовлетворительно"
        default: return "Неудовлетворительно"
        }
    }
}

private struct ResultsFilterSheet: View {
    @ObservedObject var adminVM: AdminViewModel
    @Environment(\.dismiss) private var dismiss

    @State private var subjectId = ""
    @State private var directionId = ""
    @State private var studentId = ""
    @State private var fromEnabled = false
    @State private var toEnabled = false
    @State private var fromDate = Date()
    @State private var toDate = Date()
    @State private var validationMessage: String?

    init(adminVM: AdminViewModel) {
        _adminVM = ObservedObject(wrappedValue: adminVM)
        let filter = adminVM.resultsFilter
        _subjectId = State(initialValue: filter.subjectId?.uuidString.lowercased() ?? "")
        _directionId = State(initialValue: filter.directionId?.uuidString.lowercased() ?? "")
        _studentId = State(initialValue: filter.studentId?.uuidString.lowercased() ?? "")
        _fromEnabled = State(initialValue: filter.from != nil)
        _toEnabled = State(initialValue: filter.to != nil)
        _fromDate = State(initialValue: filter.from ?? Date())
        _toDate = State(initialValue: filter.to ?? Date())
    }

    private var subjectOptions: [(id: String, title: String)] {
        adminVM.subjects.map { (id: $0.id.uuidString.lowercased(), title: $0.title) }
    }

    private var directionOptions: [(id: String, title: String)] {
        adminVM.statsDirectionOptions.compactMap { item in
            guard let id = item.id else { return nil }
            return (id: id.lowercased(), title: item.title)
        }
    }

    private var studentOptions: [(id: String, title: String)] {
        adminVM.statsStudentOptions.compactMap { item in
            guard let id = item.id else { return nil }
            return (id: id.lowercased(), title: item.fullName)
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Дисциплина") {
                    Picker("Дисциплина", selection: $subjectId) {
                        Text("Все дисциплины").tag("")
                        ForEach(subjectOptions, id: \.id) { item in
                            Text(item.title).tag(item.id)
                        }
                    }
                    .accessibilityIdentifier("filter-subject")
                }

                Section("Направление") {
                    Picker("Направление", selection: $directionId) {
                        Text("Все направления").tag("")
                        ForEach(directionOptions, id: \.id) { item in
                            Text(item.title).tag(item.id)
                        }
                    }
                    .accessibilityIdentifier("filter-direction")
                }

                Section("Студент") {
                    Picker("Студент", selection: $studentId) {
                        Text("Все студенты").tag("")
                        ForEach(studentOptions, id: \.id) { item in
                            Text(item.title).tag(item.id)
                        }
                    }
                    .accessibilityIdentifier("filter-student")
                }

                Section("Период") {
                    Toggle("С даты", isOn: $fromEnabled)
                        .accessibilityIdentifier("filter-from-toggle")
                    if fromEnabled {
                        DatePicker("Начало", selection: $fromDate, displayedComponents: .date)
                            .accessibilityIdentifier("filter-from-date")
                    }
                    Toggle("По дату", isOn: $toEnabled)
                        .accessibilityIdentifier("filter-to-toggle")
                    if toEnabled {
                        DatePicker("Конец", selection: $toDate, displayedComponents: .date)
                            .accessibilityIdentifier("filter-to-date")
                    }
                }

                if let validationMessage {
                    Section {
                        Text(validationMessage)
                            .foregroundStyle(.red)
                    }
                }

                Section {
                    Button("Применить") {
                        apply()
                    }
                    .accessibilityIdentifier("filter-apply")
                }
            }
            .navigationTitle("Фильтры результатов")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Закрыть") { dismiss() }
                }
            }
        }
    }

    private func apply() {
        if fromEnabled && toEnabled && fromDate > toDate {
            validationMessage = "Дата начала не может быть позже даты окончания."
            return
        }
        validationMessage = nil
        adminVM.resultsFilter = AdminResultsFilter(
            subjectId: UUID(uuidString: subjectId),
            directionId: UUID(uuidString: directionId),
            studentId: UUID(uuidString: studentId),
            from: fromEnabled ? fromDate : nil,
            to: toEnabled ? toDate : nil
        )
        dismiss()
        Task { await adminVM.loadResults() }
    }
}

// Экран настройки параметров экзамена и материалов
struct SubjectSettingsEditorView: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject var themeManager: ThemeManager
    
    @State var subject: Subject
    @ObservedObject var adminVM: AdminViewModel
    
    @State private var materials: [StudyMaterial] = []
    @State private var isLoadingMaterials = false
    @State private var isUploadingMaterial = false
    @State private var showFileImporter = false
    @State private var materialError: String?
    @State private var downloadingMaterialId: UUID?
    @State private var downloadedFileURL: URL?
    @State private var isSaving = false
    @State private var saveError: String?
    
    var body: some View {
        Form {
            if let saveError {
                Section {
                    Text(saveError)
                        .font(.callout)
                        .foregroundStyle(.red)
                }
            }

            Section("Параметры тестирования") {
                Stepper("Количество вопросов в билете: \(subject.totalQuestions)", value: $subject.totalQuestions, in: 1...50)
                Stepper("Лимит времени: \(subject.timeLimitMinutes) мин", value: $subject.timeLimitMinutes, in: 5...180, step: 5)
            }
            
            Section("Ограничение доступа и дедлайн") {
                DatePicker(
                    "Открыть доступ с",
                    selection: Binding(
                        get: { subject.availableFrom ?? Date() },
                        set: { subject.availableFrom = $0 }
                    ),
                    displayedComponents: [.date, .hourAndMinute]
                )
                
                DatePicker(
                    "Дедлайн сдачи",
                    selection: Binding(
                        get: { subject.deadline ?? Date().addingTimeInterval(86400 * 7) },
                        set: { subject.deadline = $0 }
                    ),
                    displayedComponents: [.date, .hourAndMinute]
                )
            }
            
            Section("Учебные материалы") {
                if let materialError {
                    Text(materialError)
                        .font(.caption)
                        .foregroundStyle(.red)
                }
                
                if isLoadingMaterials {
                    ProgressView()
                } else {
                    ForEach(materials) { mat in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(mat.title)
                                    .font(.subheadline)
                                Text(mat.fileType)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            
                            // Скачивание и предпросмотр материала (общий с SubjectDetailView путь).
                            if downloadingMaterialId == mat.id {
                                ProgressView()
                            } else {
                                Button {
                                    Task { await downloadMaterial(mat) }
                                } label: {
                                    Image(systemName: "arrow.down.circle")
                                        .font(.title3)
                                        .foregroundStyle(themeManager.accentColor)
                                }
                                .buttonStyle(.borderless)
                                .disabled(downloadingMaterialId != nil)
                            }
                        }
                    }
                    .onDelete { offsets in
                        Task { await deleteMaterials(at: offsets) }
                    }
                }
                
                Button {
                    showFileImporter = true
                } label: {
                    HStack {
                        if isUploadingMaterial {
                            ProgressView()
                            Text("Загрузка файла...")
                        } else {
                            Label("Загрузить материал (PDF / DOCX / TXT / MD)", systemImage: "doc.badge.plus")
                        }
                    }
                }
                .disabled(isUploadingMaterial)
            }
        }
        .disabled(isSaving)
        .navigationTitle("Настройка дисциплины")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            isLoadingMaterials = true
            materials = await adminVM.fetchMaterials(for: subject.id)
            isLoadingMaterials = false
        }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task {
                        isSaving = true
                        saveError = nil
                        let error = await adminVM.saveSubjectSettings(subject)
                        isSaving = false
                        if let error {
                            saveError = error
                        } else {
                            dismiss()
                        }
                    }
                } label: {
                    if isSaving {
                        ProgressView()
                    } else {
                        Text("Сохранить")
                    }
                }
                .fontWeight(.semibold)
                .disabled(isSaving)
            }
        }
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: [.pdf, .plainText, .data],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let url = urls.first {
                Task { await uploadSelectedFile(url) }
            }
        }
        .sheet(isPresented: Binding(
            get: { downloadedFileURL != nil },
            set: { if !$0 { downloadedFileURL = nil } }
        )) {
            if let fileURL = downloadedFileURL {
                ActivityShareSheet(items: [fileURL])
            }
        }
    }
    
    private func downloadMaterial(_ material: StudyMaterial) async {
        downloadingMaterialId = material.id
        materialError = nil
        do {
            downloadedFileURL = try await adminVM.downloadMaterial(material)
        } catch {
            materialError = error.localizedDescription
        }
        downloadingMaterialId = nil
    }
    
    private func uploadSelectedFile(_ url: URL) async {
        isUploadingMaterial = true
        materialError = nil
        do {
            let uploaded = try await adminVM.uploadMaterialFile(subjectId: subject.id, fileURL: url)
            materials.append(uploaded)
        } catch {
            materialError = error.localizedDescription
        }
        isUploadingMaterial = false
    }
    
    private func deleteMaterials(at offsets: IndexSet) async {
        for idx in offsets {
            let item = materials[idx]
            do {
                try await adminVM.deleteMaterial(materialId: item.id)
                materials.remove(at: idx)
            } catch {
                materialError = error.localizedDescription
            }
        }
    }
}

// Модалка добавления предмета (Админ)
private struct AddSubjectSheet: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject var adminVM: AdminViewModel
    @State private var title = ""
    @State private var description = ""
    
    var body: some View {
        NavigationStack {
            Form {
                TextField("Название предмета", text: $title)
                TextField("Краткое описание", text: $description)
            }
            .navigationTitle("Новый предмет")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Отмена") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Создать") {
                        Task {
                            await adminVM.createSubject(title: title, description: description)
                            dismiss()
                        }
                    }
                    .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }
    }
}

// Модалка добавления пользователя (Админ)
private struct AddUserSheet: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject var adminVM: AdminViewModel
    @State private var fullName = ""
    @State private var email = ""
    @State private var password = ""
    @State private var directions: [Direction] = []
    @State private var selectedDirectionId: UUID?
    @State private var role: UserRole = .student
    
    var body: some View {
        NavigationStack {
            Form {
                TextField("ФИО", text: $fullName)
                TextField("Электронная почта", text: $email)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                SecureField("Временный пароль (минимум 8 символов)", text: $password)
                
                Picker("Роль", selection: $role) {
                    ForEach(UserRole.allCases) { r in
                        Text(r.displayName).tag(r)
                    }
                }
                
                if !directions.isEmpty {
                    Picker("Направление", selection: $selectedDirectionId) {
                        ForEach(directions) { dir in
                            Text(dir.title).tag(Optional(dir.id))
                        }
                    }
                }
            }
            .navigationTitle("Новый пользователь")
            .navigationBarTitleDisplayMode(.inline)
            .task {
                let descriptor = FetchDescriptor<CachedDirectionEntity>(sortBy: [SortDescriptor(\.sortOrder)])
                if let cached = try? LocalDatabaseManager.shared.context.fetch(descriptor) {
                    directions = cached.map { $0.toDomain() }
                    selectedDirectionId = directions.first?.id
                }
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Отмена") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Добавить") {
                        Task {
                            await adminVM.addUser(
                                fullName: fullName,
                                email: email,
                                password: password,
                                directionId: selectedDirectionId,
                                role: role
                            )
                            dismiss()
                        }
                    }
                    .disabled(fullName.isEmpty || email.isEmpty || password.count < 8)
                }
            }
        }
    }
}
