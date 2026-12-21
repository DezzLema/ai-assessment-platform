import SwiftUI
import Combine

/// Маршруты студенческого раздела: предмет → список тестов → экран теста.
///
/// Навигация вынесена в отдельный объект, а не в `NavigationLink(destination:)`,
/// чтобы стек не терялся при пересоздании представлений (например, при смене
/// ориентации или перечитывании списка дисциплин).
enum DashboardRoute: Hashable {
    case tests(subjectID: UUID)
    case test(subjectID: UUID, assessmentID: UUID?)
}

final class DashboardRouter: ObservableObject {
    @Published var path: [DashboardRoute] = []

    func openTests(for subjectID: UUID) {
        path = [.tests(subjectID: subjectID)]
    }
}
