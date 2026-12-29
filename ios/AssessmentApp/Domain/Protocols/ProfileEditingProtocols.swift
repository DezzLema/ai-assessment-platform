import Foundation

// Правка своего профиля, вынесена отдельно от протокола авторизации.
protocol ProfileEditingCapable {
    // Сохраняет ФИО вместе с текущим направлением, чтобы его не сбросить.
    func updateFullName(_ fullName: String, directionId: UUID?) async throws -> UserProfile

    // Меняет пароль, возвращает сообщение сервера.
    func changePassword(
        currentPassword: String,
        newPassword: String,
        confirmation: String
    ) async throws -> String
}
