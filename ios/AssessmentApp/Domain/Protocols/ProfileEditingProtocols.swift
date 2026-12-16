import Foundation

/// Редактирование собственного профиля:
/// `PATCH /api/mobile/me` (ФИО) и `POST /api/mobile/me/password` (пароль).
/// Вынесено из `AuthServiceProtocol`, чтобы не расширять общий протокол авторизации.
protocol ProfileEditingCapable {
    /// Сохраняет ФИО, передавая текущее направление, чтобы его не сбросить.
    func updateFullName(_ fullName: String, directionId: UUID?) async throws -> UserProfile

    /// Меняет пароль и возвращает сообщение сервера об успехе.
    func changePassword(
        currentPassword: String,
        newPassword: String,
        confirmation: String
    ) async throws -> String
}
