import SwiftUI
import SwiftData
import UniformTypeIdentifiers

struct AdminPanelView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    @StateObject private var adminVM = AdminViewModel()
    
    @State private var selectedTab = 0
    @State private var showAddSubjectSheet = false
    @State private var showAddUserSheet = false
    
    var isAdmin: Bool {
        authViewModel.currentUser?.role == .admin
    }
    
    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("Раздел", selection: $selectedTab) {
                    Text("Дисциплины").tag(0)
                    Text("Результаты").tag(1)
                    if isAdmin {
                        Text("Пользователи").tag(2)
                    }
                }
                .pickerStyle(.segmented)
                .padding()
                .background(themeManager.cardBackgroundColor)
                
                if let error = adminVM.errorMessage {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.red)
                        .padding(.horizontal)
                        .padding(.top, 6)
                }
                
                if selectedTab == 0 {
                    subjectsManagementList
                } else if selectedTab == 1 {
                    resultsList
                } else if isAdmin {
                    usersManagementList
                }
            }
            .background(themeManager.backgroundColor)
            .navigationTitle(isAdmin ? "Админ-панель" : "Панель преподавателя")
            .toolbar {
                if isAdmin && selectedTab == 0 {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { showAddSubjectSheet = true } label: {
                            Image(systemName: "plus")
                        }
                    }
                }
                if isAdmin && selectedTab == 2 {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { showAddUserSheet = true } label: {
                            Image(systemName: "person.badge.plus")
                        }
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
        }
    }
    
    // 1. Настройка предметов и банка вопросов (Преподаватель + Админ, создание/удаление только Админ)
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
    
    // 2. Результаты и протоколы попыток студентов (Преподаватель + Админ)
    private var resultsList: some View {
        List(adminVM.studentResults) { record in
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
    
    // 3. Управление пользователями (Только Админ)
    private var usersManagementList: some View {
        List {
            ForEach(adminVM.users) { user in
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(user.fullName)
                            .font(.headline)
                        Spacer()
                        Text(user.role.displayName)
                            .font(.caption2.weight(.semibold))
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(themeManager.accentColor.opacity(0.15))
                            .clipShape(Capsule())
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
}

// Экран настройки параметров экзамена, банка вопросов, материалов и LLM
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

            Section("Банк вопросов") {
                NavigationLink(destination: AdminQuestionsEditorView(subject: subject, adminVM: adminVM)) {
                    Label("Управление вопросами и критериями", systemImage: "list.bullet.rectangle.portrait")
                        .foregroundStyle(themeManager.accentColor)
                }
            }

            Section {
                if adminVM.availableModels.isEmpty {
                    Text("Список моделей загружается с сервера...")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    Picker("Языковая модель", selection: $adminVM.selectedGenerationModelCode) {
                        ForEach(adminVM.availableModels, id: \.self) { model in
                            Text(model).tag(model)
                        }
                    }
                }

                VStack(alignment: .leading, spacing: 6) {
                    Text("Системный промпт генерации вопросов")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    TextEditor(text: $adminVM.activeGenerationPromptBody)
                        .frame(minHeight: 110)
                }
            } header: {
                Text("Генерация вопросов — глобально")
            } footer: {
                Text("Настройки применяются ко всем дисциплинам при генерации вопросов.")
            }

            Section {
                if adminVM.availableModels.isEmpty {
                    Text("Список моделей загружается с сервера...")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    Picker("Языковая модель", selection: $adminVM.selectedGradingModelCode) {
                        ForEach(adminVM.availableModels, id: \.self) { model in
                            Text(model).tag(model)
                        }
                    }
                }

                VStack(alignment: .leading, spacing: 6) {
                    Text("Системный промпт проверки ответов")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    TextEditor(text: $adminVM.activeGradingPromptBody)
                        .frame(minHeight: 110)
                }
            } header: {
                Text("Проверка ответов — глобально")
            } footer: {
                Text("Настройки применяются ко всем дисциплинам при проверке открытых ответов. Изменения промпта создают новую версию.")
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
