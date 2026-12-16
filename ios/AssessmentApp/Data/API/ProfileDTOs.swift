import Foundation

// MARK: - Смена пароля (POST /api/mobile/me/password)

struct ChangePasswordRequestDto: Encodable {
    let currentPassword: String
    let password: String
    let passwordConfirmation: String

    enum CodingKeys: String, CodingKey {
        case currentPassword = "current_password"
        case password
        case passwordConfirmation = "password_confirmation"
    }
}

// MARK: - Клиентская валидация полей профиля

/// Чистые правила для формы профиля. Повторяют серверные ограничения:
/// `full_name` — от 3 до 300 символов, пароль — не короче 8 символов
/// и с подтверждением.
enum ProfileEditingValidator {
    static let fullNameMinLength = 3
    static let fullNameMaxLength = 300
    static let passwordMinLength = 8

    /// Обрезает пробелы и переводы строк по краям ФИО.
    static func normalizedFullName(_ raw: String) -> String {
        raw.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Возвращает текст ошибки для `full_name` или nil, если значение допустимо.
    static func fullNameValidationError(for raw: String) -> String? {
        let normalized = normalizedFullName(raw)
        guard (fullNameMinLength...fullNameMaxLength).contains(normalized.count) else {
            return "ФИО должно содержать от \(fullNameMinLength) до \(fullNameMaxLength) символов."
        }
        return nil
    }

    /// Возвращает текст ошибки для формы смены пароля или nil, если всё заполнено верно.
    static func passwordValidationError(
        currentPassword: String,
        newPassword: String,
        confirmation: String
    ) -> String? {
        if currentPassword.isEmpty {
            return "Введите текущий пароль."
        }
        if newPassword.count < passwordMinLength {
            return "Новый пароль должен быть не короче \(passwordMinLength) символов."
        }
        if newPassword != confirmation {
            return "Пароль и подтверждение не совпадают."
        }
        return nil
    }
}
