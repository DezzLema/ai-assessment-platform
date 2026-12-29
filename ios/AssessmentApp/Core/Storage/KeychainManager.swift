import Foundation
import Security

// Токены авторизации в Keychain.
final class KeychainManager {
    static let shared = KeychainManager()
    private init() {}
    
    private let serviceName = Bundle.main.bundleIdentifier ?? "ru.vt.AssessmentApp"
    
    // Ключи, под которыми хранятся токены.
    enum Key: String {
        case accessToken = "auth_access_token"
        case refreshToken = "auth_refresh_token"
    }
    
    // Сохраняет значение, перезаписывая старое.
    func save(_ value: String, for key: Key) {
        guard let data = value.data(using: .utf8) else { return }
        delete(for: key)
        
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: serviceName,
            kSecAttrAccount as String: key.rawValue,
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlock
        ]
        
        SecItemAdd(query as CFDictionary, nil)
    }
    
    // Читает значение, при ошибке возвращает nil.
    func read(for key: Key) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: serviceName,
            kSecAttrAccount as String: key.rawValue,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        
        guard status == errSecSuccess,
              let data = item as? Data,
              let value = String(data: data, encoding: .utf8) else {
            return nil
        }
        
        return value
    }
    
    // Удаляет значение по ключу.
    func delete(for key: Key) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: serviceName,
            kSecAttrAccount as String: key.rawValue
        ]
        
        SecItemDelete(query as CFDictionary)
    }
    
    // Удаляет оба токена при выходе из аккаунта.
    func clearAllTokens() {
        delete(for: .accessToken)
        delete(for: .refreshToken)
    }
}
