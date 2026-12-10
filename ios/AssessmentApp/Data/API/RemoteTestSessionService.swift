import Foundation
import SwiftData

private struct AiEvaluateAnswerRequestDto: Encodable {
    let subjectId: String
    let questionId: String
    let questionText: String
    let answerText: String
    let maxScore: Double
    let points: [QuestionPointDto]

    enum CodingKeys: String, CodingKey {
        case subjectId = "subject_id"
        case questionId = "question_id"
        case questionText = "question_text"
        case answerText = "answer_text"
        case maxScore = "max_score"
        case points
    }
}

private struct AiEvaluateAnswerResponseDto: Decodable {
    let earnedScore: Double?
    let feedback: String?
    let isAccepted: Bool?
}

final class RemoteTestSessionService: TestSessionServiceProtocol {
    static let shared = RemoteTestSessionService()
    private let api = APIClient.shared
    private let subjectService = RemoteSubjectService.shared
    private let localDB = LocalDatabaseManager.shared
    
    // MARK: - Загрузка вопросов для старта попытки
    
    func startTest(subjectId: UUID) async throws -> [TestQuestion] {
        // Если вопросы уже загружены в bootstrap — берём их, иначе обновляем bootstrap
        if let cached = subjectService.cachedQuestions(for: subjectId), !cached.isEmpty {
            return cached
        }
        
        _ = try await subjectService.fetchSubjects()
        if let refreshed = subjectService.cachedQuestions(for: subjectId), !refreshed.isEmpty {
            return refreshed
        }
        
        // Запасной прямой запрос вопросов дисциплины.
        // В /api/mobile нет отдельного «студенческого» списка вопросов: банк приходит
        // в /bootstrap, а прямой доступ реализован только для менеджеров.
        let response: APIEnvelope<[QuestionDto]> = try await api.request(
            endpoint: "/api/mobile/admin/subjects/\(subjectId.uuidString.lowercased())/questions",
            method: .get,
            requiresAuth: true
        )
        return response.data.enumerated().map { idx, dto in
            dto.toDomain(number: idx + 1)
        }
    }
    
    // MARK: - Проверка ответа через ИИ в ходе диалога
    
    func submitAnswer(questionId: UUID, answer: String) async throws -> ChatLogMessage {
        return try await submitAnswerWithContext(
            subjectId: nil,
            question: nil,
            questionId: questionId,
            answer: answer
        )
    }
    
    func submitAnswerWithContext(
        subjectId: UUID?,
        question: TestQuestion?,
        questionId: UUID,
        answer: String
    ) async throws -> ChatLogMessage {
        let pointsDto = (question?.points ?? []).map { pt in
            QuestionPointDto(
                id: pt.id.uuidString.lowercased(),
                position: pt.position,
                text: pt.text,
                quote: pt.quote,
                weight: NSDecimalNumber(decimal: pt.weight).doubleValue
            )
        }
        
        let payload = AiEvaluateAnswerRequestDto(
            subjectId: subjectId?.uuidString.lowercased() ?? "",
            questionId: questionId.uuidString.lowercased(),
            questionText: question?.text ?? "",
            answerText: answer,
            maxScore: NSDecimalNumber(decimal: question?.maxScore ?? 1.0).doubleValue,
            points: pointsDto
        )
        
        do {
            let response: APIEnvelope<AiEvaluateAnswerResponseDto> = try await api.request(
                endpoint: "/api/mobile/ai/evaluate-answer",
                method: .post,
                body: payload,
                requiresAuth: true
            )
            
            let feedbackText = response.data.feedback?.trimmingCharacters(in: .whitespacesAndNewlines)
            return ChatLogMessage(
                id: UUID(),
                attemptId: nil,
                questionId: questionId,
                sequence: 0,
                role: .assistant,
                messageType: .feedback,
                text: (feedbackText?.isEmpty == false)
                    ? feedbackText!
                    : "Ответ принят и сохранён в протокол попытки.",
                contentFormat: .text,
                timestamp: Date()
            )
        } catch {
            // Если endpoint промежуточной оценки недоступен или нет сети — фиксируем ответ локально,
            // итоговую проверку сервер выполнит при отправке POST /api/mobile/attempts
            return ChatLogMessage(
                id: UUID(),
                attemptId: nil,
                questionId: questionId,
                sequence: 0,
                role: .assistant,
                messageType: .feedback,
                text: "Ответ сохранён в попытку. Итоговая оценка ИИ будет сформирована при завершении.",
                contentFormat: .text,
                timestamp: Date()
            )
        }
    }
    
    func skipQuestion(questionId: UUID) async throws {
        // Пропуск сохраняется локально в SwiftData и уходит в снимке при завершении попытки
    }
    
    // MARK: - Завершение попытки и отправка в POST /api/mobile/attempts
    
    func finishTest(subjectId: UUID, answers: [TestQuestion]) async throws -> TestResult {
        return try await finishAttempt(
            attemptId: nil,
            subjectId: subjectId,
            assessmentId: nil,
            attemptNumber: 1,
            startedAt: Date().addingTimeInterval(-60),
            expiresAt: Date(),
            questions: answers,
            dialogMessages: []
        )
    }
    
    func finishAttempt(
        attemptId: UUID?,
        subjectId: UUID,
        assessmentId: UUID?,
        attemptNumber: Int = 1,
        startedAt: Date,
        expiresAt: Date,
        questions: [TestQuestion],
        dialogMessages: [ChatLogMessage]
    ) async throws -> TestResult {
        let now = Date()
        let finalAttemptId = attemptId ?? UUID()
        let duration = max(1, Int(now.timeIntervalSince(startedAt)))
        
        let maxPoints = questions.reduce(0.0) { acc, q in
            acc + NSDecimalNumber(decimal: q.maxScore).doubleValue
        }
        let answeredCount = questions.filter { $0.status == .submitted }.count
        let localEstimatedPoints = questions.reduce(0.0) { acc, q in
            acc + (q.status == .submitted ? NSDecimalNumber(decimal: q.maxScore).doubleValue : 0.0)
        }
        let localPercent = maxPoints > 0 ? (localEstimatedPoints / maxPoints) * 100.0 : 0.0
        
        let questionSnapshots = questions.map { q in
            AttemptQuestionSnapshotDto(
                questionId: q.id.uuidString.lowercased(),
                position: q.number,
                text: q.text,
                maxScore: NSDecimalNumber(decimal: q.maxScore).doubleValue,
                answer: q.userAnswer,
                answerStatus: q.status.rawValue,
                score: nil,
                feedback: nil,
                points: q.points.map { pt in
                    QuestionPointDto(
                        id: pt.id.uuidString.lowercased(),
                        position: pt.position,
                        text: pt.text,
                        quote: pt.quote,
                        weight: NSDecimalNumber(decimal: pt.weight).doubleValue
                    )
                }
            )
        }
        
        let messageDtos = dialogMessages.enumerated().map { idx, msg in
            AttemptMessageRequestDto(
                id: msg.id.uuidString.lowercased(),
                sequence: msg.sequence > 0 ? msg.sequence : (idx + 1),
                role: msg.role.rawValue,
                messageType: msg.messageType.rawValue,
                questionId: msg.questionId?.uuidString.lowercased(),
                content: msg.text,
                contentFormat: msg.contentFormat.rawValue,
                metadata: nil,
                createdAt: MobileDateParser.format(msg.timestamp)
            )
        }
        
        let payload = SubmitAttemptRequestDto(
            id: finalAttemptId.uuidString.lowercased(),
            subjectId: subjectId.uuidString.lowercased(),
            assessmentId: assessmentId?.uuidString.lowercased(),
            attemptNumber: max(1, attemptNumber),
            status: AttemptStatus.submitted.rawValue,
            startedAt: MobileDateParser.format(startedAt),
            expiresAt: MobileDateParser.format(expiresAt),
            submittedAt: MobileDateParser.format(now),
            finishedAt: MobileDateParser.format(now),
            durationSeconds: duration,
            earnedPoints: localEstimatedPoints,
            maxPoints: maxPoints,
            percent: localPercent,
            gradeCode: computeLocalGradeCode(percent: localPercent),
            needsReview: false,
            result: AttemptResultSnapshotDto(
                questions: questionSnapshots,
                summaryFeedback: nil
            ),
            messages: messageDtos
        )
        
        let response: APIEnvelope<AttemptDto> = try await api.request(
            endpoint: "/api/mobile/attempts",
            method: .post,
            body: payload,
            requiresAuth: true
        )
        
        let serverAttempt = response.data
        let finalScore = Int((serverAttempt.percent ?? localPercent).rounded())
        let breakdowns: [QuestionResultBreakdown] = (serverAttempt.result?.questions ?? []).map { qSnap in
            QuestionResultBreakdown(
                id: UUID(uuidString: qSnap.questionId) ?? UUID(),
                position: qSnap.position,
                questionText: qSnap.text,
                userAnswer: qSnap.answer,
                earnedScore: qSnap.score ?? 0,
                maxScore: qSnap.maxScore,
                feedback: qSnap.feedback
            )
        }
        
        let summaryText = serverAttempt.result?.summaryFeedback
            ?? "Отвечено на \(answeredCount) из \(questions.count) вопросов. Результат зафиксирован на сервере."
        
        return TestResult(
            id: UUID(uuidString: serverAttempt.id) ?? finalAttemptId,
            score: finalScore,
            maxScore: 100,
            earnedPoints: serverAttempt.earnedPoints ?? localEstimatedPoints,
            maxPoints: serverAttempt.maxPoints ?? maxPoints,
            gradeCode: serverAttempt.gradeCode ?? computeLocalGradeCode(percent: Double(finalScore)),
            needsReview: serverAttempt.needsReview ?? false,
            aiFeedback: summaryText,
            completedAt: MobileDateParser.parse(serverAttempt.finishedAt) ?? now,
            breakdowns: breakdowns
        )
    }
    
    // MARK: - История попыток пользователя (GET /api/mobile/attempts)
    
    func fetchUserAttempts(subjectId: UUID? = nil) async throws -> [StudentAttemptRecord] {
        var query: [URLQueryItem]? = nil
        if let subjectId {
            query = [URLQueryItem(name: "subject_id", value: subjectId.uuidString.lowercased())]
        }
        
        let response: APIEnvelope<[AttemptDto]> = try await api.request(
            endpoint: "/api/mobile/attempts",
            method: .get,
            queryItems: query,
            requiresAuth: true
        )
        return response.data.map { $0.toStudentAttemptRecord() }
    }
    
    private func computeLocalGradeCode(percent: Double) -> String {
        if OrganizationBrand.current == .ritg {
            if percent >= 90 { return "A" }
            if percent >= 75 { return "B" }
            if percent >= 60 { return "C" }
            return "D"
        } else {
            if percent >= 85 { return "5" }
            if percent >= 70 { return "4" }
            if percent >= 55 { return "3" }
            return "2"
        }
    }
}
