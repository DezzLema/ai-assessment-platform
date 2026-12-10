import Foundation
import Combine

@MainActor
final class TestSessionViewModel: ObservableObject {
    @Published var questions: [TestQuestion] = []
    @Published var currentIndex: Int = 0
    @Published var currentAnswerText: String = ""
    @Published var chatLogs: [ChatLogMessage] = []
    
    @Published var remainingSeconds: Int
    @Published var isLoading = false
    @Published var isSendingAnswer = false
    @Published var errorMessage: String?
    @Published var testResult: TestResult?
    
    let subject: Subject
    private let remoteService = RemoteTestSessionService.shared
    private let localDB = LocalDatabaseManager.shared
    private var currentAttemptId: UUID?
    private var attemptStartedAt: Date = Date()
    private var attemptExpiresAt: Date = Date()
    private var timerCancellable: AnyCancellable?
    
    init(subject: Subject) {
        self.subject = subject
        self.remainingSeconds = subject.timeLimitMinutes * 60
    }
    
    var currentQuestion: TestQuestion? {
        guard questions.indices.contains(currentIndex) else { return nil }
        return questions[currentIndex]
    }
    
    var currentQuestionLogs: [ChatLogMessage] {
        guard let qId = currentQuestion?.id else { return [] }
        return chatLogs.filter { $0.questionId == qId }
    }
    
    var answeredCount: Int {
        questions.filter { $0.status == .submitted }.count
    }
    
    /// Тексты вопросов для журнала диалога (ключ — id вопроса банка).
    var questionTitles: [UUID: String] {
        questions.reduce(into: [UUID: String]()) { result, question in
            result[question.id] = question.text
        }
    }
    
    var formattedTime: String {
        let minutes = remainingSeconds / 60
        let seconds = remainingSeconds % 60
        return String(format: "%02d:%02d", minutes, seconds)
    }
    
    func startSession() async {
        isLoading = true
        errorMessage = nil
        let userId = localDB.fetchCurrentUserId()
        
        do {
            if let existingAttempt = localDB.fetchActiveAttempt(subjectId: subject.id, userId: userId) {
                currentAttemptId = existingAttempt.id
                attemptStartedAt = existingAttempt.startedAt
                attemptExpiresAt = existingAttempt.expiresAt
                
                let remaining = Int(existingAttempt.expiresAt.timeIntervalSinceNow)
                if remaining > 0 {
                    remainingSeconds = remaining
                }
                
                // Попытка уже собрана: продолжаем именно её вопросы из снимка,
                // иначе новая выборка/перемешивание подменила бы билет.
                let restored = existingAttempt.questions
                    .sorted { $0.position < $1.position }
                    .map { makeQuestion(from: $0) }
                
                if restored.isEmpty {
                    // Снимок вопросов потерян — собираем билет заново, не трогая попытку.
                    questions = try await remoteService.startTest(subject: subject)
                } else {
                    questions = restored
                }
                
                // Возврат к незавершённой попытке: поднимаем лог диалога из outbox,
                // иначе после перезапуска приложения ответы и комментарии ИИ пропадали.
                chatLogs = localDB.fetchDialogMessages(attemptId: existingAttempt.id)
            } else {
                let loadedQuestions = try await remoteService.startTest(subject: subject)
                attemptStartedAt = Date()
                attemptExpiresAt = attemptStartedAt.addingTimeInterval(TimeInterval(subject.timeLimitMinutes * 60))
                currentAttemptId = localDB.createAttempt(
                    userId: userId,
                    subject: subject,
                    questions: loadedQuestions
                )
                questions = loadedQuestions
                chatLogs = []
            }
            
            syncCurrentAnswerField()
            startTimer()
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    /// Восстановление вопроса попытки из локального снимка (attempt_questions).
    private func makeQuestion(from cached: CachedAttemptQuestionEntity) -> TestQuestion {
        TestQuestion(
            id: cached.questionId,
            subjectId: subject.id,
            number: cached.position,
            text: cached.questionTextSnapshot,
            type: QuestionType(rawValue: cached.questionTypeRaw) ?? .open,
            maxScore: cached.maxScoreSnapshot,
            explanation: nil,
            points: cached.decodedPoints,
            userAnswer: cached.answerText,
            answerFormat: AnswerFormat(rawValue: cached.answerFormatRaw) ?? .text,
            status: AnswerStatus(rawValue: cached.answerStatusRaw) ?? .notAnswered
        )
    }
    
    private func startTimer() {
        timerCancellable = Timer.publish(every: 1, on: .main, in: .common)
            .autoconnect()
            .sink { [weak self] _ in
                guard let self else { return }
                if self.remainingSeconds > 0 {
                    self.remainingSeconds -= 1
                } else {
                    self.timerCancellable?.cancel()
                    Task { await self.finishTest() }
                }
            }
    }
    
    func selectQuestion(at index: Int) {
        guard questions.indices.contains(index) else { return }
        if questions.indices.contains(currentIndex) {
            questions[currentIndex].userAnswer = currentAnswerText
            persistCurrentDraft()
        }
        currentIndex = index
        syncCurrentAnswerField()
        reloadDialogLog()
    }
    
    /// Перечитываем журнал из outbox: он общий источник правды для UI и снимка попытки.
    private func reloadDialogLog() {
        guard let attemptId = currentAttemptId else { return }
        let stored = localDB.fetchDialogMessages(attemptId: attemptId)
        if !stored.isEmpty {
            chatLogs = stored
        }
    }
    
    private func syncCurrentAnswerField() {
        currentAnswerText = currentQuestion?.userAnswer ?? ""
    }
    
    private func persistCurrentDraft() {
        guard let attemptId = currentAttemptId,
              questions.indices.contains(currentIndex) else { return }
        let q = questions[currentIndex]
        let status: AnswerStatus = q.status == .submitted ? .submitted : (q.userAnswer.isEmpty ? .notAnswered : .draft)
        localDB.saveAnswerDraft(
            attemptId: attemptId,
            questionId: q.id,
            text: q.userAnswer,
            status: status,
            format: q.answerFormat
        )
    }
    
    func skipCurrentQuestion() async {
        guard let question = currentQuestion else { return }
        questions[currentIndex].status = .skipped
        questions[currentIndex].userAnswer = currentAnswerText
        
        if let attemptId = currentAttemptId {
            localDB.saveAnswerDraft(
                attemptId: attemptId,
                questionId: question.id,
                text: currentAnswerText,
                status: .skipped,
                format: question.answerFormat
            )
        }
        
        try? await remoteService.skipQuestion(questionId: question.id)
        moveToNextAvailableQuestion()
    }
    
    func submitCurrentAnswer() async {
        let trimmed = currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let question = currentQuestion else { return }
        
        isSendingAnswer = true
        let userId = localDB.fetchCurrentUserId()
        let nextSequence = (chatLogs.map(\.sequence).max() ?? 0) + 1
        
        let userMsg = ChatLogMessage(
            id: UUID(),
            attemptId: currentAttemptId,
            questionId: question.id,
            sequence: nextSequence,
            role: .user,
            messageType: .answer,
            text: trimmed,
            contentFormat: .text,
            timestamp: Date()
        )
        chatLogs.append(userMsg)
        
        questions[currentIndex].userAnswer = trimmed
        questions[currentIndex].status = .submitted
        
        if let attemptId = currentAttemptId {
            localDB.saveAnswerDraft(
                attemptId: attemptId,
                questionId: question.id,
                text: trimmed,
                status: .submitted,
                format: question.answerFormat
            )
            localDB.appendDialogMessage(attemptId: attemptId, userId: userId, message: userMsg)
        }
        
        if let aiResponse = try? await remoteService.submitAnswerWithContext(
            subjectId: subject.id,
            question: question,
            questionId: question.id,
            answer: trimmed
        ) {
            let indexedAiMsg = ChatLogMessage(
                id: aiResponse.id,
                attemptId: currentAttemptId,
                questionId: question.id,
                sequence: (chatLogs.map(\.sequence).max() ?? 0) + 1,
                role: .assistant,
                messageType: .feedback,
                text: aiResponse.text,
                contentFormat: .text,
                timestamp: aiResponse.timestamp
            )
            chatLogs.append(indexedAiMsg)
            if let attemptId = currentAttemptId {
                localDB.appendDialogMessage(attemptId: attemptId, userId: userId, message: indexedAiMsg)
            }
        }
        
        isSendingAnswer = false
    }
    
    func moveToNextAvailableQuestion() {
        if currentIndex + 1 < questions.count {
            selectQuestion(at: currentIndex + 1)
        } else if let firstSkipped = questions.firstIndex(where: { $0.status == .skipped || $0.status == .notAnswered }) {
            selectQuestion(at: firstSkipped)
        }
    }
    
    func finishTest() async {
        timerCancellable?.cancel()
        if questions.indices.contains(currentIndex) {
            questions[currentIndex].userAnswer = currentAnswerText
        }
        isLoading = true
        errorMessage = nil
        
        do {
            let result = try await remoteService.finishAttempt(
                attemptId: currentAttemptId,
                subjectId: subject.id,
                assessmentId: subject.assessmentId,
                attemptNumber: subject.completedAttempts + 1,
                startedAt: attemptStartedAt,
                expiresAt: attemptExpiresAt,
                questions: questions,
                dialogMessages: chatLogs
            )
            if let attemptId = currentAttemptId {
                localDB.markAttemptSynced(attemptId: attemptId)
            }
            testResult = result
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    deinit {
        timerCancellable?.cancel()
    }
}
