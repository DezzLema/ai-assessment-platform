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
            var loadedQuestions = try await remoteService.startTest(subjectId: subject.id)
            
            if let existingAttempt = localDB.fetchActiveAttempt(subjectId: subject.id, userId: userId) {
                currentAttemptId = existingAttempt.id
                attemptStartedAt = existingAttempt.startedAt
                attemptExpiresAt = existingAttempt.expiresAt
                
                let remaining = Int(existingAttempt.expiresAt.timeIntervalSinceNow)
                if remaining > 0 {
                    remainingSeconds = remaining
                }
                
                for idx in loadedQuestions.indices {
                    if let cachedQ = existingAttempt.questions.first(where: { $0.questionId == loadedQuestions[idx].id }) {
                        loadedQuestions[idx].userAnswer = cachedQ.answerText
                        loadedQuestions[idx].status = AnswerStatus(rawValue: cachedQ.answerStatusRaw) ?? .notAnswered
                    }
                }
            } else {
                attemptStartedAt = Date()
                attemptExpiresAt = attemptStartedAt.addingTimeInterval(TimeInterval(subject.timeLimitMinutes * 60))
                currentAttemptId = localDB.createAttempt(
                    userId: userId,
                    subject: subject,
                    questions: loadedQuestions
                )
            }
            
            questions = loadedQuestions
            syncCurrentAnswerField()
            startTimer()
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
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
        let nextSequence = chatLogs.count + 1
        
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
                sequence: chatLogs.count + 1,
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
