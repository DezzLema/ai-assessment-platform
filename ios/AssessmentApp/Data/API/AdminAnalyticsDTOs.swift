import Foundation

// MARK: - Статистика для экрана «Результаты» (/api/mobile/admin/stats)

struct AdminStatsDto: Decodable {
    let totals: AdminStatsTotalsDto
    let subjects: [AdminSubjectStatsDto]
    let directions: [AdminDirectionStatsDto]
    let students: [AdminStudentStatsDto]
}

struct AdminStatsTotalsDto: Decodable {
    let attempts: Int
    let students: Int
    let averagePercent: Double
    let gradeDistribution: [String: Int]
    let needsReview: Int

    var gradeCount: (Int) -> Int {
        { grade in self.gradeDistribution[String(grade)] ?? 0 }
    }
}

struct AdminSubjectStatsDto: Decodable, Identifiable {
    let id: String?
    let title: String
    let attempts: Int
    let averagePercent: Double
    let students: Int
}

struct AdminDirectionStatsDto: Decodable, Identifiable {
    let id: String?
    let title: String
    let attempts: Int
    let students: Int
    let averagePercent: Double
}

struct AdminStudentStatsDto: Decodable, Identifiable {
    let id: String?
    let fullName: String
    let attempts: Int
    let averagePercent: Double
    let bestPercent: Double
    let lastAttemptAt: String?
}

/// Фильтры одновременно применяются к списку попыток и к статистике.
/// Идентификаторы передаются на сервер внешними UUID, даты — в формате
/// `yyyy-MM-dd`, который принимает правило `date` Laravel.
struct AdminResultsFilter: Equatable {
    var subjectId: UUID?
    var directionId: UUID?
    var studentId: UUID?
    var from: Date?
    var to: Date?
    var assessmentId: UUID? = nil

    var isEmpty: Bool {
        subjectId == nil && assessmentId == nil && directionId == nil && studentId == nil
            && from == nil && to == nil
    }

    var queryItems: [URLQueryItem] {
        var items: [URLQueryItem] = []
        if let subjectId {
            items.append(URLQueryItem(name: "subject_id", value: subjectId.uuidString.lowercased()))
        }
        if let assessmentId {
            items.append(URLQueryItem(name: "assessment_id", value: assessmentId.uuidString.lowercased()))
        }
        if let directionId {
            items.append(URLQueryItem(name: "direction_id", value: directionId.uuidString.lowercased()))
        }
        if let studentId {
            items.append(URLQueryItem(name: "student_id", value: studentId.uuidString.lowercased()))
        }
        if let from {
            items.append(URLQueryItem(name: "from", value: Self.dayString(from)))
        }
        if let to {
            items.append(URLQueryItem(name: "to", value: Self.dayString(to)))
        }
        return items
    }

    private static func dayString(_ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = .current
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: date)
    }
}
