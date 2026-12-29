import Foundation

// Тело запроса смены пароля.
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

// Проверки формы профиля: ФИО от 3 до 300 символов, пароль от 8 символов.
enum ProfileEditingValidator {
    static let fullNameMinLength = 3
    static let fullNameMaxLength = 300
    static let passwordMinLength = 8

    // Убирает пробелы и переводы строк по краям ФИО.
    static func normalizedFullName(_ raw: String) -> String {
        raw.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    // Текст ошибки для ФИО или nil.
    static func fullNameValidationError(for raw: String) -> String? {
        let normalized = normalizedFullName(raw)
        guard (fullNameMinLength...fullNameMaxLength).contains(normalized.count) else {
            return "ФИО должно содержать от \(fullNameMinLength) до \(fullNameMaxLength) символов."
        }
        return nil
    }

    // Текст ошибки для формы пароля или nil.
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
