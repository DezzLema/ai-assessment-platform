import SwiftUI

// Профиль: личные данные, пароль, тема и выход.
struct ProfileView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    @State private var showDeleteConfirmation = false
    @State private var showDirectionPicker = false
    @State private var isEditingName = false
    @State private var nameDraft = ""
    @State private var showPasswordForm = false
    @State private var currentPassword = ""
    @State private var newPassword = ""
    @State private var passwordConfirmation = ""

    // Идёт сохранение профиля.
    private var isProfileBusy: Bool {
        authViewModel.isSavingFullName || authViewModel.isChangingPassword
    }
    
    // Разделы профиля.
    var body: some View {
        NavigationStack {
            List {
                if let success = authViewModel.profileSuccessMessage {
                    Section {
                        Text(success)
                            .font(.footnote)
                            .foregroundStyle(.green)
                            .accessibilityIdentifier("profile-success")
                    }
                }

                if let error = authViewModel.errorMessage {
                    Section {
                        Text(error)
                            .font(.footnote)
                            .foregroundStyle(.red)
                            .accessibilityIdentifier("profile-error")
                    }
                }

                if let user = authViewModel.currentUser {
                    Section("Личные данные") {
                        LabeledContent("ФИО", value: user.fullName)
                        if isEditingName {
                            TextField("ФИО", text: $nameDraft)
                                .textContentType(.name)
                                .autocorrectionDisabled()
                                .accessibilityIdentifier("profile-name-field")

                            Button {
                                Task {
                                    if await authViewModel.saveFullName(nameDraft) {
                                        isEditingName = false
                                    }
                                }
                            } label: {
                                HStack {
                                    if authViewModel.isSavingFullName {
                                        ProgressView()
                                    }
                                    Text("Сохранить")
                                        .foregroundStyle(themeManager.accentColor)
                                }
                            }
                            .disabled(isProfileBusy)
                            .accessibilityIdentifier("profile-save-name")
                        } else {
                            Button {
                                nameDraft = user.fullName
                                isEditingName = true
                            } label: {
                                HStack {
                                    Label("Изменить ФИО", systemImage: "pencil")
                                        .foregroundStyle(themeManager.accentColor)
                                    Spacer()
                                }
                            }
                            .accessibilityIdentifier("profile-edit-name")
                            .disabled(isProfileBusy)
                        }
                        LabeledContent("Почта", value: user.email)
                        LabeledContent("Роль", value: user.role.displayName)
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Направление")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text(user.directionTitle)
                                .font(.subheadline)
                        }
                        .padding(.vertical, 2)
                        
                        Button {
                            showDirectionPicker = true
                        } label: {
                            HStack {
                                Label("Сменить направление", systemImage: "arrow.triangle.swap")
                                    .foregroundStyle(themeManager.accentColor)
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .disabled(
                            authViewModel.isLoading
                                || authViewModel.isSavingFullName
                                || authViewModel.isChangingPassword
                        )
                    }
                }

                Section("Безопасность") {
                    if showPasswordForm {
                        SecureField("Текущий пароль", text: $currentPassword)
                            .textContentType(.password)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .accessibilityIdentifier("profile-current-password")

                        SecureField("Новый пароль", text: $newPassword)
                            .textContentType(.newPassword)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .accessibilityIdentifier("profile-new-password")

                        SecureField("Повторите новый пароль", text: $passwordConfirmation)
                            .textContentType(.newPassword)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .accessibilityIdentifier("profile-password-confirm")

                        Button {
                            Task {
                                let changed = await authViewModel.changePassword(
                                    currentPassword: currentPassword,
                                    newPassword: newPassword,
                                    confirmation: passwordConfirmation
                                )
                                if changed {
                                    currentPassword = ""
                                    newPassword = ""
                                    passwordConfirmation = ""
                                }
                            }
                        } label: {
                            HStack {
                                if authViewModel.isChangingPassword {
                                    ProgressView()
                                }
                                Text("Сохранить пароль")
                                    .foregroundStyle(themeManager.accentColor)
                            }
                        }
                        .disabled(isProfileBusy)
                        .accessibilityIdentifier("profile-save-password")
                    } else {
                        Button {
                            showPasswordForm = true
                        } label: {
                            HStack {
                                Label("Сменить пароль", systemImage: "lock.rotation")
                                    .foregroundStyle(themeManager.accentColor)
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .accessibilityIdentifier("profile-change-password")
                        .disabled(isProfileBusy)
                    }
                }
                
                Section("Успеваемость") {
                    NavigationLink {
                        AttemptsHistoryView()
                    } label: {
                        Label("Мои результаты", systemImage: "chart.bar.xaxis")
                    }
                    .accessibilityIdentifier("profile-attempts-history")
                }

                Section("Оформление") {
                    Picker("Тема приложения", selection: $themeManager.selectedScheme) {
                        ForEach(AppColorScheme.allCases) { scheme in
                            Text(scheme.rawValue).tag(scheme)
                        }
                    }
                    .pickerStyle(.segmented)
                    .padding(.vertical, 4)
                }
                
                Section {
                    Button(role: .destructive) {
                        authViewModel.logout()
                    } label: {
                        Label("Выйти из аккаунта", systemImage: "rectangle.portrait.and.arrow.right")
                    }
                    
                    Button(role: .destructive) {
                        showDeleteConfirmation = true
                    } label: {
                        Label("Удалить аккаунт и данные", systemImage: "trash")
                    }
                    .disabled(authViewModel.isLoading)
                } footer: {
                    Text("Удаление аккаунта скроет ваш профиль и запланирует безвозвратную очистку данных из системы \(themeManager.brandTitle).")
                }
            }
            .navigationTitle("Профиль")
            .confirmationDialog(
                "Вы уверены, что хотите удалить аккаунт?",
                isPresented: $showDeleteConfirmation,
                titleVisibility: .visible
            ) {
                Button("Удалить навсегда", role: .destructive) {
                    Task {
                        await authViewModel.deleteAccount()
                    }
                }
                Button("Отмена", role: .cancel) {}
            } message: {
                Text("Это действие нельзя отменить. Доступ к текущему аккаунту будет немедленно закрыт.")
            }
            .sheet(isPresented: $showDirectionPicker) {
                DirectionPickerSheet(authViewModel: authViewModel)
            }
        }
    }
}

// Лист выбора направления из справочника сервера.
private struct DirectionPickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    
    @State private var directions: [Direction] = []
    @State private var isLoading = true
    @State private var savingDirectionId: UUID?
    
    // Список направлений и сохранение выбора.
    var body: some View {
        NavigationStack {
            List {
                if isLoading {
                    HStack {
                        ProgressView()
                        Text("Загрузка направлений...")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                } else if directions.isEmpty {
                    Text("Справочник направлений недоступен. Проверьте подключение к серверу.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(directions) { dir in
                        Button {
                            Task {
                                savingDirectionId = dir.id
                                let saved = await authViewModel.updateDirection(dir.id)
                                savingDirectionId = nil
                                if saved { dismiss() }
                            }
                        } label: {
                            HStack {
                                Text(dir.title)
                                    .font(.subheadline)
                                    .foregroundStyle(.primary)
                                    .multilineTextAlignment(.leading)
                                Spacer()
                                if savingDirectionId == dir.id {
                                    ProgressView()
                                } else if authViewModel.currentUser?.directionId == dir.id {
                                    Image(systemName: "checkmark.circle.fill")
                                        .foregroundStyle(themeManager.accentColor)
                                }
                            }
                        }
                        .disabled(savingDirectionId != nil)
                    }
                }
                
                if let error = authViewModel.errorMessage {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.red)
                }
            }
            .navigationTitle("Направление")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Отмена") { dismiss() }
                }
            }
            .task {
                directions = await authViewModel.fetchDirections()
                isLoading = false
            }
        }
    }
}
