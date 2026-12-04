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
    @Published var testResult: TestResult?
    
    let subject: Subject
    private let testService: TestSessionServiceProtocol
    private let draftStorage = DraftStorageService.shared
    private var timerCancellable: AnyCancellable?
    
    init(subject: Subject, testService: TestSessionServiceProtocol = MockAssessmentService.shared) {
        self.subject = subject
        self.testService = testService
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
        do {
            var loadedQuestions = try await testService.startTest(subjectId: subject.id)
            let savedDrafts = draftStorage.loadDrafts(subjectId: subject.id)
            for idx in loadedQuestions.indices {
                if let draft = savedDrafts[loadedQuestions[idx].id], !draft.isEmpty {
                    loadedQuestions[idx].userAnswer = draft
                }
            }
            questions = loadedQuestions
            syncCurrentAnswerField()
            startTimer()
        } catch {
            // Обработка ошибки загрузки вопросов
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
            persistDrafts()
        }
        currentIndex = index
        syncCurrentAnswerField()
    }
    
    private func syncCurrentAnswerField() {
        currentAnswerText = currentQuestion?.userAnswer ?? ""
    }
    
    private func persistDrafts() {
        var map: [UUID: String] = [:]
        for q in questions where !q.userAnswer.isEmpty {
            map[q.id] = q.userAnswer
        }
        draftStorage.saveDrafts(subjectId: subject.id, answers: map)
    }
    
    func skipCurrentQuestion() async {
        guard let question = currentQuestion else { return }
        questions[currentIndex].status = .skipped
        questions[currentIndex].userAnswer = currentAnswerText
        persistDrafts()
        try? await testService.skipQuestion(questionId: question.id)
        moveToNextAvailableQuestion()
    }
    
    func submitCurrentAnswer() async {
        let trimmed = currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let question = currentQuestion else { return }
        
        isSendingAnswer = true
        
        let userMsg = ChatLogMessage(
            id: UUID(),
            questionId: question.id,
            sender: .user,
            text: trimmed,
            timestamp: Date()
        )
        chatLogs.append(userMsg)
        
        questions[currentIndex].userAnswer = trimmed
        questions[currentIndex].status = .answered
        persistDrafts()
        
        if let aiResponse = try? await testService.submitAnswer(questionId: question.id, answer: trimmed) {
            chatLogs.append(aiResponse)
        }
        
        isSendingAnswer = false
    }
    
    func moveToNextAvailableQuestion() {
        if currentIndex + 1 < questions.count {
            selectQuestion(at: currentIndex + 1)
        } else if let firstSkipped = questions.firstIndex(where: { $0.status == .skipped || $0.status == .unanswered }) {
            selectQuestion(at: firstSkipped)
        }
    }
    
    func finishTest() async {
        timerCancellable?.cancel()
        isLoading = true
        if let result = try? await testService.finishTest(subjectId: subject.id, answers: questions) {
            draftStorage.clearDrafts(subjectId: subject.id)
            testResult = result
        }
        isLoading = false
    }
    
    deinit {
        timerCancellable?.cancel()
    }
}
