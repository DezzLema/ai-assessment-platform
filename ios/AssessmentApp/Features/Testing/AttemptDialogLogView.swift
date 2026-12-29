import Foundation
import SwiftUI

// Журнал диалога попытки: вопрос, ответ студента, комментарий ИИ.
// Тот же вид используется у студента и в карточке попытки у преподавателя.

// Журнал сообщений попытки.
struct DialogLogView: View {
    @EnvironmentObject var themeManager: ThemeManager
    
    let messages: [ChatLogMessage]
    // Тексты вопросов по id, чтобы в журнале был виден сам вопрос.
    var questionTitles: [UUID: String] = [:]
    
    // Заглушка или список сообщений.
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if messages.isEmpty {
                Text("Журнал диалога пуст: для этой попытки ответы ещё не отправлялись.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else {
                ForEach(messages) { log in
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(spacing: 6) {
                            Text(authorTitle(for: log))
                                .font(.caption2.bold())
                                .foregroundStyle(log.role == .user ? themeManager.accentColor : .secondary)
                            Spacer()
                            Text(log.timestamp.formatted(date: .omitted, time: .shortened))
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        
                        if let questionId = log.questionId, let title = questionTitles[questionId] {
                            Text(title)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(3)
                        }
                        
                        Text(log.text)
                            .font(.subheadline)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .brandCardStyle()
                }
            }
        }
    }
    
    // Подпись автора сообщения.
    private func authorTitle(for log: ChatLogMessage) -> String {
        if log.role == .user {
            return "Ваш ответ"
        }
        switch log.messageType {
        case .question:
            return "Вопрос"
        case .system:
            return "Система"
        default:
            return themeManager.currentBrand == .ritg ? "ИИ-эксперт РИТГ" : "Комментарий системы"
        }
    }
}

// Ключевые пункты ответа. Зачёт ставит только сервер.
struct PointReviewListView: View {
    let points: [QuestionPointReview]
    
    // Список пунктов или ничего.
    var body: some View {
        if !points.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text("Ключевые пункты ответа")
                    .font(.caption.bold())
                
                ForEach(points) { point in
                    HStack(alignment: .top, spacing: 8) {
                        Image(systemName: icon(for: point.status))
                            .font(.caption)
                            .foregroundStyle(color(for: point.status))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(point.text)
                                .font(.caption)
                                .fixedSize(horizontal: false, vertical: true)
                            HStack(spacing: 6) {
                                Text(statusTitle(for: point.status))
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(color(for: point.status))
                                Text("вес \(String(format: "%.1f", point.weight))")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            if point.isEvaluated, let evidence = point.evidence, !evidence.isEmpty {
                                Text(evidence)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                        }
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("point-review-\(point.position)")
                }
            }
        }
    }
    
    // Текст статуса.
    private func statusTitle(for status: PointReviewStatus) -> String {
        switch status {
        case .full:
            return "Засчитан полностью"
        case .partial:
            return "Засчитан частично"
        case .none:
            return "Не засчитан"
        case .unknown:
            return "Не оценён"
        }
    }
    
    // Иконка статуса.
    private func icon(for status: PointReviewStatus) -> String {
        switch status {
        case .full:
            return "checkmark.circle.fill"
        case .partial:
            return "circle.lefthalf.filled"
        case .none:
            return "xmark.circle.fill"
        case .unknown:
            return "questionmark.circle"
        }
    }
    
    // Цвет статуса.
    private func color(for status: PointReviewStatus) -> Color {
        switch status {
        case .full:
            return .green
        case .partial:
            return .orange
        case .none:
            return .red
        case .unknown:
            return .gray
        }
    }
}

// Карточка попытки для преподавателя: баллы с сервера, ответы и лог.

struct AdminAttemptDetailView: View {
    @EnvironmentObject var themeManager: ThemeManager
    
    let record: StudentAttemptRecord
    
    @State private var detail: AttemptDetail?
    @State private var isLoading = false
    @State private var errorMessage: String?
    
    private let sessionService = RemoteTestSessionService.shared
    
    // Запись из загруженной попытки или из списка.
    private var displayedRecord: StudentAttemptRecord {
        detail?.record ?? record
    }
    
    // Тексты вопросов для журнала.
    private var questionTitles: [UUID: String] {
        guard let detail else { return [:] }
        return detail.breakdowns.reduce(into: [UUID: String]()) { result, item in
            result[item.id] = item.questionText
        }
    }
    
    // Разбор или пустой список.
    private var breakdowns: [QuestionResultBreakdown] {
        detail?.breakdowns ?? []
    }
    
    // Сводка, ответы и журнал.
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                summaryCard
                
                if let errorMessage {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundStyle(.red)
                }
                
                if isLoading && detail == nil {
                    ProgressView()
                        .frame(maxWidth: .infinity)
                        .padding(.top, 20)
                } else {
                    if !breakdowns.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("Ответы и баллы")
                                .font(.headline)
                            
                            ForEach(breakdowns) { item in
                                VStack(alignment: .leading, spacing: 6) {
                                    HStack {
                                        Text("Вопрос №\(item.position)")
                                            .font(.subheadline.bold())
                                        Spacer()
                                        Text(scoreText(for: item))
                                            .font(.caption.bold())
                                            .foregroundStyle(themeManager.accentColor)
                                    }
                                    
                                    Text(item.questionText)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                    
                                    if item.userAnswer.isEmpty {
                                        Text("Ответ не дан")
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    } else {
                                        Text(item.userAnswer)
                                            .font(.subheadline)
                                    }
                                    
                                    if let feedback = item.feedback, !feedback.isEmpty {
                                        Text(feedback)
                                            .font(.caption)
                                            .foregroundStyle(themeManager.accentColor)
                                    }
                                    
                                    if !item.pointReviews.isEmpty {
                                        PointReviewListView(points: item.pointReviews)
                                            .padding(.top, 4)
                                    }
                                }
                                .padding(12)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .brandCardStyle()
                            }
                        }
                    }
                    
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Журнал диалога")
                            .font(.headline)
                        DialogLogView(
                            messages: detail?.messages ?? [],
                            questionTitles: questionTitles
                        )
                    }
                }
            }
            .padding()
        }
        .background(themeManager.backgroundColor)
        .navigationTitle("Попытка №\(record.attemptNumber)")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await load()
        }
        .refreshable {
            await load()
        }
    }
    
    // Сводная карточка попытки.
    private var summaryCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(displayedRecord.studentName)
                .font(.headline)
            
            Text("\(displayedRecord.subjectTitle) • Попытка №\(displayedRecord.attemptNumber)")
                .font(.caption)
                .foregroundStyle(.secondary)
            
            HStack(spacing: 16) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Результат")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    Text(percentText)
                        .font(.title3.bold())
                        .foregroundStyle(themeManager.accentColor)
                }
                
                if let grade = displayedRecord.gradeCode, !grade.isEmpty {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(themeManager.currentBrand == .ritg ? "Грейд" : "Оценка")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                        Text(grade)
                            .font(.title3.bold())
                    }
                }
                
                if let earned = displayedRecord.earnedPoints, let max = displayedRecord.maxPoints,
                   NSDecimalNumber(decimal: max).doubleValue > 0 {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Баллы")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                        Text("\(formatDecimal(earned)) / \(formatDecimal(max))")
                            .font(.subheadline.bold())
                    }
                }
            }
            
            if displayedRecord.needsReview {
                Label("Требует проверки преподавателем", systemImage: "exclamationmark.triangle.fill")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.orange)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .brandCardStyle()
    }
    
    // Процент или пометка об ожидании.
    private var percentText: String {
        guard let score = displayedRecord.score else {
            return "Ожидает проверки"
        }
        return "\(score)%"
    }
    
    // Балл по вопросу.
    private func scoreText(for item: QuestionResultBreakdown) -> String {
        guard let earned = item.earnedScore else {
            return "не проверено / \(String(format: "%.1f", item.maxScore)) б."
        }
        return String(format: "%.1f / %.1f б.", earned, item.maxScore)
    }
    
    // Балл с одним знаком после запятой.
    private func formatDecimal(_ value: Decimal) -> String {
        String(format: "%.1f", NSDecimalNumber(decimal: value).doubleValue)
    }
    
    // Загружает карточку с сервера.
    private func load() async {
        isLoading = true
        errorMessage = nil
        do {
            detail = try await sessionService.fetchAttemptDetail(attemptId: record.id)
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}
