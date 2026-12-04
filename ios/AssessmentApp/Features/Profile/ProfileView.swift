import SwiftUI

struct ProfileView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    @State private var showDeleteConfirmation = false
    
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
                            Text(user.direction)
                                .font(.subheadline)
                        }
                        .padding(.vertical, 2)
                    }
                    
                    // Переключатель роли для тестирования интерфейса Препода и Админа на моках
                    Section("Режим тестирования ролей (Debug)") {
                        Picker("Текущая роль", selection: Binding(
                            get: { user.role },
                            set: { newRole in
                                authViewModel.currentUser?.role = newRole
                            }
                        )) {
                            ForEach(UserRole.allCases) { role in
                                Text(role.displayName).tag(role)
                            }
                        }
                    }
                }
                
                // Переключатель Светлой / Тёмной / Системной темы
                Section("Оформление") {
                    Picker("Тема приложения", selection: $themeManager.selectedScheme) {
                        ForEach(AppColorScheme.allCases) { scheme in
                            Text(scheme.rawValue).tag(scheme)
                        }
                    }
                    .pickerStyle(.segmented)
                    .padding(.vertical, 4)
                }
                
                // Управление аккаунтом (требования безопасности App Store)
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
                } footer: {
                    Text("Удаление аккаунта безвозвратно сотрет вашу историю попыток и логи диалогов из системы \(themeManager.brandTitle).")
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
                Text("Это действие нельзя отменить. Все ваши результаты и данные будут удалены.")
            }
        }
    }
}
