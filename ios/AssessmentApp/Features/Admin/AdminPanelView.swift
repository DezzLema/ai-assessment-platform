import SwiftUI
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
                await adminVM.loadAllData()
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
    
    // 1. Настройка предметов (Препод + Админ, удаление/создание только Админ)
    private var subjectsManagementList: some View {
        List {
            ForEach(adminVM.subjects) { subject in
                NavigationLink(destination: SubjectSettingsEditorView(subject: subject, adminVM: adminVM)) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(subject.title)
                            .font(.headline)
                        Text("Модель: \(subject.selectedModel)")
                            .font(.caption)
                            .foregroundStyle(themeManager.accentColor)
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
    
    // 2. Результаты и логи диалогов студентов (Препод + Админ)
    private var resultsList: some View {
        List(adminVM.studentResults) { record in
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text(record.studentName)
                        .font(.headline)
                    Spacer()
                    Text("\(record.score)%")
                        .font(.subheadline.bold())
                        .foregroundStyle(themeManager.accentColor)
                }
                Text("\(record.subjectTitle) • \(record.direction)")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Text(record.dialogSummary)
                    .font(.subheadline)
                    .padding(.top, 2)
            }
            .padding(.vertical, 4)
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

// Экран настройки параметров экзамена и LLM (для Препода и Админа)
struct SubjectSettingsEditorView: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject var themeManager: ThemeManager
    
    @State var subject: Subject
    @ObservedObject var adminVM: AdminViewModel
    @State private var showFileImporter = false
    @State private var uploadedFileName: String?
    
    var body: some View {
        Form {
            Section("Модель ИИ и системный промпт") {
                Picker("Языковая модель", selection: $subject.selectedModel) {
                    ForEach(adminVM.availableModels, id: \.self) { model in
                        Text(model).tag(model)
                    }
                }
                
                VStack(alignment: .leading, spacing: 6) {
                    Text("Системный промпт экзаменатора")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    TextEditor(text: $subject.systemPrompt)
                        .frame(minHeight: 100)
                }
            }
            
            Section("Параметры тестирования") {
                Stepper("Количество вопросов: \(subject.totalQuestions)", value: $subject.totalQuestions, in: 1...50)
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
                Button {
                    showFileImporter = true
                } label: {
                    Label("Загрузить материал (PDF / DOCX)", systemImage: "doc.badge.plus")
                }
                
                if let fileName = uploadedFileName {
                    Text("Загружен: \(fileName)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
        }
        .navigationTitle("Настройка дисциплины")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("Сохранить") {
                    Task {
                        await adminVM.saveSubjectSettings(subject)
                        dismiss()
                    }
                }
                .fontWeight(.semibold)
            }
        }
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: [.pdf, .plainText, .data],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let url = urls.first {
                uploadedFileName = url.lastPathComponent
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
                    .disabled(title.isEmpty)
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
    @State private var direction = OrganizationBrand.current.availableDirections.first ?? ""
    @State private var role: UserRole = .studentOrEmployee
    
    var body: some View {
        NavigationStack {
            Form {
                TextField("ФИО", text: $fullName)
                TextField("Электронная почта", text: $email)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                
                Picker("Роль", selection: $role) {
                    ForEach(UserRole.allCases) { r in
                        Text(r.displayName).tag(r)
                    }
                }
                
                Picker("Направление", selection: $direction) {
                    ForEach(OrganizationBrand.current.availableDirections, id: \.self) { dir in
                        Text(dir).tag(dir)
                    }
                }
            }
            .navigationTitle("Новый пользователь")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Отмена") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Добавить") {
                        Task {
                            await adminVM.addUser(fullName: fullName, email: email, direction: direction, role: role)
                            dismiss()
                        }
                    }
                    .disabled(fullName.isEmpty || email.isEmpty)
                }
            }
        }
    }
}
