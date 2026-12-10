import SwiftUI

struct ProfileView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    @State private var showDeleteConfirmation = false
    @State private var showDirectionPicker = false
    
    var body: some View {
        NavigationStack {
            List {
                if let user = authViewModel.currentUser {
                    Section("Личные данные") {
                        LabeledContent("ФИО", value: user.fullName)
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
                        .disabled(authViewModel.isLoading)
                    }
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
                
                if let error = authViewModel.errorMessage {
                    Section {
                        Text(error)
                            .font(.footnote)
                            .foregroundStyle(.red)
                    }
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

// Смена направления через PATCH /api/mobile/me (direction_id — UUID из
// публичного справочника GET /api/mobile/directions).
private struct DirectionPickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    
    @State private var directions: [Direction] = []
    @State private var isLoading = true
    @State private var savingDirectionId: UUID?
    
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
