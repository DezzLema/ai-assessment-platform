import SwiftUI

/// Список тестов дисциплины — промежуточный шаг между списком дисциплин и
/// экраном конкретного теста (аналог Android `SubjectTestsScreen`).
struct SubjectTestsView: View {
    @EnvironmentObject var themeManager: ThemeManager
    let subject: Subject

    /// Опубликованные тесты предмета. Если сервер не прислал расширенный
    /// контракт (`assessments` пуст), показываем единственный legacy-тест.
    private var publishedTests: [Assessment] {
        subject.assessments.filter { $0.status == .published }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Тесты")
                    .font(.title3.bold())
                    .padding(.bottom, 2)

                if !publishedTests.isEmpty {
                    ForEach(publishedTests) { assessment in
                        NavigationLink(value: DashboardRoute.test(
                            subjectID: subject.id,
                            assessmentID: assessment.id
                        )) {
                            testCard(
                                title: assessment.name,
                                questions: assessment.questionsCount,
                                minutes: assessment.durationMinutes,
                                score: assessment.bestScore,
                                deadline: assessment.availableUntil
                            )
                        }
                        .buttonStyle(.plain)
                    }
                } else if subject.assessments.isEmpty {
                    // Legacy-контракт: один тест, параметры берём у предмета.
                    NavigationLink(value: DashboardRoute.test(
                        subjectID: subject.id,
                        assessmentID: nil
                    )) {
                        testCard(
                            title: "Итоговый тест",
                            questions: subject.totalQuestions,
                            minutes: subject.timeLimitMinutes,
                            score: subject.bestScore,
                            deadline: subject.deadline
                        )
                    }
                    .buttonStyle(.plain)
                } else {
                    Text("В этом предмете пока нет тестов")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .padding(.top, 8)
                }
            }
            .padding()
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(themeManager.backgroundColor)
        .navigationTitle(subject.title)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func testCard(
        title: String,
        questions: Int,
        minutes: Int,
        score: Int?,
        deadline: Date?
    ) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center, spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 8)
                        .fill(themeManager.softAccentTint)
                        .frame(width: 36, height: 36)
                    Image(systemName: "list.bullet.clipboard")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(themeManager.accentColor)
                }

                Text(title)
                    .font(.headline)
                    .multilineTextAlignment(.leading)

                Spacer()

                if let score {
                    Text("\(score)%")
                        .font(.caption.bold())
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(themeManager.softAccentTint)
                        .foregroundStyle(themeManager.accentColor)
                        .clipShape(Capsule())
                } else {
                    Text("Открыто")
                        .font(.caption.weight(.medium))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color(.systemGray5))
                        .foregroundStyle(.secondary)
                        .clipShape(Capsule())
                }
            }

            HStack(spacing: 8) {
                Label("\(questions) вопр.", systemImage: "questionmark.circle")
                Text("•")
                Label("\(minutes) мин", systemImage: "clock")
                Spacer()
                if let deadline {
                    Text("до \(deadline.formatted(date: .numeric, time: .omitted))")
                        .foregroundStyle(.secondary)
                }
            }
            .font(.caption2.weight(.medium))
            .foregroundStyle(.secondary)
        }
        .padding(16)
        .brandCardStyle()
    }
}
