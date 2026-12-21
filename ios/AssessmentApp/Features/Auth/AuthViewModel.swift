import Foundation
import Combine
import SwiftData

@MainActor
final class AuthViewModel: ObservableObject {
    @Published var currentUser: UserProfile? {
        didSet { persistUserCache() }
    }
    @Published var isLoading = false
    @Published var errorMessage: String?
    /// Отдельные состояния форм редактирования профиля нужны для индикаторов
    /// загрузки и защиты от повторной отправки. Смена направления в UI
    /// блокируется на время запроса ФИО, чтобы не перезаписать `direction_id`.
    @Published var isSavingFullName = false
    @Published var isChangingPassword = false
    @Published var profileSuccessMessage: String?
    
    // Состояние подтверждения регистрации (6-значный код)
    @Published var isAwaitingVerification = false
    @Published var pendingFullName = ""
    @Published var pendingEmail = ""
    @Published var pendingPassword = ""
    @Published var pendingDirectionId: UUID?
    @Published var pendingConsent = false
    @Published var debugVerificationCode: String?
    
    private let authService: RemoteAuthCapable
    private let keychain = KeychainManager.shared
    private let localDB = LocalDatabaseManager.shared
    private var sessionObserver: AnyCancellable?
    
    init(authService: RemoteAuthCapable = RemoteAuthService.shared) {
        self.authService = authService
        #if DEBUG
        // Детерминированный старт UI-тестов: без этого запуск после
        // авторизованного сценария зависел бы от содержимого Keychain.
        if ProcessInfo.processInfo.environment["UITEST_RESET_SESSION"] == "1" {
            keychain.clearAllTokens()
            localDB.clearAllUserData()
        }
        #endif
        restoreSession()
        observeUnauthorizedEvents()
    }
    
    var isAuthenticated: Bool {
        currentUser != nil
    }
    
    private func observeUnauthorizedEvents() {
        sessionObserver = NotificationCenter.default.publisher(for: .apiSessionExpired)
            .receive(on: RunLoop.main)
            .sink { [weak self] _ in
                self?.forceLocalLogout()
            }
    }
    
    private func restoreSession() {
        guard keychain.read(for: .accessToken) != nil else { return }
        let descriptor = FetchDescriptor<CachedUserEntity>(
            sortBy: [SortDescriptor(\.updatedAt, order: .reverse)]
        )
        if let cached = try? localDB.context.fetch(descriptor).first {
            self.currentUser = cached.toDomain()
        }
        
        // Фоново обновляем профиль с сервера, чтобы подхватить смену роли или блокировку
        Task {
            if let freshUser = try? await authService.fetchCurrentUser() {
                self.currentUser = freshUser
            }
        }
    }
    
    private func persistUserCache() {
        try? localDB.context.delete(model: CachedUserEntity.self)
        if let user = currentUser {
            localDB.context.insert(CachedUserEntity(from: user))
        }
        try? localDB.context.save()
    }
    
    // MARK: - Направления (публичный справочник сервера)

    /// `GET /api/mobile/directions` — единственный источник UUID направлений.
    /// При отсутствии сети возвращаем кэш прошлой сессии (его id тоже серверные),
    /// но никогда не локальный список бренда: его id приводит к 422 на регистрации.
    func fetchDirections() async -> [Direction] {
        if let fresh = try? await authService.fetchDirections(), !fresh.isEmpty {
            cacheDirections(fresh)
            return fresh
        }
        return cachedDirections()
    }

    private func cachedDirections() -> [Direction] {
        let descriptor = FetchDescriptor<CachedDirectionEntity>(sortBy: [SortDescriptor(\.sortOrder)])
        return (try? localDB.context.fetch(descriptor).map { $0.toDomain() }) ?? []
    }

    private func cacheDirections(_ directions: [Direction]) {
        try? localDB.context.delete(model: CachedDirectionEntity.self)
        for dir in directions {
            localDB.context.insert(CachedDirectionEntity(from: dir))
        }
        try? localDB.context.save()
    }

    /// `PATCH /api/mobile/me` с новым `direction_id`.
    func updateDirection(_ directionId: UUID) async -> Bool {
        isLoading = true
        errorMessage = nil
        profileSuccessMessage = nil
        defer { isLoading = false }
        do {
            currentUser = try await authService.updateDirection(directionId: directionId)
            return true
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }

    // MARK: - Редактирование профиля

    /// `PATCH /api/mobile/me` с новым `full_name`.
    /// Текущее направление передаётся явно, чтобы не сбросить его.
    func saveFullName(_ fullName: String) async -> Bool {
        let trimmed = ProfileEditingValidator.normalizedFullName(fullName)
        if let validationError = ProfileEditingValidator.fullNameValidationError(for: trimmed) {
            profileSuccessMessage = nil
            errorMessage = validationError
            return false
        }
        guard !isSavingFullName else { return false }

        isSavingFullName = true
        errorMessage = nil
        profileSuccessMessage = nil
        defer { isSavingFullName = false }

        do {
            currentUser = try await authService.updateFullName(
                trimmed,
                directionId: currentUser?.directionId
            )
            profileSuccessMessage = "ФИО сохранено."
            return true
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }

    /// `POST /api/mobile/me/password`. Пароли не логируются и не сохраняются.
    func changePassword(
        currentPassword: String,
        newPassword: String,
        confirmation: String
    ) async -> Bool {
        if let validationError = ProfileEditingValidator.passwordValidationError(
            currentPassword: currentPassword,
            newPassword: newPassword,
            confirmation: confirmation
        ) {
            profileSuccessMessage = nil
            errorMessage = validationError
            return false
        }
        guard !isChangingPassword else { return false }

        isChangingPassword = true
        errorMessage = nil
        profileSuccessMessage = nil
        defer { isChangingPassword = false }

        do {
            profileSuccessMessage = try await authService.changePassword(
                currentPassword: currentPassword,
                newPassword: newPassword,
                confirmation: confirmation
            )
            return true
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }

    // MARK: - Вход (без кода подтверждения)
    
    func login(email: String, password: String) async {
        let cleanEmail = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanEmail.isEmpty else {
            errorMessage = "Введите электронную почту"
            return
        }
        guard !password.isEmpty else {
            errorMessage = "Введите пароль"
            return
        }
        
        isLoading = true
        errorMessage = nil
        do {
            let user = try await authService.loginWithToken(email: cleanEmail, password: password)
            currentUser = user
            isAwaitingVerification = false
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    // MARK: - Регистрация (шаг 1: отправка 6-значного кода на почту)
    
    func register(
        fullName: String,
        email: String,
        password: String,
        directionId: UUID?,
        consent: Bool,
        consentRequired: Bool
    ) async {
        let cleanName = fullName.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanEmail = email.trimmingCharacters(in: .whitespacesAndNewlines)
        
        guard cleanName.count >= 3 else {
            errorMessage = "Укажите ФИО полностью"
            return
        }
        guard cleanEmail.contains("@"), cleanEmail.contains(".") else {
            errorMessage = "Проверьте адрес почты"
            return
        }
        guard password.count >= 8 else {
            errorMessage = "Пароль должен быть не короче 8 символов"
            return
        }
        guard !consentRequired || consent else {
            errorMessage = "Без согласия на обработку персональных данных регистрация невозможна"
            return
        }
        guard directionId != nil else {
            errorMessage = "Выберите направление"
            return
        }
        
        isLoading = true
        errorMessage = nil
        do {
            let debugCode = try await authService.requestRegistrationCode(email: cleanEmail)
            pendingFullName = cleanName
            pendingEmail = cleanEmail
            pendingPassword = password
            pendingDirectionId = directionId
            // Для ВТ согласие уже проверено выше; для РИТГ оно необязательно,
            // но отмеченное пользователем согласие всё равно сохраняем локально.
            pendingConsent = consent
            debugVerificationCode = debugCode
            isAwaitingVerification = true
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    // MARK: - Регистрация (шаг 2: проверка 6-значного кода)
    
    func verifyCode(_ code: String) async {
        let cleanCode = code.trimmingCharacters(in: .whitespacesAndNewlines)
        guard cleanCode.count == 6 else {
            errorMessage = "Введите 6-значный код из письма"
            return
        }
        
        isLoading = true
        errorMessage = nil
        do {
            let user = try await authService.verifyRegistration(
                fullName: pendingFullName,
                email: pendingEmail,
                password: pendingPassword,
                code: cleanCode,
                directionId: pendingDirectionId
            )
            currentUser = user
            isAwaitingVerification = false
            if pendingConsent {
                storePersonalDataConsent(for: user)
            }
            pendingPassword = ""
            debugVerificationCode = nil
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }

    /// Согласие на обработку ПДн хранится только на устройстве:
    /// серверный контракт регистрации не содержит такого поля.
    private func storePersonalDataConsent(for user: UserProfile) {
        let payload: [String: String] = [
            "acceptedAt": ISO8601DateFormatter().string(from: Date()),
            "email": user.email
        ]
        if let data = try? JSONEncoder().encode(payload) {
            UserDefaults.standard.set(data, forKey: "personal_data_consent.\(user.id.uuidString)")
        }
        pendingConsent = false
    }
    
    func resendRegistrationCode() async {
        guard !pendingEmail.isEmpty else { return }
        isLoading = true
        errorMessage = nil
        do {
            debugVerificationCode = try await authService.requestRegistrationCode(email: pendingEmail)
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    // MARK: - Выход и удаление аккаунта
    
    func logout() {
        Task {
            await authService.logoutFromServer()
        }
        forceLocalLogout()
    }
    
    func forceLocalLogout() {
        keychain.clearAllTokens()
        localDB.clearAllUserData()
        currentUser = nil
        profileSuccessMessage = nil
        isSavingFullName = false
        isChangingPassword = false
        isAwaitingVerification = false
        pendingEmail = ""
        pendingPassword = ""
        pendingConsent = false
        debugVerificationCode = nil
    }
    
    func deleteAccount() async {
        isLoading = true
        errorMessage = nil
        profileSuccessMessage = nil
        do {
            try await authService.deleteAccount()
            forceLocalLogout()
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}
