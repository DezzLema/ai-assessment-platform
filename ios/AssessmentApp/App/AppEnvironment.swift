import Foundation

enum OrganizationBrand: String, Codable {
    case vtDepartment = "Кафедра ВТ"
    case ritg = "РИТГ"
    
    // Определяем текущий бренд сборки (сейчас фокус на Кафедру ВТ)
    static var current: OrganizationBrand {
        #if RITG
        return .ritg
        #else
        return .vtDepartment
        #endif
    }
    
    var baseURL: URL {
        switch self {
        case .vtDepartment:
            return URL(string: "https://api-vt.example.com")!
        case .ritg:
            return URL(string: "https://api-ritg.example.com")!
        }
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
    
    // Направления подготовки для ВУЗа (или отделы для РИТГ)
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
