import SwiftUI

// История попыток студента.
struct AttemptsHistoryView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @State private var attempts: [StudentAttemptRecord] = []
    @State private var isLoading = false
    @State private var errorMessage: String?
    
    private let sessionService = RemoteTestSessionService.shared
    
    // Средний балл только по оценённым попыткам.
    var averageScore: Int? {
        let scored = attempts.compactMap { $0.score }
        guard !scored.isEmpty else { return nil }
        return scored.reduce(0, +) / scored.count
    }
    
    // Сводка и список попыток.
    var body: some View {
        Group {
                if isLoading && attempts.isEmpty {
                    ProgressView("Загрузка статистики...")
                } else if attempts.isEmpty {
                    VStack(spacing: 12) {
                        Image(systemName: "chart.bar.doc.horizontal")
                            .font(.system(size: 44))
                            .foregroundStyle(.secondary)
                        Text("Попыток пока нет")
                            .font(.headline)
                        Text("Пройдите тестирование по любой доступной дисциплине, и здесь появится подробная статистика.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 32)
                    }
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 16) {
                            // Сводка по попыткам.
                            HStack(spacing: 12) {
                                StatSummaryBox(
                                    title: "Всего попыток",
                                    value: "\(attempts.count)",
                                    icon: "checkmark.circle.fill"
                                )
                                StatSummaryBox(
                                    title: "Средний балл",
                                    value: averageScore.map { "\($0)%" } ?? "—",
                                    icon: "chart.line.uptrend.xyaxis"
                                )
                            }
                            
                            if let errorMessage {
                                Text(errorMessage)
                                    .font(.caption)
                                    .foregroundStyle(.red)
                            }
                            
                            ForEach(attempts) { record in
                                AttemptHistoryCard(record: record)
                            }
                        }
                        .padding()
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(themeManager.backgroundColor)
            .navigationTitle("Мои результаты")
            .refreshable {
                await loadAttempts()
            }
            .task {
                await loadAttempts()
            }
    }
    
    // Загружает историю попыток.
    private func loadAttempts() async {
        isLoading = true
        errorMessage = nil
        do {
            attempts = try await sessionService.fetchUserAttempts()
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}

// Плитка со сводкой.
private struct StatSummaryBox: View {
    @EnvironmentObject var themeManager: ThemeManager
    let title: String
    let value: String
    let icon: String
    
    // Заголовок, значение и иконка.
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .foregroundStyle(themeManager.accentColor)
                Text(title)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Text(value)
                .font(.title2.bold())
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .brandCardStyle()
    }
}

// Карточка одной попытки.
private struct AttemptHistoryCard: View {
    @EnvironmentObject var themeManager: ThemeManager
    let record: StudentAttemptRecord
    
    // Предмет, балл, оценка и краткий итог.
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(record.subjectTitle)
                        .font(.headline)
                    Text("Попытка №\(record.attemptNumber) • \(record.completedAt.formatted(date: .abbreviated, time: .shortened))")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                
                Spacer()
                
                VStack(alignment: .trailing, spacing: 4) {
                    if let score = record.score {
                        Text("\(score)%")
                            .font(.headline.bold())
                            .foregroundStyle(themeManager.accentColor)
                    } else {
                        Text("Ожидает проверки")
                            .font(.caption2.bold())
                            .foregroundStyle(.orange)
                    }
                    
                    if let grade = record.gradeCode, !grade.isEmpty {
                        Text(OrganizationBrand.current == .ritg ? "Грейд: \(grade)" : "Оценка: \(grade)")
                            .font(.caption2.bold())
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(themeManager.softAccentTint)
                            .foregroundStyle(themeManager.accentColor)
                            .clipShape(Capsule())
                    }
                }
            }
            
            if record.needsReview {
                HStack(spacing: 6) {
                    Image(systemName: "exclamationmark.triangle.fill")
                    Text("Требует проверки преподавателем")
                }
                .font(.caption.weight(.medium))
                .foregroundStyle(.orange)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(Color.orange.opacity(0.12))
                .clipShape(RoundedRectangle(cornerRadius: 6))
            }
            
            Text(record.dialogSummary)
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .padding(14)
        .brandCardStyle()
    }
}
