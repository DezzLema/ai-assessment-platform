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
    
    /// Банк предмета приходит из `/bootstrap` (только активные вопросы), прямым
    /// запросом `GET /api/mobile/subjects/{id}/questions` или из кэша. Сервер
    /// выбирает N вопросов только в серверном сценарии попытки; пока клиент
    /// отправляет офлайн-снимок, `questions_count` и `shuffle_questions`
    /// применяются здесь (docs/exam-flow.md §3).
    func startTest(subject: Subject) async throws -> [TestQuestion] {
        var bank = subjectService.cachedQuestions(for: subject.id) ?? []
        
        if bank.isEmpty {
            bank = (try? await subjectService.fetchSubjectQuestions(for: subject.id)) ?? []
        }
        
        if bank.isEmpty {
            _ = try? await subjectService.fetchSubjects()
            bank = subjectService.cachedQuestions(for: subject.id) ?? []
        }
        
        guard !bank.isEmpty else {
            throw APIError.serverError(
                statusCode: 422,
                code: "no_questions",
                message: "Для этой дисциплины ещё нет вопросов. Обратитесь к преподавателю."
            )
        }
        
        var selected = bank
        if subject.shuffleQuestions {
            selected.shuffle()
        }
        
        let requested = subject.totalQuestions > 0 ? subject.totalQuestions : bank.count
        selected = Array(selected.prefix(min(requested, selected.count)))
        
        // Позиции в попытке всегда 1…N: по ним считается прогресс и строится навигация.
        return selected.enumerated().map { idx, question in
            TestQuestion(
                id: question.id,
                subjectId: question.subjectId ?? subject.id,
                number: idx + 1,
                text: question.text,
                type: question.type,
                maxScore: question.maxScore,
                explanation: question.explanation,
                points: question.points,
                userAnswer: "",
                answerFormat: .text,
                status: .notAnswered
            )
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
        
        // Клиент не считает итоговую оценку (docs/exam-flow.md §1, §5.2):
        // в снимок уходит только фактическая сумма максимумов и ответы,
        // earned_points / percent / grade_code выставляет сервер.
        let maxPoints = questions.reduce(0.0) { acc, q in
            acc + NSDecimalNumber(decimal: q.maxScore).doubleValue
        }
        let answeredCount = questions.filter { $0.status == .submitted }.count
        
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
            earnedPoints: nil,
            maxPoints: maxPoints,
            percent: nil,
            gradeCode: nil,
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
        let breakdowns = mapBreakdowns(serverAttempt.attemptQuestions)
        
        let summaryText: String
        if let explicitSummary = serverAttempt.result?.summaryFeedback, !explicitSummary.isEmpty {
            summaryText = explicitSummary
        } else if serverAttempt.percent != nil {
            summaryText = "Отвечено на \(answeredCount) из \(questions.count) вопросов. Итог рассчитан на сервере."
        } else {
            summaryText = "Попытка отправлена на сервер. Оценка появится после проверки преподавателем."
        }
        
        return TestResult(
            id: UUID(uuidString: serverAttempt.id) ?? finalAttemptId,
            percent: serverAttempt.percent,
            earnedPoints: serverAttempt.earnedPoints,
            maxPoints: serverAttempt.maxPoints ?? maxPoints,
            gradeCode: serverAttempt.gradeCode,
            needsReview: serverAttempt.needsReview ?? false,
            aiFeedback: summaryText,
            completedAt: MobileDateParser.parse(serverAttempt.finishedAt) ?? now,
            breakdowns: breakdowns,
            messages: dialogMessages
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
    
    // MARK: - Карточка попытки с логом диалога (GET /api/mobile/attempts/{id})
    
    /// Преподаватель/админ открывает попытку и видит ответы, баллы и лог диалога,
    /// сохранённые сервером (включая снимок, присланный iOS).
    func fetchAttemptDetail(attemptId: UUID) async throws -> AttemptDetail {
        let response: APIEnvelope<AttemptDto> = try await api.request(
            endpoint: "/api/mobile/attempts/\(attemptId.uuidString.lowercased())",
            method: .get,
            requiresAuth: true
        )
        let attempt = response.data
        let messages = (attempt.messages ?? [])
            .sorted { $0.sequence < $1.sequence }
            .map { $0.toChatLogMessage(attemptId: attemptId) }
        
        return AttemptDetail(
            record: attempt.toStudentAttemptRecord(),
            breakdowns: mapBreakdowns(attempt.attemptQuestions),
            messages: messages
        )
    }
    
    private func mapBreakdowns(_ snapshots: [AttemptQuestionSnapshotDto]) -> [QuestionResultBreakdown] {
        snapshots.map { qSnap in
            QuestionResultBreakdown(
                id: UUID(uuidString: qSnap.questionId) ?? UUID(),
                position: qSnap.position,
                questionText: qSnap.text,
                userAnswer: qSnap.answer,
                earnedScore: qSnap.score,
                maxScore: qSnap.maxScore,
                feedback: qSnap.feedback
            )
        }
    }
}
