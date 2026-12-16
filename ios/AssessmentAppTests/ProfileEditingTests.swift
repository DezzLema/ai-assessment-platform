//
//  ProfileEditingTests.swift
//  AssessmentAppTests
//
//  Чистые тесты редактирования профиля: snake_case-запросы и клиентская
//  валидация. Без сети и без запуска приложения.
//

import Foundation
import Testing
@testable import AssessmentApp_VT

struct ProfileEditingTests {

    // MARK: - Кодирование запросов

    @Test func changePasswordRequestUsesSnakeCaseKeys() throws {
        let dto = ChangePasswordRequestDto(
            currentPassword: "old-password",
            password: "new-password",
            passwordConfirmation: "new-password"
        )

        let data = try JSONEncoder().encode(dto)
        let json = try #require(
            JSONSerialization.jsonObject(with: data) as? [String: String]
        )

        #expect(json == [
            "current_password": "old-password",
            "password": "new-password",
            "password_confirmation": "new-password"
        ])
        #expect(json["currentPassword"] == nil)
        #expect(json["passwordConfirmation"] == nil)
    }

    @Test func updateProfileRequestUsesSnakeCaseKeys() throws {
        let dto = UpdateProfileDto(
            fullName: "Иван Иванов",
            directionId: "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        )

        let data = try JSONEncoder().encode(dto)
        let json = try #require(
            JSONSerialization.jsonObject(with: data) as? [String: Any]
        )

        #expect(json["full_name"] as? String == "Иван Иванов")
        #expect(json["direction_id"] as? String == "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")
        #expect(json["fullName"] == nil)
        #expect(json["directionId"] == nil)
    }

    @Test func updateProfileRequestOmitsMissingDirection() throws {
        let dto = UpdateProfileDto(fullName: "Иван Иванов", directionId: nil)

        let data = try JSONEncoder().encode(dto)
        let json = try #require(
            JSONSerialization.jsonObject(with: data) as? [String: Any]
        )

        #expect(json["full_name"] as? String == "Иван Иванов")
        #expect(json.keys.contains("direction_id") == false)
    }

    // MARK: - Валидация ФИО

    @Test func fullNameIsTrimmedBeforeValidation() {
        #expect(
            ProfileEditingValidator.normalizedFullName("  Иван Иванов \n")
                == "Иван Иванов"
        )
        #expect(
            ProfileEditingValidator.fullNameValidationError(for: "  Иван Иванов \n")
                == nil
        )
    }

    @Test func fullNameLengthBoundaries() {
        #expect(ProfileEditingValidator.fullNameValidationError(for: "Ив") != nil)
        #expect(ProfileEditingValidator.fullNameValidationError(for: "   ") != nil)
        #expect(ProfileEditingValidator.fullNameValidationError(for: "Иван") == nil)
        #expect(
            ProfileEditingValidator.fullNameValidationError(
                for: String(repeating: "а", count: 300)
            ) == nil
        )
        #expect(
            ProfileEditingValidator.fullNameValidationError(
                for: String(repeating: "а", count: 301)
            ) != nil
        )
    }

    // MARK: - Валидация смены пароля

    @Test func passwordChangeRequiresCurrentPassword() {
        #expect(
            ProfileEditingValidator.passwordValidationError(
                currentPassword: "",
                newPassword: "new-password",
                confirmation: "new-password"
            ) != nil
        )
    }

    @Test func passwordChangeRequiresMinimumLength() {
        #expect(
            ProfileEditingValidator.passwordValidationError(
                currentPassword: "old-password",
                newPassword: "1234567",
                confirmation: "1234567"
            ) != nil
        )
        #expect(
            ProfileEditingValidator.passwordValidationError(
                currentPassword: "old-password",
                newPassword: "12345678",
                confirmation: "12345678"
            ) == nil
        )
    }

    @Test func passwordChangeRequiresMatchingConfirmation() {
        #expect(
            ProfileEditingValidator.passwordValidationError(
                currentPassword: "old-password",
                newPassword: "new-password",
                confirmation: "other-password"
            ) != nil
        )
        #expect(
            ProfileEditingValidator.passwordValidationError(
                currentPassword: "old-password",
                newPassword: "new-password",
                confirmation: "new-password"
            ) == nil
        )
    }
}
