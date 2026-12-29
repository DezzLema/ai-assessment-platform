import SwiftUI
import Combine

// Маршруты студенческого раздела: предмет, список тестов, экран теста.
enum DashboardRoute: Hashable {
    case tests(subjectID: UUID)
    case test(subjectID: UUID, assessmentID: UUID?)
}

// Хранит стек навигации, чтобы он переживал пересоздание экранов.
final class DashboardRouter: ObservableObject {
    @Published var path: [DashboardRoute] = []

    // Открывает список тестов предмета.
    func openTests(for subjectID: UUID) {
        path = [.tests(subjectID: subjectID)]
    }
}
