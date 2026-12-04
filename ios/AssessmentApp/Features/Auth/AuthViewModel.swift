import Foundation
import Combine

@MainActor
final class AuthViewModel: ObservableObject {
    @Published var currentUser: UserProfile? {
        didSet { persistUserCache() }
    }
    @Published var isLoading = false
    @Published var errorMessage: String?
    
    @Published var isAwaitingVerification = false
    @Published var pendingEmail = ""
    
    private let authService: AuthServiceProtocol
    private let keychain = KeychainManager.shared
    private let userCacheKey = "cached_user_profile"
    
    init(authService: AuthServiceProtocol = MockAuthService()) {
        self.authService = authService
        restoreSession()
    }
    
    var isAuthenticated: Bool {
        currentUser != nil
    }
    
    private func restoreSession() {
        guard keychain.read(for: .accessToken) != nil,
              let data = UserDefaults.standard.data(forKey: userCacheKey),
              let savedUser = try? JSONDecoder().decode(UserProfile.self, from: data) else {
            return
        }
        self.currentUser = savedUser
    }
    
    private func persistUserCache() {
        if let user = currentUser, let data = try? JSONEncoder().encode(user) {
            UserDefaults.standard.set(data, forKey: userCacheKey)
        } else {
            UserDefaults.standard.removeObject(forKey: userCacheKey)
        }
    }
    
    func login(email: String, password: String) async {
        guard !email.trimmingCharacters(in: .whitespaces).isEmpty else {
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
            try await authService.login(email: email, password: password)
            pendingEmail = email
            isAwaitingVerification = true
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    func register(fullName: String, email: String, password: String, direction: String) async {
        guard !fullName.trimmingCharacters(in: .whitespaces).isEmpty else {
            errorMessage = "Введите ФИО полностью"
            return
        }
        guard !email.trimmingCharacters(in: .whitespaces).isEmpty else {
            errorMessage = "Введите электронную почту"
            return
        }
        guard !password.isEmpty else {
            errorMessage = "Придумайте пароль"
            return
        }
        isLoading = true
        errorMessage = nil
        do {
            try await authService.register(fullName: fullName, email: email, password: password, direction: direction)
            pendingEmail = email
            isAwaitingVerification = true
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    func verifyCode(_ code: String) async {
        isLoading = true
        errorMessage = nil
        do {
            let user = try await authService.verifyEmailCode(email: pendingEmail, code: code)
            keychain.save("jwt_token_\(user.id.uuidString)", for: .accessToken)
            currentUser = user
            isAwaitingVerification = false
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    func logout() {
        keychain.clearAllTokens()
        currentUser = nil
        isAwaitingVerification = false
        pendingEmail = ""
    }
    
    func deleteAccount() async {
        isLoading = true
        do {
            try await authService.deleteAccount()
            logout()
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}
