import Foundation
import UIKit

/// Расширенный протокол авторизации для реального Laravel Sanctum API (/api/mobile/auth/*)
protocol RemoteAuthCapable: AuthServiceProtocol, ProfileEditingCapable {
    func loginWithToken(email: String, password: String) async throws -> UserProfile
    func requestRegistrationCode(email: String) async throws -> String?
    func verifyRegistration(
        fullName: String,
        email: String,
        password: String,
        code: String,
        directionId: UUID?
    ) async throws -> UserProfile
    func fetchCurrentUser() async throws -> UserProfile
    /// Публичный справочник направлений (UUID), нужен до входа на регистрации
    /// и в профиле для смены направления.
    func fetchDirections() async throws -> [Direction]
    func updateDirection(directionId: UUID) async throws -> UserProfile
    func logoutFromServer() async
}

final class RemoteAuthService: RemoteAuthCapable {
    static let shared = RemoteAuthService()
    private let api = APIClient.shared
    private let keychain = KeychainManager.shared

    private var deviceName: String {
        "\(UIDevice.current.name) (\(OrganizationBrand.current.rawValue))"
    }

    // MARK: - Вход (сразу возвращает Sanctum-токен и профиль без кода подтверждения)

    func login(email: String, password: String) async throws {
        _ = try await loginWithToken(email: email, password: password)
    }

    func loginWithToken(email: String, password: String) async throws -> UserProfile {
        let payload = LoginRequestDto(
            email: email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
            password: password,
            deviceName: deviceName
        )

        let response: APIEnvelope<AuthDataDto> = try await api.request(
            endpoint: "/api/mobile/auth/login",
            method: .post,
            body: payload,
            requiresAuth: false
        )

        keychain.save(response.data.token, for: .accessToken)
        return response.data.user.toDomain()
    }

    // MARK: - Регистрация: шаг 1 (запрос 6-значного кода на почту)

    func register(fullName: String, email: String, password: String, directionId: UUID?, consent: Bool) async throws {
        _ = try await requestRegistrationCode(email: email)
    }

    func requestRegistrationCode(email: String) async throws -> String? {
        let payload = RequestVerificationCodeDto(
            email: email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        )

        let response: RequestCodeResponseDto = try await api.request(
            endpoint: "/api/mobile/auth/register/request-code",
            method: .post,
            body: payload,
            requiresAuth: false
        )
        return response.debugCode
    }

    // MARK: - Регистрация: шаг 2 (проверка 6-значного кода + создание аккаунта student)

    func verifyEmailCode(email: String, code: String) async throws -> UserProfile {
        throw APIError.serverError(
            statusCode: 400,
            code: "missing_registration_data",
            message: "Для завершения регистрации укажите ФИО и пароль."
        )
    }

    func verifyRegistration(
        fullName: String,
        email: String,
        password: String,
        code: String,
        directionId: UUID?
    ) async throws -> UserProfile {
        let payload = VerifyRegistrationDto(
            email: email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
            code: code.trimmingCharacters(in: .whitespacesAndNewlines),
            fullName: fullName.trimmingCharacters(in: .whitespacesAndNewlines),
            password: password,
            directionId: directionId?.uuidString,
            deviceName: deviceName
        )

        let response: APIEnvelope<AuthDataDto> = try await api.request(
            endpoint: "/api/mobile/auth/register/verify",
            method: .post,
            body: payload,
            requiresAuth: false
        )

        keychain.save(response.data.token, for: .accessToken)
        return response.data.user.toDomain()
    }

    // MARK: - Профиль, выход и удаление аккаунта

    /// Публичный справочник направлений: backend отдаёт UUID (`external_id`),
    /// их и нужно присылать в `direction_id` при регистрации.
    func fetchDirections() async throws -> [Direction] {
        let response: APIEnvelope<[DirectionDto]> = try await api.request(
            endpoint: "/api/mobile/directions",
            method: .get,
            requiresAuth: false
        )
        return response.data.map { $0.toDomain() }
    }

    /// Смена направления из профиля: `PATCH /api/mobile/me`.
    func updateDirection(directionId: UUID) async throws -> UserProfile {
        let payload = UpdateProfileDto(
            fullName: nil,
            directionId: directionId.uuidString.lowercased()
        )
        let response: APIEnvelope<UserDto> = try await api.request(
            endpoint: "/api/mobile/me",
            method: .patch,
            body: payload,
            requiresAuth: true
        )
        return response.data.toDomain()
    }

    /// Сохранение ФИО из профиля: `PATCH /api/mobile/me`.
    /// Текущее направление передаём явно, чтобы не потерять его при обновлении.
    func updateFullName(_ fullName: String, directionId: UUID?) async throws -> UserProfile {
        let payload = UpdateProfileDto(
            fullName: ProfileEditingValidator.normalizedFullName(fullName),
            directionId: directionId?.uuidString.lowercased()
        )
        let response: APIEnvelope<UserDto> = try await api.request(
            endpoint: "/api/mobile/me",
            method: .patch,
            body: payload,
            requiresAuth: true
        )
        return response.data.toDomain()
    }

    /// Смена пароля: `POST /api/mobile/me/password`.
    /// Пароли не логируются и не сохраняются на устройстве.
    func changePassword(
        currentPassword: String,
        newPassword: String,
        confirmation: String
    ) async throws -> String {
        let payload = ChangePasswordRequestDto(
            currentPassword: currentPassword,
            password: newPassword,
            passwordConfirmation: confirmation
        )
        let response: APIMessageResponse = try await api.request(
            endpoint: "/api/mobile/me/password",
            method: .post,
            body: payload,
            requiresAuth: true
        )
        if let message = response.message, !message.isEmpty {
            return message
        }
        return "Пароль изменён. Остальные сеансы завершены."
    }

    func fetchCurrentUser() async throws -> UserProfile {
        let response: APIEnvelope<UserDto> = try await api.request(
            endpoint: "/api/mobile/me",
            method: .get,
            requiresAuth: true
        )
        return response.data.toDomain()
    }

    func logoutFromServer() async {
        try? await api.requestVoid(
            endpoint: "/api/mobile/auth/logout",
            method: .post,
            requiresAuth: true
        )
    }

    func deleteAccount() async throws {
        try await api.requestVoid(
            endpoint: "/api/mobile/auth/delete-account",
            method: .post,
            requiresAuth: true
        )
    }
}
