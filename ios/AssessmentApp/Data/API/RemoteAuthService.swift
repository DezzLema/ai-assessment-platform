import Foundation
import UIKit

// Авторизация через Laravel Sanctum API.
protocol RemoteAuthCapable: AuthServiceProtocol, ProfileEditingCapable {
    // Вход с токеном и профилем.
    func loginWithToken(email: String, password: String) async throws -> UserProfile
    // Запрос кода подтверждения на почту.
    func requestRegistrationCode(email: String) async throws -> String?
    // Проверка кода и создание аккаунта.
    func verifyRegistration(
        fullName: String,
        email: String,
        password: String,
        code: String,
        directionId: UUID?,
        consent: Bool
    ) async throws -> UserProfile
    // Загружает профиль текущего пользователя.
    func fetchCurrentUser() async throws -> UserProfile
    // Справочник направлений с сервера, нужен до входа и в профиле.
    func fetchDirections() async throws -> [Direction]
    // Меняет направление.
    func updateDirection(directionId: UUID) async throws -> UserProfile
    // Выход на сервере.
    func logoutFromServer() async
}

// Работа с /api/mobile/auth и /api/mobile/me.
final class RemoteAuthService: RemoteAuthCapable {
    static let shared = RemoteAuthService()
    private let api = APIClient.shared
    private let keychain = KeychainManager.shared

    private var deviceName: String {
        "\(UIDevice.current.name) (\(OrganizationBrand.current.rawValue))"
    }

    // Вход, профиль здесь не нужен.
    func login(email: String, password: String) async throws {
        _ = try await loginWithToken(email: email, password: password)
    }

    // Вход с получением профиля и сохранением токена.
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

    // Регистрация, шаг 1: запрос кода.
    func register(fullName: String, email: String, password: String, directionId: UUID?, consent: Bool) async throws {
        _ = try await requestRegistrationCode(email: email)
    }

    // Запрашивает код подтверждения на почту.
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

    // Регистрация, шаг 2: проверка кода.
    func verifyEmailCode(email: String, code: String) async throws -> UserProfile {
        throw APIError.serverError(
            statusCode: 400,
            code: "missing_registration_data",
            message: "Для завершения регистрации укажите ФИО и пароль."
        )
    }

    // Подтверждает код и создаёт аккаунт.
    func verifyRegistration(
        fullName: String,
        email: String,
        password: String,
        code: String,
        directionId: UUID?,
        consent: Bool
    ) async throws -> UserProfile {
        let payload = VerifyRegistrationDto(
            email: email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
            code: code.trimmingCharacters(in: .whitespacesAndNewlines),
            fullName: fullName.trimmingCharacters(in: .whitespacesAndNewlines),
            password: password,
            directionId: directionId?.uuidString,
            deviceName: deviceName,
            consent: consent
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

    // Профиль, выход и удаление аккаунта.

    // Справочник направлений с сервера.
    func fetchDirections() async throws -> [Direction] {
        let response: APIEnvelope<[DirectionDto]> = try await api.request(
            endpoint: "/api/mobile/directions",
            method: .get,
            requiresAuth: false
        )
        return response.data.map { $0.toDomain() }
    }

    // Меняет направление из профиля.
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

    // Сохраняет ФИО, передавая текущее направление, чтобы его не сбросить.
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

    // Меняет пароль. Пароли не логируются и не сохраняются.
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

    // Загружает профиль текущего пользователя.
    func fetchCurrentUser() async throws -> UserProfile {
        let response: APIEnvelope<UserDto> = try await api.request(
            endpoint: "/api/mobile/me",
            method: .get,
            requiresAuth: true
        )
        return response.data.toDomain()
    }

    // Выход на сервере, ошибки не важны.
    func logoutFromServer() async {
        try? await api.requestVoid(
            endpoint: "/api/mobile/auth/logout",
            method: .post,
            requiresAuth: true
        )
    }

    // Удаляет аккаунт на сервере.
    func deleteAccount() async throws {
        try await api.requestVoid(
            endpoint: "/api/mobile/auth/delete-account",
            method: .post,
            requiresAuth: true
        )
    }
}
