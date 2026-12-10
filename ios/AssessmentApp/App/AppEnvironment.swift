import Foundation

enum OrganizationBrand: String, Codable {
    case vtDepartment = "Кафедра ВТ"
    case ritg = "РИТГ"
    
    static var current: OrganizationBrand {
        #if RITG
        return .ritg
        #else
        return .vtDepartment
        #endif
    }
    
    /// Базовый URL сервера (без /api/mobile). Читается из Info.plist (API_BASE_URL) с разделением Debug/Release.
    var baseURL: URL {
        if let override = UserDefaults.standard.string(forKey: "override_api_base_url"),
           !override.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
           let url = URL(string: override.trimmingCharacters(in: .whitespacesAndNewlines)) {
            return url
        }
        
        if let plistValue = Bundle.main.object(forInfoDictionaryKey: "API_BASE_URL") as? String {
            let trimmed = plistValue.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty, !trimmed.hasPrefix("$("), let url = URL(string: trimmed) {
                return url
            }
        }
        
        #if DEBUG
        return URL(string: "http://127.0.0.1:8000")!
        #else
        switch self {
        case .vtDepartment:
            return URL(string: "https://vt.ai-assessment.ru")!
        case .ritg:
            return URL(string: "https://ritg.ai-assessment.ru")!
        }
        #endif
    }
    
    var userRoleTitle: String {
        switch self {
        case .vtDepartment: return "Студент"
        case .ritg: return "Сотрудник"
        }
    }
    
    var assessmentTitle: String {
        switch self {
        case .vtDepartment: return "Зачет / Экзамен"
        case .ritg: return "Аттестация"
        }
    }
    
    var availableDirections: [String] {
        switch self {
        case .vtDepartment:
            return [
                "09.03.01 Информатика и вычислительная техника",
                "09.03.04 Программная инженерия",
                "09.04.01 Информатика и вычислительная техника (Магистратура)"
            ]
        case .ritg:
            return ["Разработка", "Тестирование (QA)", "Аналитика", "DevOps"]
        }
    }
}
