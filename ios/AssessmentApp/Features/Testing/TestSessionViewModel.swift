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
    @Published var isFinishing = false
    @Published var isFinished = false
    @Published var isChecking = false
    @Published var errorMessage: String?
    @Published var testResult: TestResult?

    let subject: Subject
    private let remoteService = RemoteTestSessionService.shared
    private let localDB = LocalDatabaseManager.shared
    private var currentAttemptId: UUID?
    private var timerCancellable: AnyCancellable?
    private var draftSaveTask: Task<Void, Never>?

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
        questions.filter { $0.status == .draft || $0.status == .submitted }.count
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

    // MARK: - Старт, восстановление и таймер

    func startSession() async {
        isLoading = true
        errorMessage = nil

        do {
            let session = try await remoteService.startTest(subject: subject)
            currentAttemptId = session.attemptId
            questions = session.questions
            currentIndex = 0

            if let attempt = localDB.fetchAttempt(withId: session.attemptId) {
                remainingSeconds = max(0, Int(attempt.expiresAt.timeIntervalSinceNow))
            } else if let expiresAt = session.expiresAt {
                remainingSeconds = max(0, Int(expiresAt.timeIntervalSinceNow))
            } else {
                remainingSeconds = 0
            }

            chatLogs = localDB.fetchDialogMessages(attemptId: session.attemptId)
            syncCurrentAnswerField()
            markQuestionViewed(at: currentIndex)
            startTimer()
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false

        if !questions.isEmpty, remainingSeconds <= 0 {
            await finishTest()
        }
    }

    private func startTimer() {
        timerCancellable?.cancel()
        timerCancellable = Timer.publish(every: 1, on: .main, in: .common)
            .autoconnect()
            .sink { [weak self] _ in
                guard let self else { return }
                if self.remainingSeconds > 0 {
                    self.remainingSeconds -= 1
                }
                if self.remainingSeconds <= 0, !self.questions.isEmpty {
                    self.timerCancellable?.cancel()
                    Task { await self.finishTest() }
                }
            }
    }

    func selectQuestion(at index: Int) {
        navigate(to: index, persistCurrent: true)
    }

    private func navigate(to index: Int, persistCurrent: Bool) {
        guard questions.indices.contains(index) else { return }
        if persistCurrent {
            flushDraftSave()
            persistCurrentDraft()
        }
        currentIndex = index
        syncCurrentAnswerField()
        markQuestionViewed(at: index)
        reloadDialogLog()
    }

    /// Перечитываем журнал из outbox: он общий источник правды для UI и снимка попытки.
    private func reloadDialogLog() {
        guard let attemptId = currentAttemptId else { return }
        chatLogs = localDB.fetchDialogMessages(attemptId: attemptId)
    }

    private func syncCurrentAnswerField() {
        currentAnswerText = currentQuestion?.userAnswer ?? ""
    }

    private func markQuestionViewed(at index: Int) {
        guard let attemptId = currentAttemptId,
              questions.indices.contains(index),
              let rowId = questions[index].attemptQuestionId else { return }
        localDB.markAttemptQuestionViewed(attemptId: attemptId, attemptQuestionId: rowId)
    }

    // MARK: - Черновики, пропуск и локальные действия

    /// Пользователь изменил текст ответа. Сохранение отложено на 350 мс, как в Android.
    func updateCurrentAnswer(_ text: String) {
        currentAnswerText = text
        guard questions.indices.contains(currentIndex) else { return }
        questions[currentIndex].userAnswer = text
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        questions[currentIndex].status = trimmed.isEmpty ? .notAnswered : .draft

        draftSaveTask?.cancel()
        draftSaveTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 350_000_000)
            guard !Task.isCancelled, let self else { return }
            self.persistCurrentDraft()
        }
    }

    private func flushDraftSave() {
        draftSaveTask?.cancel()
        draftSaveTask = nil
    }

    private func persistCurrentDraft() {
        guard let attemptId = currentAttemptId,
              questions.indices.contains(currentIndex),
              let rowId = questions[currentIndex].attemptQuestionId else { return }
        let question = questions[currentIndex]
        localDB.saveAnswerDraft(
            attemptId: attemptId,
            attemptQuestionId: rowId,
            text: currentAnswerText,
            format: question.answerFormat
        )
        let trimmed = currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines)
        questions[currentIndex].status = trimmed.isEmpty ? .notAnswered : .draft
    }

    func skipCurrentQuestion() async {
        guard let attemptId = currentAttemptId,
              let question = currentQuestion,
              let rowId = question.attemptQuestionId else { return }
        flushDraftSave()
        localDB.saveAnswerDraft(
            attemptId: attemptId,
            attemptQuestionId: rowId,
            text: currentAnswerText,
            format: question.answerFormat
        )
        localDB.skipAttemptQuestion(attemptId: attemptId, attemptQuestionId: rowId)
        if let row = localDB.fetchAttempt(withId: attemptId)?.questions.first(where: { $0.id == rowId }) {
            questions[currentIndex].status = AnswerStatus(rawValue: row.answerStatusRaw) ?? .notAnswered
        }
        // После skip переносим указатель без повторного сохранения
        // старого вопроса: иначе пустой DRAFT перезаписал бы статус SKIPPED.
        moveToNextQuestion(persistCurrent: false)
    }

    func submitCurrentAnswer() async {
        flushDraftSave()
        persistCurrentDraft()
        isSendingAnswer = false
    }

    func moveToNextQuestion(persistCurrent: Bool = true) {
        if currentIndex + 1 < questions.count {
            navigate(to: currentIndex + 1, persistCurrent: persistCurrent)
        }
    }

    // MARK: - Завершение попытки

    func finishTest() async {
        guard !isFinishing, !isFinished, !isChecking, !isLoading,
              !questions.isEmpty, let attemptId = currentAttemptId else { return }

        isFinishing = true
        errorMessage = nil
        timerCancellable?.cancel()
        flushDraftSave()
        saveAllDrafts(attemptId: attemptId)

        do {
            let result = try await remoteService.finishTest(attemptId: attemptId, expired: remainingSeconds <= 0)
            testResult = result
            isFinished = true
        } catch {
            errorMessage = error.localizedDescription
        }
        isFinishing = false
    }

    private func saveAllDrafts(attemptId: UUID) {
        for question in questions {
            guard let rowId = question.attemptQuestionId else { continue }
            localDB.saveAnswerDraft(
                attemptId: attemptId,
                attemptQuestionId: rowId,
                text: question.userAnswer,
                format: question.answerFormat
            )
        }
    }

    deinit {
        timerCancellable?.cancel()
        draftSaveTask?.cancel()
    }
}
