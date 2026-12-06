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
                            Text(user.directionTitle)
                                .font(.subheadline)
                        }
                        .padding(.vertical, 2)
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
        }
    }
}
