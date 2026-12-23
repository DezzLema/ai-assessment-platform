import SwiftUI
import SwiftData
import UniformTypeIdentifiers
import CoreTransferable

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
    @State private var showResultsFilterSheet = false
    @State private var roleErrorMessage: String?
    @State private var aiApiKeyDraft = ""

    // Пользователи: добавление — форма на экране, а не sheet.
    @State private var showAddUserForm = false
    @State private var newUserName = ""
    @State private var newUserEmail = ""
    @State private var newUserPassword = ""
    @State private var newUserRole: UserRole = .student
    @State private var newUserDirectionId: UUID?
    @State private var directions: [Direction] = []
    @State private var userFormError: String?
    @State private var userFormInProgress = false

    // Предметы: добавление и карандаш — форма на экране.
    @State private var showAddSubjectForm = false
    @State private var newSubjectTitle = ""
    @State private var newSubjectDescription = ""
    @State private var subjectFormError: String?
    @State private var subjectFormInProgress = false
    @State private var editingSubject: Subject?
    @State private var testsSubject: Subject?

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

                if let error = adminVM.errorMessage {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.red)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 6)
                }

                switch selectedSection {
                case .subjects:
                    subjectsTab
                case .users:
                    if isAdmin { usersTab } else { questionsTab }
                case .questions:
                    questionsTab
                case .results:
                    resultsList
                case .ai:
                    aiSettingsTab
                }
            }
            .background(Color(.systemGroupedBackground).ignoresSafeArea())
            .navigationTitle("Администрирование")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        authViewModel.logout()
                    } label: {
                        Image(systemName: "rectangle.portrait.and.arrow.right")
                            .foregroundStyle(.red)
                    }
                    .accessibilityIdentifier("admin-logout-button")
                }
                if isAdmin && selectedSection == .results {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button {
                            showResultsFilterSheet = true
                        } label: {
                            Image(systemName: "line.3.horizontal.decrease.circle")
                        }
                        .accessibilityIdentifier("admin-results-filter-button")
                    }
                }
            }
            .task {
                await adminVM.loadAllData(includeUsers: isAdmin, includeAi: isAdmin)
                loadDirections()
                if selectedSection == .ai {
                    await adminVM.reloadAiModels()
                }
            }
            .onChange(of: selectedSection) { _, section in
                if section == .ai {
                    Task { await adminVM.reloadAiModels() }
                }
            }
            .sheet(isPresented: $showResultsFilterSheet) {
                ResultsFilterSheet(adminVM: adminVM)
            }
            .sheet(item: $editingSubject) { subject in
                EditSubjectSheet(subject: subject, adminVM: adminVM)
            }
            .sheet(item: $testsSubject) { subject in
                SubjectTestsDialog(adminVM: adminVM, subject: subject)
            }
            .alert(
                "Не удалось изменить роль",
                isPresented: Binding(
                    get: { roleErrorMessage != nil },
                    set: { if !$0 { roleErrorMessage = nil } }
                ),
                actions: {
                    Button("Понятно", role: .cancel) { roleErrorMessage = nil }
                },
                message: {
                    Text(roleErrorMessage ?? "")
                }
            )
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
        .background(Color(.systemBackground))
    }

    // MARK: - Пользователи

    private var usersTab: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Button {
                    showAddUserForm.toggle()
                } label: {
                    Label("Добавить пользователя", systemImage: "plus")
                        .font(.subheadline.weight(.semibold))
                }
                .buttonStyle(.plain)
                .foregroundStyle(themeManager.accentColor)
                .accessibilityIdentifier("admin-add-user-button")

                Button {
                    withAnimation(.easeInOut(duration: 0.15)) {
                        showAddUserForm.toggle()
                    }
                } label: {
                    HStack {
                        Image(systemName: showAddUserForm ? "chevron.up" : "chevron.down")
                        Text(showAddUserForm ? "Скрыть форму" : "Добавить пользователя")
                        Spacer()
                    }
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .padding(.horizontal, 12)
                }
                .buttonStyle(.bordered)
                .accessibilityIdentifier("admin-add-user-toggle")

                if showAddUserForm {
                    addUserForm
                }

                if adminVM.users.isEmpty {
                    Text("Пользователей пока нет.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.vertical, 8)
                } else {
                    ForEach(adminVM.users) { user in
                        userCard(user)
                    }
                }
            }
            .padding(16)
        }
        .refreshable {
            await adminVM.loadAllData(includeUsers: isAdmin, includeAi: isAdmin)
        }
    }

    private var addUserForm: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Новый пользователь")
                .font(.headline)

            TextField("ФИО", text: $newUserName)
                .textFieldStyle(.roundedBorder)
                .accessibilityIdentifier("admin-user-fullname-field")

            TextField("Электронная почта", text: $newUserEmail)
                .textFieldStyle(.roundedBorder)
                .keyboardType(.emailAddress)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .accessibilityIdentifier("admin-user-email-field")

            SecureField("Пароль (минимум 8 символов)", text: $newUserPassword)
                .textFieldStyle(.roundedBorder)
                .accessibilityIdentifier("admin-user-password-field")

            VStack(alignment: .leading, spacing: 6) {
                Text("Роль:")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                HStack(spacing: 8) {
                    ForEach(UserRole.allCases, id: \.self) { role in
                        Button {
                            newUserRole = role
                        } label: {
                            Text(role.displayName)
                                .font(.caption)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(
                                    newUserRole == role
                                        ? themeManager.accentColor.opacity(0.15)
                                        : Color(.secondarySystemBackground)
                                )
                                .foregroundStyle(
                                    newUserRole == role ? themeManager.accentColor : .primary
                                )
                                .clipShape(Capsule())
                                .overlay(
                                    Capsule()
                                        .stroke(
                                            newUserRole == role ? themeManager.accentColor : Color.clear,
                                            lineWidth: 1
                                        )
                                )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("admin-user-role-\(role.rawValue)")
                    }
                }
            }

            VStack(alignment: .leading, spacing: 6) {
                Text("Направление")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Picker("Направление", selection: $newUserDirectionId) {
                    Text("Не выбрано").tag(UUID?.none)
                    ForEach(directions) { direction in
                        Text(direction.title).tag(UUID?.some(direction.id))
                    }
                }
                .pickerStyle(.menu)
                .accessibilityIdentifier("admin-user-direction-picker")
            }

            if let userFormError {
                Text(userFormError)
                    .font(.caption)
                    .foregroundStyle(.red)
            }

            Button {
                submitUser()
            } label: {
                HStack {
                    if userFormInProgress {
                        ProgressView()
                    }
                    Text("Создать")
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .disabled(
                newUserName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    || newUserEmail.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    || newUserPassword.count < 8
                    || userFormInProgress
            )
            .accessibilityIdentifier("admin-user-create-button")
        }
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }

    private func userCard(_ user: UserProfile) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(user.fullName)
                        .font(.headline)
                    Text("\(user.email) • \(user.role.displayName)")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Menu {
                    ForEach(UserRole.allCases, id: \.self) { role in
                        Button {
                            changeRole(user, to: role)
                        } label: {
                            if role == user.role {
                                Label(role.displayName, systemImage: "checkmark")
                            } else {
                                Text(role.displayName)
                            }
                        }
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .font(.title3)
                        .foregroundStyle(themeManager.accentColor)
                }
                .accessibilityIdentifier("user-role-\(user.id.uuidString)")

                Button(role: .destructive) {
                    deleteUser(user)
                } label: {
                    Image(systemName: "trash")
                        .font(.title3)
                        .foregroundStyle(.red)
                }
                .buttonStyle(.borderless)
                .accessibilityIdentifier("user-delete-\(user.id.uuidString)")
            }

            if !user.directionTitle.isEmpty {
                Text(user.directionTitle)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    private func loadDirections() {
        do {
            let descriptor = FetchDescriptor<CachedDirectionEntity>(
                sortBy: [SortDescriptor(\.sortOrder)]
            )
            let entities = try LocalDatabaseManager.shared.context.fetch(descriptor)
            directions = entities.map { $0.toDomain() }
            if newUserDirectionId == nil {
                newUserDirectionId = directions.first?.id
            }
        } catch {
            directions = []
        }
    }

    private func submitUser() {
        guard !userFormInProgress else { return }
        userFormError = nil
        userFormInProgress = true
        let name = newUserName.trimmingCharacters(in: .whitespacesAndNewlines)
        let email = newUserEmail.trimmingCharacters(in: .whitespacesAndNewlines)
        Task {
            await adminVM.addUser(
                fullName: name,
                email: email,
                password: newUserPassword,
                directionId: newUserDirectionId,
                role: newUserRole
            )
            userFormInProgress = false
            if let error = adminVM.errorMessage {
                userFormError = error
            } else {
                newUserName = ""
                newUserEmail = ""
                newUserPassword = ""
                newUserRole = .student
                newUserDirectionId = directions.first?.id
                withAnimation(.easeInOut(duration: 0.15)) {
                    showAddUserForm = false
                }
            }
        }
    }

    private func changeRole(_ user: UserProfile, to role: UserRole) {
        Task {
            if let error = await adminVM.updateUserRole(user, to: role) {
                roleErrorMessage = error
            }
        }
    }

    private func deleteUser(_ user: UserProfile) {
        guard let index = adminVM.users.firstIndex(where: { $0.id == user.id }) else { return }
        Task {
            await adminVM.deleteUser(at: IndexSet(integer: index))
        }
    }

    // MARK: - Предметы

    private var subjectsTab: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Button {
                    withAnimation(.easeInOut(duration: 0.15)) {
                        showAddSubjectForm.toggle()
                    }
                } label: {
                    HStack {
                        Image(systemName: showAddSubjectForm ? "chevron.up" : "chevron.down")
                        Text(showAddSubjectForm ? "Скрыть форму" : "Добавить предмет")
                        Spacer()
                    }
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .padding(.horizontal, 12)
                }
                .buttonStyle(.bordered)
                .accessibilityIdentifier("admin-add-subject-toggle")

                if showAddSubjectForm {
                    addSubjectForm
                }

                if adminVM.subjects.isEmpty {
                    Text("Предметов пока нет.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.vertical, 8)
                } else {
                    ForEach(adminVM.subjects) { subject in
                        subjectCard(subject)
                    }
                }

                Text("Предмет — папка. Тесты и их параметры добавляются внутри предмета.")
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.top, 4)
            }
            .padding(16)
        }
        .refreshable {
            await adminVM.loadAllData(includeUsers: isAdmin, includeAi: isAdmin)
        }
    }

    private var addSubjectForm: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Новый предмет")
                .font(.headline)

            TextField("Название предмета", text: $newSubjectTitle)
                .textFieldStyle(.roundedBorder)
                .accessibilityIdentifier("admin-subject-title-field")

            TextField("Описание", text: $newSubjectDescription, axis: .vertical)
                .textFieldStyle(.roundedBorder)
                .lineLimit(2...4)
                .accessibilityIdentifier("admin-subject-description-field")

            if let subjectFormError {
                Text(subjectFormError)
                    .font(.caption)
                    .foregroundStyle(.red)
            }

            Button {
                submitSubject()
            } label: {
                HStack {
                    if subjectFormInProgress {
                        ProgressView()
                    }
                    Text("Создать")
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .disabled(
                newSubjectTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    || subjectFormInProgress
            )
            .accessibilityIdentifier("admin-subject-create-button")
        }
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }

    private func subjectCard(_ subject: Subject) -> some View {
        HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 4) {
                Text(subject.title)
                    .font(.headline)
                if !subject.description.isEmpty {
                    Text(subject.description)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                }
                Text("Тестов: \(subject.assessments.count)")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }

            Spacer(minLength: 4)

            Button {
                editingSubject = subject
            } label: {
                Image(systemName: "pencil")
                    .font(.title3)
                    .foregroundStyle(themeManager.accentColor)
            }
            .buttonStyle(.borderless)
            .accessibilityIdentifier("subject-edit-\(subject.id.uuidString)")

            Button {
                testsSubject = subject
            } label: {
                Image(systemName: "list.bullet")
                    .font(.title3)
                    .foregroundStyle(themeManager.accentColor)
            }
            .buttonStyle(.borderless)
            .accessibilityIdentifier("subject-tests-\(subject.id.uuidString)")

            Button(role: .destructive) {
                deleteSubject(subject)
            } label: {
                Image(systemName: "trash")
                    .font(.title3)
                    .foregroundStyle(.red)
            }
            .buttonStyle(.borderless)
            .accessibilityIdentifier("subject-delete-\(subject.id.uuidString)")
        }
        .padding(12)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    private func submitSubject() {
        guard !subjectFormInProgress else { return }
        subjectFormError = nil
        subjectFormInProgress = true
        let title = newSubjectTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        let description = newSubjectDescription.trimmingCharacters(in: .whitespacesAndNewlines)
        Task {
            await adminVM.createSubject(title: title, description: description)
            subjectFormInProgress = false
            if let error = adminVM.errorMessage {
                subjectFormError = error
            } else {
                newSubjectTitle = ""
                newSubjectDescription = ""
                withAnimation(.easeInOut(duration: 0.15)) {
                    showAddSubjectForm = false
                }
            }
        }
    }

    private func deleteSubject(_ subject: Subject) {
        guard let index = adminVM.subjects.firstIndex(where: { $0.id == subject.id }) else { return }
        Task {
            await adminVM.deleteSubject(at: IndexSet(integer: index))
        }
    }

    // MARK: - Вопросы

    private var questionsTab: some View {
        AdminQuestionsTabView(adminVM: adminVM)
    }

    // MARK: - ИИ

    private var aiSettingsTab: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Настройки ИИ")
                        .font(.system(size: 18, weight: .bold))
                    Text("Модели для генерации вопросов и проверки ответов")
                        .font(.system(size: 12))
                        .foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                aiModelCard(
                    title: "Генерация вопросов",
                    subtitle: "Создаёт вопросы по прикреплённым материалам теста",
                    selection: $adminVM.selectedGenerationModelCode,
                    identifier: "ai-generation-model-picker"
                )

                aiModelCard(
                    title: "Проверка ответов",
                    subtitle: "Проверяет ответы студента после завершения теста",
                    selection: $adminVM.selectedGradingModelCode,
                    identifier: "ai-grading-model-picker"
                )

                Button {
                    Task { await adminVM.reloadAiModels() }
                } label: {
                    HStack {
                        if adminVM.isLoadingAiModels {
                            ProgressView()
                        }
                        Text("Обновить список")
                    }
                }
                .buttonStyle(.bordered)
                .disabled(adminVM.isLoadingAiModels)
                .accessibilityIdentifier("ai-reload-models-button")

                aiApiKeySection

                Button {
                    Task { await adminVM.saveAiConfiguration() }
                } label: {
                    Text("Сохранить настройки ИИ")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .disabled(adminVM.isSavingSubjectSettings)
                .accessibilityIdentifier("ai-save-button")

                if let model = adminVM.availableModelInfos.first {
                    Text("\(model.provider ?? "—") · \(model.modelKey ?? model.code)")
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .center)
                        .padding(.top, 4)
                }
            }
            .padding(16)
        }
        .refreshable {
            await adminVM.reloadAiModels()
        }
    }

    private func aiModelCard(
        title: String,
        subtitle: String,
        selection: Binding<String>,
        identifier: String
    ) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .font(.headline)
            Text(subtitle)
                .font(.caption)
                .foregroundStyle(.secondary)

            Menu {
                if adminVM.availableModels.isEmpty {
                    Text("Список моделей пуст")
                } else {
                    ForEach(adminVM.availableModels, id: \.self) { code in
                        Button {
                            selection.wrappedValue = code
                        } label: {
                            if code == selection.wrappedValue {
                                Label(aiModelLabel(for: code), systemImage: "checkmark")
                            } else {
                                Text(aiModelLabel(for: code))
                            }
                        }
                    }
                }
            } label: {
                HStack {
                    Text(
                        selection.wrappedValue.isEmpty
                            ? "Выберите модель"
                            : aiModelLabel(for: selection.wrappedValue)
                    )
                    .font(.subheadline)
                    Spacer()
                    Image(systemName: "chevron.down")
                        .font(.caption)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(Color(.tertiarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 10))
            }
            .accessibilityIdentifier(identifier)

            Text(selectedModelDescription(for: selection.wrappedValue))
                .font(.system(size: 12))
                .foregroundStyle(.secondary)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }

    private func selectedModelDescription(for code: String) -> String {
        guard let model = adminVM.availableModelInfos.first(where: { $0.code == code }) else {
            return code.isEmpty ? "Модель не выбрана" : code
        }
        let provider = model.provider ?? "—"
        let key = model.modelKey ?? model.code
        return "\(provider) · \(key)"
    }

    private var aiApiKeySection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("API-ключ облачной модели")
                .font(.headline)

            HStack(spacing: 8) {
                Image(systemName: adminVM.aiHasApiKey ? "checkmark.seal.fill" : "key.slash")
                    .foregroundStyle(adminVM.aiHasApiKey ? .green : .secondary)
                Text(aiApiKeyStatusText)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            SecureField("Вставьте ключ", text: $aiApiKeyDraft)
                .textFieldStyle(.roundedBorder)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .accessibilityIdentifier("ai-api-key-field")

            HStack(spacing: 10) {
                Button {
                    Task {
                        let saved = await adminVM.saveAiApiKey(aiApiKeyDraft)
                        if saved {
                            aiApiKeyDraft = ""
                        }
                    }
                } label: {
                    HStack {
                        if adminVM.isSavingAiApiKey {
                            ProgressView()
                        }
                        Text("Сохранить ключ")
                    }
                }
                .buttonStyle(.bordered)
                .disabled(
                    aiApiKeyDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                        || adminVM.isSavingAiApiKey
                )
                .accessibilityIdentifier("ai-api-key-save-button")

                Button(role: .destructive) {
                    Task { await adminVM.removeAiApiKey() }
                } label: {
                    Text("Удалить сохранённый ключ")
                }
                .buttonStyle(.borderless)
                .font(.caption)
                .disabled(!adminVM.aiHasApiKey || adminVM.isSavingAiApiKey)
                .accessibilityIdentifier("ai-api-key-delete-button")
            }

            if let aiError = adminVM.aiApiKeyError {
                Text(aiError)
                    .font(.caption)
                    .foregroundStyle(.red)
            }
            if let aiMessage = adminVM.aiApiKeyMessage {
                Text(aiMessage)
                    .font(.caption)
                    .foregroundStyle(.green)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }
    /// В пикере показываем человеческое имя и фактический ключ модели с сервера.
    private func aiModelLabel(for code: String) -> String {
        guard let model = adminVM.availableModelInfos.first(where: { $0.code == code }) else {
            return code
        }
        guard let modelKey = model.modelKey, !modelKey.isEmpty else {
            return model.displayName
        }
        return "\(model.displayName) · \(modelKey)"
    }

    private var aiApiKeyStatusText: String {
        if adminVM.aiHasApiKey {
            if let hint = adminVM.aiApiKeyHint, !hint.isEmpty {
                return "Ключ задан на сервере: \(hint)"
            }
            return "Ключ задан на сервере."
        }
        return "Ключ не задан: генерация работать не будет, пока ключ не добавлен."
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

}
// MARK: - Редактирование предмета (карандаш)

struct EditSubjectSheet: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject var adminVM: AdminViewModel
    let subject: Subject

    @State private var title: String
    @State private var description: String
    @State private var errorMessage: String?
    @State private var isSaving = false

    init(subject: Subject, adminVM: AdminViewModel) {
        self.subject = subject
        self.adminVM = adminVM
        _title = State(initialValue: subject.title)
        _description = State(initialValue: subject.description)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Предмет") {
                    TextField("Название предмета", text: $title)
                        .accessibilityIdentifier("edit-subject-title-field")
                    TextField("Описание", text: $description, axis: .vertical)
                        .lineLimit(2...5)
                        .accessibilityIdentifier("edit-subject-description-field")
                }
                if let errorMessage {
                    Section {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }
                }
            }
            .navigationTitle("Редактирование предмета")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Отмена") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button {
                        save()
                    } label: {
                        if isSaving {
                            ProgressView()
                        } else {
                            Text("Сохранить")
                        }
                    }
                    .disabled(isSaving)
                }
            }
        }
    }

    private func save() {
        let trimmedTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedTitle.isEmpty else {
            errorMessage = "Укажите название предмета."
            return
        }
        var updated = subject
        updated.title = trimmedTitle
        updated.description = description.trimmingCharacters(in: .whitespacesAndNewlines)
        isSaving = true
        errorMessage = nil
        Task {
            let error = await adminVM.saveSubjectSettings(updated)
            isSaving = false
            if let error {
                errorMessage = error
            } else {
                dismiss()
            }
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


// MARK: - Тесты предмета (иконка «три полоски»)

struct SubjectTestsDialog: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var adminVM: AdminViewModel
    let subject: Subject

    @State private var assessments: [Assessment] = []
    @State private var isLoading = false
    @State private var errorMessage: String?

    @State private var showTestForm = false
    @State private var editingAssessment: Assessment?
    @State private var draftName = ""
    @State private var draftDescription = ""
    @State private var draftQuestions = "10"
    @State private var draftMinutes = "30"
    @State private var draftAttempts = "1"
    @State private var hasDeadline = false
    @State private var deadline = Date().addingTimeInterval(86400 * 7)
    @State private var isSaving = false
    @State private var pendingDeletion: Assessment?

    @State private var expandedMaterialsId: UUID?
    @State private var materials: [StudyMaterial] = []
    @State private var isLoadingMaterials = false
    @State private var materialError: String?
    @State private var showFileImporter = false
    @State private var uploadingAssessmentId: UUID?
    @State private var pendingAssessmentId: UUID?
    @State private var isDropTargeted = false
    @State private var showPasteMaterial = false
    @State private var pastedMaterialTitle = ""
    @State private var pastedMaterialText = ""
    @State private var downloadingMaterialId: UUID?
    @State private var downloadedFileURL: URL?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text("Тесты предмета «\(subject.title)»")
                        .font(.headline)

                    if let errorMessage {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }

                    if isLoading && assessments.isEmpty {
                        HStack {
                            Spacer()
                            ProgressView("Загрузка тестов...")
                            Spacer()
                        }
                        .padding(.vertical, 12)
                    } else if assessments.isEmpty {
                        Text("В этом предмете пока нет тестов.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(assessments) { assessment in
                            assessmentCard(assessment)
                        }
                    }

                    Button {
                        startNewTest()
                    } label: {
                        Label("Добавить тест", systemImage: "plus")
                            .font(.subheadline.weight(.semibold))
                    }
                    .buttonStyle(.plain)
                    .foregroundStyle(themeManager.accentColor)
                    .accessibilityIdentifier("subject-add-test-button")

                    if showTestForm {
                        testForm
                    }

                    Button {
                        dismiss()
                    } label: {
                        Text("Закрыть")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                    .padding(.top, 6)
                    .accessibilityIdentifier("subject-tests-close-button")
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("Тесты")
            .navigationBarTitleDisplayMode(.inline)
            .task {
                await loadAssessments()
            }
            .refreshable {
                await loadAssessments()
            }
            .overlay {
                dropHighlight
            }
            .dropDestination(for: ImportedMaterialFile.self) { files, _ in
                handleDroppedFiles(files.map(\.url))
            } isTargeted: { targeted in
                isDropTargeted = targeted
            }
            .sheet(isPresented: $showPasteMaterial) {
                pasteMaterialSheet
            }
            .fileImporter(
                isPresented: $showFileImporter,
                allowedContentTypes: [.pdf, .plainText, .data]
            ) { result in
                switch result {
                case .success(let url):
                    handlePickedFile(url)
                case .failure(let error):
                    materialError = error.localizedDescription
                }
            }
            .sheet(item: Binding(
                get: { downloadedFileURL.map(DownloadedFile.init) },
                set: { if $0 == nil { downloadedFileURL = nil } }
            )) { file in
                ActivityShareSheet(items: [file.url])
            }
            .confirmationDialog(
                "Удалить тест?",
                isPresented: Binding(
                    get: { pendingDeletion != nil },
                    set: { if !$0 { pendingDeletion = nil } }
                ),
                presenting: pendingDeletion
            ) { assessment in
                Button("Удалить", role: .destructive) {
                    deleteAssessment(assessment)
                }
                Button("Отмена", role: .cancel) { pendingDeletion = nil }
            } message: { assessment in
                Text("Тест «\(assessment.name)» будет удалён вместе с привязанными материалами.")
            }
        }
    }

    private func assessmentCard(_ assessment: Assessment) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(assessment.name)
                        .font(.headline)
                    Text("\(assessment.questionsCount) вопросов · \(assessment.durationMinutes) мин · \(assessment.statusTitle)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    if let description = assessment.description, !description.isEmpty {
                        Text(description)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(2)
                    }
                }
                Spacer(minLength: 4)

                Button {
                    startEditing(assessment)
                } label: {
                    Image(systemName: "pencil")
                        .font(.title3)
                        .foregroundStyle(themeManager.accentColor)
                }
                .buttonStyle(.borderless)
                .accessibilityIdentifier("test-edit-\(assessment.id.uuidString)")

                Button {
                    toggleMaterials(for: assessment)
                } label: {
                    Image(systemName: "paperclip")
                        .font(.title3)
                        .foregroundStyle(themeManager.accentColor)
                }
                .buttonStyle(.borderless)
                .accessibilityIdentifier("test-materials-\(assessment.id.uuidString)")

                Button(role: .destructive) {
                    pendingDeletion = assessment
                } label: {
                    Image(systemName: "trash")
                        .font(.title3)
                        .foregroundStyle(.red)
                }
                .buttonStyle(.borderless)
                .accessibilityIdentifier("test-delete-\(assessment.id.uuidString)")
            }

            if expandedMaterialsId == assessment.id {
                materialsSection(for: assessment)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    private func materialsSection(for assessment: Assessment) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Divider()

            if let materialError {
                Text(materialError)
                    .font(.caption)
                    .foregroundStyle(.red)
            }

            if isLoadingMaterials {
                ProgressView()
            } else if materials.isEmpty {
                Text("Материалов пока нет.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else {
                ForEach(materials) { material in
                    HStack(spacing: 8) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(material.title)
                                .font(.subheadline)
                            Text(material.fileType)
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        if downloadingMaterialId == material.id {
                            ProgressView()
                        } else {
                            Button {
                                Task { await downloadMaterial(material) }
                            } label: {
                                Image(systemName: "arrow.down.circle")
                                    .font(.title3)
                                    .foregroundStyle(themeManager.accentColor)
                            }
                            .buttonStyle(.borderless)
                            .disabled(downloadingMaterialId != nil)
                        }
                        Button(role: .destructive) {
                            deleteMaterial(material, assessmentId: assessment.id)
                        } label: {
                            Image(systemName: "trash")
                                .font(.body)
                                .foregroundStyle(.red)
                        }
                        .buttonStyle(.borderless)
                    }
                }
            }

            #if targetEnvironment(simulator)
            materialPasteButton(for: assessment, prominent: true)
            Text("В симуляторе iOS нет доступа к файлам Mac, поэтому выбрать файл невозможно. Введите текст материала — он уйдёт на сервер так же, как файл.")
                .font(.caption2)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            #else
            Button {
                beginMaterialUpload(for: assessment)
                showFileImporter = true
            } label: {
                HStack {
                    if uploadingAssessmentId == assessment.id {
                        ProgressView()
                        Text("Загрузка файла...")
                    } else {
                        Label("Загрузить материал (PDF / DOCX / TXT / MD)", systemImage: "doc.badge.plus")
                            .font(.caption)
                    }
                }
            }
            .buttonStyle(.borderless)
            .disabled(uploadingAssessmentId != nil)
            .accessibilityIdentifier("material-upload-import-\(assessment.id.uuidString)")

            materialPasteButton(for: assessment, prominent: false)

            Text("Файл можно перетащить из Finder (iPad / Mac) в это окно или вставить текст материала.")
                .font(.caption2)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            #endif
        }
    }

    @ViewBuilder
    private func materialPasteButton(for assessment: Assessment, prominent: Bool) -> some View {
        Button {
            beginMaterialUpload(for: assessment)
            pastedMaterialTitle = ""
            pastedMaterialText = ""
            showPasteMaterial = true
        } label: {
            Label(
                prominent ? "Добавить материал текстом" : "Вставить текст материала",
                systemImage: "doc.badge.plus"
            )
            .font(prominent ? .subheadline.weight(.semibold) : .caption)
            .frame(maxWidth: prominent ? .infinity : nil)
            .padding(.vertical, prominent ? 6 : 0)
        }
        .buttonStyle(.borderless)
        .disabled(uploadingAssessmentId != nil)
        .accessibilityIdentifier("material-upload-paste-\(assessment.id.uuidString)")
    }

    @ViewBuilder
    private var dropHighlight: some View {
        if isDropTargeted {
            ZStack(alignment: .top) {
                RoundedRectangle(cornerRadius: 14)
                    .strokeBorder(
                        themeManager.accentColor,
                        style: StrokeStyle(lineWidth: 2, dash: [6, 4])
                    )
                    .padding(6)
                Text("Отпустите файл, чтобы загрузить материал")
                    .font(.footnote.weight(.semibold))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(.thinMaterial, in: Capsule())
                    .padding(.top, 20)
            }
            .allowsHitTesting(false)
        }
    }

    private var pasteMaterialSheet: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 12) {
                TextField("Название материала", text: $pastedMaterialTitle)
                    .textFieldStyle(.roundedBorder)
                    .accessibilityIdentifier("material-title-field")

                Text("Текст материала")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                TextEditor(text: $pastedMaterialText)
                    .frame(minHeight: 220)
                    .padding(6)
                    .overlay {
                        RoundedRectangle(cornerRadius: 8)
                            .stroke(Color(.separator))
                    }
                    .accessibilityIdentifier("material-text-editor")

                if let materialError {
                    Text(materialError)
                        .font(.caption)
                        .foregroundStyle(.red)
                }

                Spacer(minLength: 0)
            }
            .padding(16)
            .navigationTitle("Текст материала")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Отмена") { showPasteMaterial = false }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Загрузить") { uploadPastedMaterial() }
                        .disabled(
                            pastedMaterialText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                            || pendingAssessmentId == nil
                        )
                        .accessibilityIdentifier("material-paste-upload-button")
                }
            }
        }
    }

    private var testForm: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(editingAssessment == nil ? "Новый тест" : "Редактирование теста")
                .font(.headline)

            TextField("Название теста", text: $draftName)
                .textFieldStyle(.roundedBorder)
                .accessibilityIdentifier("test-name-field")

            TextField("Описание", text: $draftDescription, axis: .vertical)
                .textFieldStyle(.roundedBorder)
                .lineLimit(2...4)
                .accessibilityIdentifier("test-description-field")

            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Вопросов")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    TextField("Вопросы", text: $draftQuestions)
                        .textFieldStyle(.roundedBorder)
                        .keyboardType(.numberPad)
                        .accessibilityIdentifier("test-questions-field")
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text("Время, мин")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    TextField("Минуты", text: $draftMinutes)
                        .textFieldStyle(.roundedBorder)
                        .keyboardType(.numberPad)
                        .accessibilityIdentifier("test-minutes-field")
                }
            }

            VStack(alignment: .leading, spacing: 4) {
                Text("Попытки")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                TextField("Попытки", text: $draftAttempts)
                    .textFieldStyle(.roundedBorder)
                    .keyboardType(.numberPad)
                    .accessibilityIdentifier("test-attempts-field")
            }

            Toggle("Дедлайн", isOn: $hasDeadline)
                .accessibilityIdentifier("test-deadline-toggle")
            if hasDeadline {
                DatePicker(
                    "Сдать до",
                    selection: $deadline,
                    displayedComponents: [.date, .hourAndMinute]
                )
                .accessibilityIdentifier("test-deadline-picker")
            }

            HStack(spacing: 10) {
                Button("Отмена") {
                    resetForm()
                }
                .buttonStyle(.bordered)
                .accessibilityIdentifier("test-form-cancel-button")

                Button {
                    saveTest()
                } label: {
                    HStack {
                        if isSaving {
                            ProgressView()
                        }
                        Text("Сохранить")
                    }
                }
                .buttonStyle(.borderedProminent)
                .disabled(
                    draftName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isSaving
                )
                .accessibilityIdentifier("test-form-save-button")
            }
        }
        .padding(12)
        .background(Color(.tertiarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    // MARK: - Действия

    private func loadAssessments() async {
        isLoading = true
        errorMessage = nil
        do {
            assessments = try await adminVM.loadAssessments(for: subject.id)
        } catch {
            errorMessage = error.localizedDescription
            assessments = adminVM.subjects.first(where: { $0.id == subject.id })?.assessments ?? []
        }
        isLoading = false
    }

    private func startNewTest() {
        editingAssessment = nil
        draftName = ""
        draftDescription = ""
        draftQuestions = "\(subject.totalQuestions)"
        draftMinutes = "\(subject.timeLimitMinutes)"
        draftAttempts = "\(subject.maxAttempts ?? 1)"
        hasDeadline = subject.deadline != nil
        deadline = subject.deadline ?? Date().addingTimeInterval(86400 * 7)
        withAnimation(.easeInOut(duration: 0.15)) {
            showTestForm = true
        }
    }

    private func startEditing(_ assessment: Assessment) {
        editingAssessment = assessment
        draftName = assessment.name
        draftDescription = assessment.description ?? ""
        draftQuestions = "\(assessment.questionsCount)"
        draftMinutes = "\(assessment.durationMinutes)"
        draftAttempts = "\(assessment.maxAttempts ?? 1)"
        hasDeadline = assessment.availableUntil != nil
        deadline = assessment.availableUntil ?? Date().addingTimeInterval(86400 * 7)
        withAnimation(.easeInOut(duration: 0.15)) {
            showTestForm = true
        }
    }

    private func resetForm() {
        withAnimation(.easeInOut(duration: 0.15)) {
            showTestForm = false
        }
        editingAssessment = nil
    }

    private func saveTest() {
        let name = draftName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty else { return }
        let description = draftDescription.trimmingCharacters(in: .whitespacesAndNewlines)
        let questionsCount = max(1, Int(draftQuestions) ?? subject.totalQuestions)
        let duration = max(1, Int(draftMinutes) ?? subject.timeLimitMinutes)
        let attempts = max(1, Int(draftAttempts) ?? (subject.maxAttempts ?? 1))
        isSaving = true
        errorMessage = nil

        if var existing = editingAssessment {
            existing.name = name
            existing.description = description.isEmpty ? nil : description
            existing.questionsCount = questionsCount
            existing.durationMinutes = duration
            existing.maxAttempts = attempts
            existing.availableUntil = hasDeadline ? deadline : nil
            Task {
                do {
                    _ = try await adminVM.updateAssessment(existing)
                    isSaving = false
                    resetForm()
                    await loadAssessments()
                } catch {
                    isSaving = false
                    errorMessage = error.localizedDescription
                }
            }
        } else {
            let draft = Assessment(
                id: UUID(),
                subjectId: subject.id,
                name: name,
                description: description.isEmpty ? nil : description,
                isDefault: assessments.isEmpty,
                code: nil,
                status: .published,
                availableFrom: nil,
                availableUntil: hasDeadline ? deadline : nil,
                durationMinutes: duration,
                questionsCount: questionsCount,
                timezone: subject.timezone,
                passingScore: subject.passingScore,
                maxAttempts: attempts,
                shuffleQuestions: subject.shuffleQuestions,
                showResultsImmediately: subject.showResultsImmediately,
                questionsTotal: 0,
                materialsTotal: 0,
                createdBy: nil,
                publishedAt: nil,
                createdAt: nil,
                updatedAt: nil
            )
            Task {
                do {
                    _ = try await adminVM.createAssessment(for: subject.id, from: draft)
                    isSaving = false
                    resetForm()
                    await loadAssessments()
                } catch {
                    isSaving = false
                    errorMessage = error.localizedDescription
                }
            }
        }
    }

    private func deleteAssessment(_ assessment: Assessment) {
        pendingDeletion = nil
        Task {
            do {
                try await adminVM.deleteAssessment(assessment)
                if expandedMaterialsId == assessment.id {
                    expandedMaterialsId = nil
                    materials = []
                }
                await loadAssessments()
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }

    private func toggleMaterials(for assessment: Assessment) {
        if expandedMaterialsId == assessment.id {
            expandedMaterialsId = nil
            materials = []
            return
        }
        expandedMaterialsId = assessment.id
        materials = []
        Task { await reloadMaterials(assessmentId: assessment.id) }
    }

    private func reloadMaterials(assessmentId: UUID) async {
        isLoadingMaterials = true
        materialError = nil
        materials = await adminVM.fetchMaterials(for: subject.id, assessmentId: assessmentId)
        isLoadingMaterials = false
    }

    private func beginMaterialUpload(for assessment: Assessment) {
        materialError = nil
        pendingAssessmentId = assessment.id
    }

    private func handlePickedFile(_ url: URL) {
        guard let assessmentId = pendingAssessmentId else { return }
        let needsAccess = url.startAccessingSecurityScopedResource()
        defer { if needsAccess { url.stopAccessingSecurityScopedResource() } }
        Task {
            materialError = nil
            do {
                _ = try await adminVM.uploadMaterialFile(
                    subjectId: subject.id,
                    fileURL: url,
                    assessmentId: assessmentId
                )
                uploadingAssessmentId = nil
                await reloadMaterials(assessmentId: assessmentId)
            } catch {
                uploadingAssessmentId = nil
                materialError = error.localizedDescription
            }
        }
    }

    /// Загрузка файлов, перетащенных на окно (работает и в симуляторе: файл из Finder).
    private func handleDroppedFiles(_ urls: [URL]) -> Bool {
        let target = expandedMaterialsId
            ?? (assessments.count == 1 ? assessments.first?.id : nil)

        guard let target else {
            materialError = "Раскройте «Материалы» нужного теста и перетащите файл ещё раз."
            return false
        }
        guard let url = urls.first else { return false }

        materialError = nil
        pendingAssessmentId = target
        uploadingAssessmentId = target
        Task { await uploadDroppedFile(url, assessmentId: target) }
        return true
    }

    private func uploadDroppedFile(_ url: URL, assessmentId: UUID) async {
        let accessing = url.startAccessingSecurityScopedResource()
        defer { if accessing { url.stopAccessingSecurityScopedResource() } }
        do {
            _ = try await adminVM.uploadMaterialFile(
                subjectId: subject.id,
                fileURL: url,
                assessmentId: assessmentId
            )
            uploadingAssessmentId = nil
            await reloadMaterials(assessmentId: assessmentId)
        } catch {
            uploadingAssessmentId = nil
            materialError = error.localizedDescription
        }
    }

    private func uploadPastedMaterial() {
        guard let assessmentId = pendingAssessmentId else { return }
        let text = pastedMaterialText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }

        let title = pastedMaterialTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        let baseName = (title.isEmpty ? "Материал" : title)
            .replacingOccurrences(of: "/", with: "-")
            .replacingOccurrences(of: ":", with: "-")
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(baseName)-\(UUID().uuidString.prefix(8)).txt")

        do {
            try text.write(to: url, atomically: true, encoding: .utf8)
        } catch {
            materialError = "Не удалось подготовить текст: \(error.localizedDescription)"
            return
        }

        showPasteMaterial = false
        uploadingAssessmentId = assessmentId
        materialError = nil
        Task {
            do {
                _ = try await adminVM.uploadMaterialFile(
                    subjectId: subject.id,
                    fileURL: url,
                    assessmentId: assessmentId
                )
                uploadingAssessmentId = nil
                await reloadMaterials(assessmentId: assessmentId)
            } catch {
                uploadingAssessmentId = nil
                materialError = error.localizedDescription
            }
            try? FileManager.default.removeItem(at: url)
        }
    }

    private func deleteMaterial(_ material: StudyMaterial, assessmentId: UUID) {
        Task {
            do {
                try await adminVM.deleteMaterial(materialId: material.id, assessmentId: assessmentId)
                await reloadMaterials(assessmentId: assessmentId)
            } catch {
                materialError = error.localizedDescription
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
}

/// Файл, перетащенный на окно приложения (Finder через симулятор, «Файлы» на устройстве).
private struct ImportedMaterialFile: Transferable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(contentType: .item) { file in
            SentTransferredFile(file.url)
        } importing: { received in
            let copy = FileManager.default.temporaryDirectory
                .appendingPathComponent("\(UUID().uuidString)-\(received.file.lastPathComponent)")
            try? FileManager.default.removeItem(at: copy)
            try FileManager.default.copyItem(at: received.file, to: copy)
            return ImportedMaterialFile(url: copy)
        }
    }
}

private struct DownloadedFile: Identifiable {
    let url: URL
    var id: String { url.absoluteString }
}
