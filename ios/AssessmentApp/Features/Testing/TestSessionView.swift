import SwiftUI

// Экран прохождения теста и результатов.
struct TestSessionView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @EnvironmentObject var voiceService: VoiceService
    @Environment(\.dismiss) private var dismiss
    
    let subject: Subject
    @StateObject private var viewModel: TestSessionViewModel
    
    @State private var flaggedQuestionIds: Set<UUID> = []
    @State private var showFinishAlert = false
    
    // Создаёт вьюмодель для предмета.
    init(subject: Subject) {
        self.subject = subject
        _viewModel = StateObject(wrappedValue: TestSessionViewModel(subject: subject))
    }
    
    // Загрузка, тест или результат.
    var body: some View {
        NavigationStack {
            Group {
                if viewModel.isLoading && viewModel.questions.isEmpty {
                    VStack(spacing: 12) {
                        ProgressView("Подготовка вопросов...")
                        Button("Отмена") {
                            leaveTest()
                        }
                        .font(.subheadline)
                        .foregroundStyle(themeManager.accentColor)
                    }
                } else if let result = viewModel.testResult {
                    completedView(result: result)
                } else if let error = viewModel.errorMessage, viewModel.questions.isEmpty {
                    VStack(spacing: 16) {
                        Image(systemName: "wifi.exclamationmark")
                            .font(.system(size: 42))
                            .foregroundStyle(.red)
                        Text(error)
                            .font(.subheadline)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal)
                        Button("Повторить") {
                            Task { await viewModel.startSession() }
                        }
                        .buttonStyle(BrandPrimaryButtonStyle())
                        .frame(width: 180)
                        Button("Вернуться к дисциплинам") {
                            leaveTest()
                        }
                        .font(.subheadline)
                        .foregroundStyle(themeManager.accentColor)
                    }
                } else if themeManager.currentBrand == .vtDepartment {
                    ulstuTestLayout
                } else {
                    ritgTestLayout
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(themeManager.backgroundColor)
            .navigationTitle(subject.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    HStack(spacing: 4) {
                        Image(systemName: "clock")
                        Text(viewModel.formattedTime)
                            .monospacedDigit()
                    }
                    .font(.caption.bold())
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(themeManager.accentColor.opacity(0.12))
                    .foregroundStyle(themeManager.accentColor)
                    .clipShape(RoundedRectangle(cornerRadius: themeManager.currentBrand == .ritg ? 999 : 4))
                }
            }
            .task {
                await viewModel.startSession()
            }
            .onChange(of: voiceService.recognizedText) { _, newValue in
                if !newValue.isEmpty {
                    viewModel.updateCurrentAnswer(newValue)
                }
            }
            .alert("Завершить тестирование?", isPresented: $showFinishAlert) {
                Button("Остаться", role: .cancel) {}
                Button("Закончить тестирование", role: .destructive) {
                    voiceService.stopSpeaking()
                    voiceService.stopRecording()
                    Task {
                        await viewModel.finishTest()
                    }
                }
            } message: {
                Text("Если выйти сейчас, текущая попытка будет завершена: ответы сохранятся, а результат засчитается.")
            }
        }
    }

    // Останавливает голос и закрывает экран.
    private func leaveTest() {
        voiceService.stopSpeaking()
        voiceService.stopRecording()
        dismiss()
    }
    
    // Тест в стиле УлГТУ.
    private var ulstuTestLayout: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if let error = viewModel.errorMessage {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.red)
                }
                
                if !viewModel.questions.isEmpty {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("Вопрос \(viewModel.currentIndex + 1) из \(viewModel.questions.count)")
                                .font(.caption.bold())
                                .foregroundStyle(themeManager.accentColor)
                            
                            Spacer()
                            
                            Text("Отвечено: \(viewModel.answeredCount) из \(viewModel.questions.count)")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        
                        ProgressView(
                            value: Double(viewModel.currentIndex + 1),
                            total: Double(max(1, viewModel.questions.count))
                        )
                        .tint(themeManager.accentColor)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .background(Color(.systemGray6))
                    .overlay(
                        RoundedRectangle(cornerRadius: 4)
                            .stroke(Color(.systemGray4), lineWidth: 1)
                    )
                }
                
                if let question = viewModel.currentQuestion {
                    let rowId = question.attemptQuestionId ?? question.id
                    let isFlagged = flaggedQuestionIds.contains(rowId)
                    let isAnswered = !viewModel.currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(alignment: .firstTextBaseline, spacing: 4) {
                            Text("Вопрос")
                                .font(.subheadline)
                            Text("\(viewModel.currentIndex + 1)")
                                .font(.title3.bold())
                        }
                        
                        Text(isAnswered ? "Ответ введён" : "Пока нет ответа")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        
                        Text("Балл: \(question.maxScore)")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        
                        Button {
                            if isFlagged {
                                flaggedQuestionIds.remove(rowId)
                            } else {
                                flaggedQuestionIds.insert(rowId)
                            }
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: isFlagged ? "flag.fill" : "flag")
                                    .foregroundStyle(isFlagged ? .red : themeManager.accentColor)
                                Text(isFlagged ? "Флажок установлен" : "Отметить вопрос")
                                    .font(.caption)
                                    .foregroundStyle(themeManager.accentColor)
                            }
                        }
                        .padding(.top, 2)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(14)
                    .background(Color(.systemGray6))
                    .overlay(
                        RoundedRectangle(cornerRadius: 4)
                            .stroke(Color(.systemGray4), lineWidth: 1)
                    )
                    
                    VStack(alignment: .leading, spacing: 14) {
                        HStack(alignment: .top) {
                            Text(question.text)
                                .font(.body)
                                .foregroundStyle(.primary)
                            
                            Spacer()
                            
                            Button {
                                if voiceService.isSpeaking {
                                    voiceService.stopSpeaking()
                                } else {
                                    voiceService.speak(question.text)
                                }
                            } label: {
                                Image(systemName: voiceService.isSpeaking ? "stop.circle.fill" : "speaker.wave.2.fill")
                                    .font(.title3)
                                    .foregroundStyle(themeManager.accentColor)
                            }
                        }
                        
                        Text("Введите ваш ответ (текстом или голосом):")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        
                        VStack(alignment: .trailing, spacing: 8) {
                            TextEditor(text: answerTextBinding)
                                .frame(minHeight: 110)
                                .padding(8)
                                .background(Color(.systemBackground))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 4)
                                        .stroke(Color(.systemGray3), lineWidth: 1)
                                )
                            
                            HStack(spacing: 10) {
                                Button {
                                    toggleVoiceInput()
                                } label: {
                                    HStack(spacing: 6) {
                                        Image(systemName: voiceService.isRecording ? "stop.circle.fill" : "mic.fill")
                                        Text(voiceService.isRecording ? "Стоп" : "Голосовой ввод")
                                    }
                                    .font(.caption.weight(.medium))
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(voiceService.isRecording ? Color.red.opacity(0.15) : Color(.systemBackground))
                                    .foregroundStyle(voiceService.isRecording ? .red : themeManager.accentColor)
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 4)
                                            .stroke(voiceService.isRecording ? Color.red : themeManager.accentColor, lineWidth: 1)
                                    )
                                }
                                
                                Spacer()
                                
                                Button {
                                    voiceService.stopRecording()
                                    Task {
                                        await viewModel.submitCurrentAnswer()
                                    }
                                } label: {
                                    Text("Сохранить ответ")
                                        .font(.caption.weight(.medium))
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 6)
                                        .background(Color(.systemBackground))
                                        .foregroundStyle(themeManager.accentColor)
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 4)
                                                .stroke(themeManager.accentColor, lineWidth: 1)
                                        )
                                }
                                .disabled(viewModel.isSendingAnswer || viewModel.currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                            }
                        }
                        
                        if !viewModel.currentQuestionLogs.isEmpty {
                            VStack(alignment: .leading, spacing: 8) {
                                ForEach(viewModel.currentQuestionLogs) { log in
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(log.role == .user ? "Ваш ответ:" : "Комментарий:")
                                            .font(.caption2.bold())
                                            .foregroundStyle(log.role == .user ? .secondary : themeManager.accentColor)
                                        Text(log.text)
                                            .font(.caption)
                                    }
                                    .padding(8)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(Color(.systemBackground))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 4)
                                            .stroke(Color(.systemGray4), lineWidth: 1)
                                    )
                                }
                            }
                        }
                        
                        HStack {
                            Button {
                                voiceService.stopRecording()
                                Task {
                                    await viewModel.skipCurrentQuestion()
                                }
                            } label: {
                                Text("Пропустить")
                                    .font(.caption.weight(.medium))
                                    .foregroundStyle(themeManager.accentColor)
                            }
                            
                            Spacer()
                            
                            Button {
                                voiceService.stopRecording()
                                Task {
                                    await viewModel.submitCurrentAnswer()
                                    if viewModel.currentIndex + 1 >= viewModel.questions.count {
                                        showFinishAlert = true
                                    } else {
                                        viewModel.moveToNextQuestion()
                                    }
                                }
                            } label: {
                                HStack(spacing: 6) {
                                    if viewModel.isSendingAnswer {
                                        ProgressView().tint(.white)
                                    } else {
                                        Text(viewModel.currentIndex + 1 >= viewModel.questions.count ? "Завершить тест" : "Следующая страница")
                                            .font(.subheadline.weight(.medium))
                                    }
                                }
                                .foregroundStyle(.white)
                                .padding(.horizontal, 16)
                                .padding(.vertical, 11)
                                .background(themeManager.accentColor)
                                .clipShape(RoundedRectangle(cornerRadius: 4))
                            }
                            .disabled(viewModel.isSendingAnswer)
                        }
                    }
                    .padding(14)
                    .background(themeManager.accentColor.opacity(0.09))
                    .overlay(
                        RoundedRectangle(cornerRadius: 4)
                            .stroke(Color(.systemGray4), lineWidth: 1)
                    )
                }
                
                if !viewModel.questions.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        Rectangle()
                            .fill(Color(red: 0.11, green: 0.77, blue: 0.91))
                            .frame(height: 3)
                        
                        Text("Навигация по тесту")
                            .font(.headline)
                            .foregroundStyle(.primary)
                        
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 7), spacing: 8) {
                            ForEach(Array(viewModel.questions.enumerated()), id: \.element.id) { idx, q in
                                let isCurrent = idx == viewModel.currentIndex
                                let isAnswered = !q.userAnswer.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                let isFlagged = flaggedQuestionIds.contains(q.attemptQuestionId ?? q.id)
                                
                                Button {
                                    voiceService.stopRecording()
                                    viewModel.selectQuestion(at: idx)
                                } label: {
                                    ZStack(alignment: .topTrailing) {
                                        Text("\(idx + 1)")
                                            .font(.caption.bold())
                                            .frame(maxWidth: .infinity)
                                            .frame(height: 38)
                                            .background(isAnswered ? Color(.systemGray4) : Color(.systemBackground))
                                            .foregroundStyle(.primary)
                                            .overlay(
                                                RoundedRectangle(cornerRadius: 3)
                                                    .stroke(isCurrent ? Color.primary : Color(.systemGray3), lineWidth: isCurrent ? 2 : 1)
                                            )
                                        
                                        if isFlagged {
                                            TriangleFlag()
                                                .fill(Color.red)
                                                .frame(width: 8, height: 8)
                                        }
                                    }
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        
                        Button {
                            showFinishAlert = true
                        } label: {
                            Text("Закончить попытку...")
                                .font(.subheadline)
                                .foregroundStyle(themeManager.accentColor)
                        }
                        .padding(.top, 4)
                    }
                    .padding(14)
                    .background(Color(.systemBackground))
                    .overlay(
                        RoundedRectangle(cornerRadius: 4)
                            .stroke(Color(.systemGray4), lineWidth: 1)
                    )
                }
            }
            .padding()
        }
    }
    
    // Тест в стиле РИТГ.
    private var ritgTestLayout: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                if let error = viewModel.errorMessage {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.red)
                }
                
                if let question = viewModel.currentQuestion {
                    VStack(alignment: .leading, spacing: 8) {
                        BrandSectionEyebrow(text: "Вопрос \(viewModel.currentIndex + 1) из \(viewModel.questions.count)")
                        
                        ProgressView(value: Double(viewModel.currentIndex + 1), total: Double(max(1, viewModel.questions.count)))
                            .tint(themeManager.accentColor)
                    }
                    
                    VStack(alignment: .leading, spacing: 14) {
                        HStack {
                            ZStack {
                                RoundedRectangle(cornerRadius: 12)
                                    .fill(themeManager.softAccentTint)
                                    .frame(width: 40, height: 40)
                                Image(systemName: "text.bubble.fill")
                                    .foregroundStyle(themeManager.accentColor)
                            }
                            
                            Spacer()
                            
                            Button {
                                if voiceService.isSpeaking {
                                    voiceService.stopSpeaking()
                                } else {
                                    voiceService.speak(question.text)
                                }
                            } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: voiceService.isSpeaking ? "stop.fill" : "speaker.wave.2.fill")
                                    Text(voiceService.isSpeaking ? "Стоп" : "Озвучить")
                                }
                                .font(.caption.bold())
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(themeManager.softAccentTint)
                                .foregroundStyle(themeManager.accentColor)
                                .clipShape(Capsule())
                            }
                        }
                        
                        Text(question.text)
                            .font(.headline)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(18)
                    .brandCardStyle()
                    
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Ваш ответ")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                        
                        TextEditor(text: answerTextBinding)
                            .frame(minHeight: 130)
                            .padding(10)
                            .brandCardStyle()
                        
                        HStack {
                            Button {
                                toggleVoiceInput()
                            } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: voiceService.isRecording ? "stop.circle.fill" : "mic.fill")
                                    Text(voiceService.isRecording ? "Идёт запись..." : "Ответить голосом")
                                }
                                .font(.caption.bold())
                                .padding(.horizontal, 14)
                                .padding(.vertical, 9)
                                .background(voiceService.isRecording ? Color.red.opacity(0.14) : themeManager.softAccentTint)
                                .foregroundStyle(voiceService.isRecording ? .red : themeManager.accentColor)
                                .clipShape(Capsule())
                            }
                            
                            Spacer()
                            
                            Button {
                                voiceService.stopRecording()
                                Task {
                                    await viewModel.skipCurrentQuestion()
                                }
                            } label: {
                                Text("Пропустить")
                                    .font(.caption.weight(.medium))
                                    .foregroundStyle(themeManager.accentColor)
                            }
                        }
                    }
                    
                    if !viewModel.questions.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("Навигация по вопросам")
                                .font(.caption.bold())
                                .foregroundStyle(themeManager.accentColor)
                            
                            Text("Пропущенный вопрос можно открыть повторно и ответить на него.")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                            
                            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 6), spacing: 8) {
                                ForEach(Array(viewModel.questions.enumerated()), id: \.element.id) { idx, q in
                                    let isCurrent = idx == viewModel.currentIndex
                                    let isAnswered = !q.userAnswer.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                    let isSkipped = q.status == .skipped
                                    
                                    Button {
                                        voiceService.stopRecording()
                                        viewModel.selectQuestion(at: idx)
                                    } label: {
                                        ZStack(alignment: .topTrailing) {
                                            Text("\(idx + 1)")
                                                .font(.caption.bold())
                                                .foregroundStyle(isAnswered ? Color.white : themeManager.accentColor)
                                                .frame(maxWidth: .infinity)
                                                .frame(height: 38)
                                                .background(isAnswered ? themeManager.accentColor : themeManager.softAccentTint)
                                                .clipShape(Capsule())
                                                .overlay(
                                                    Capsule()
                                                        .stroke(
                                                            isCurrent ? Color.primary : (isSkipped ? Color.orange : Color.clear),
                                                            lineWidth: isCurrent ? 2 : 1.5
                                                        )
                                                )
                                            
                                            if isSkipped {
                                                Image(systemName: "arrow.uturn.backward.circle.fill")
                                                    .font(.system(size: 11, weight: .bold))
                                                    .foregroundStyle(.orange)
                                                    .offset(x: 4, y: -4)
                                            }
                                        }
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        .padding(14)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .brandCardStyle()
                    }
                    
                    VStack(spacing: 10) {
                        Button {
                            voiceService.stopRecording()
                            Task {
                                await viewModel.submitCurrentAnswer()
                                if viewModel.currentIndex + 1 < viewModel.questions.count {
                                    viewModel.moveToNextQuestion()
                                } else {
                                    showFinishAlert = true
                                }
                            }
                        } label: {
                            Text(viewModel.currentIndex + 1 >= viewModel.questions.count ? "Сохранить и завершить" : "Сохранить и далее")
                                .fontWeight(.semibold)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 16)
                        }
                        .buttonStyle(BrandPrimaryButtonStyle(isDisabled: viewModel.isSendingAnswer))
                        .disabled(viewModel.isSendingAnswer)
                        
                        Button {
                            showFinishAlert = true
                        } label: {
                            Text("Завершить аттестацию досрочно")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        .padding(.top, 4)
                    }
                }
            }
            .padding()
        }
    }
    
    // Экран результатов с данными сервера.
    private func completedView(result: TestResult) -> some View {
        ScrollView {
            VStack(spacing: 18) {
                Image(systemName: "checkmark.seal.fill")
                    .font(.system(size: 60))
                    .foregroundStyle(themeManager.accentColor)
                    .padding(.top, 24)
                
                Text(themeManager.currentBrand == .vtDepartment ? "Попытка завершена" : "Аттестация завершена")
                    .font(.title2.bold())
                
                HStack(spacing: 16) {
                    VStack(spacing: 4) {
                        Text(result.needsReview ? "Ожидает проверки" : "Результат")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        // Процент берём только с сервера.
                        Text(result.needsReview ? "—" : (result.percent.map { String(format: "%.0f%%", $0) } ?? "—"))
                            .font(.title2.bold())
                            .foregroundStyle(themeManager.accentColor)
                    }
                    
                    if let grade = result.gradeCode, !grade.isEmpty {
                        Divider().frame(height: 32)
                        VStack(spacing: 4) {
                            Text(themeManager.currentBrand == .ritg ? "Грейд" : "Оценка")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text(grade)
                                .font(.title2.bold())
                                .foregroundStyle(themeManager.accentColor)
                        }
                    }
                    
                    if let earned = result.earnedPoints, let max = result.maxPoints, max > 0 {
                        Divider().frame(height: 32)
                        VStack(spacing: 4) {
                            Text("Баллы")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text(String(format: "%.1f / %.1f", earned, max))
                                .font(.headline.bold())
                        }
                    }
                }
                .padding()
                .frame(maxWidth: .infinity)
                .brandCardStyle()
                
                Text("Вы ответили на \(answeredQuestionCount(result)) из \(result.breakdowns.count) вопросов")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)

                if result.needsReview {
                    HStack(spacing: 8) {
                        Image(systemName: "exclamationmark.triangle.fill")
                        Text("Баллы появятся, когда сервер проверит ответы. Пока попытка «ожидает проверки».")
                            .font(.caption.weight(.medium))
                    }
                    .foregroundStyle(.orange)
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color.orange.opacity(0.12))
                    .clipShape(RoundedRectangle(cornerRadius: 8))
                } else if result.percent == nil {
                    HStack(spacing: 8) {
                        Image(systemName: "hourglass")
                        Text("Сервер ещё не выставил итоговую оценку. Итог появится в разделе «Результаты».")
                            .font(.caption.weight(.medium))
                    }
                    .foregroundStyle(.secondary)
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color(.systemGray6))
                    .clipShape(RoundedRectangle(cornerRadius: 8))
                } else if let grade = result.gradeCode, !grade.isEmpty {
                    Text("Оценка: \(grade) · результат рассчитан сервером")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                } else {
                    Text("Результат рассчитан сервером")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }
                
                if !result.aiFeedback.isEmpty {
                    Text(result.aiFeedback)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }
                
                if !result.breakdowns.isEmpty {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Разбор ответов")
                            .font(.headline)
                        
                        Text("Комментарии по вопросам и итоговый балл приходят с сервера: ответы проверяет облачная модель.")
                            .font(.caption)
                            .foregroundStyle(.secondary)

                        ForEach(result.breakdowns) { item in
                            VStack(alignment: .leading, spacing: 6) {
                                HStack {
                                    Text("Вопрос \(item.position)")
                                        .font(.subheadline.bold())
                                    Spacer()
                                    Text(breakdownScoreText(item))
                                        .font(.caption.bold())
                                        .foregroundStyle(themeManager.accentColor)
                                }
                                Text(item.questionText)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                
                                if let fb = item.feedback, !fb.isEmpty {
                                    Text(fb)
                                        .font(.caption)
                                        .foregroundStyle(.primary)
                                        .padding(.top, 2)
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
                    .padding(.top, 6)
                }
                
                VStack(alignment: .leading, spacing: 10) {
                    Text("Журнал диалога")
                        .font(.headline)

                    DialogLogView(
                        messages: result.messages,
                        questionTitles: viewModel.questionTitles
                    )
                }
                .padding(.top, 6)
                
                Button {
                    dismiss()
                } label: {
                    Text("Вернуться к дисциплинам")
                        .fontWeight(.semibold)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 15)
                }
                .buttonStyle(BrandPrimaryButtonStyle())
                .padding(.top, 8)
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 24)
        }
    }
    
    // Балл по вопросу.
    private func breakdownScoreText(_ item: QuestionResultBreakdown) -> String {
        guard let earned = item.earnedScore else {
            return "не проверено / \(String(format: "%.1f", item.maxScore)) б."
        }
        return String(format: "%.1f / %.1f б.", earned, item.maxScore)
    }
    
    // Сколько вопросов с ответом.
    private func answeredQuestionCount(_ result: TestResult) -> Int {
        result.breakdowns.filter {
            !($0.userAnswer ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }.count
    }

    // Привязка текста ответа к вьюмодели.
    private var answerTextBinding: Binding<String> {
        Binding(
            get: { viewModel.currentAnswerText },
            set: { viewModel.updateCurrentAnswer($0) }
        )
    }

    // Включает или выключает голосовой ввод.
    private func toggleVoiceInput() {
        if voiceService.isRecording {
            voiceService.stopRecording()
        } else {
            Task {
                _ = try? await voiceService.startRecording()
            }
        }
    }
}

// Треугольный флажок вопроса.
private struct TriangleFlag: Shape {
    // Рисует прямоугольный треугольник.
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
        path.closeSubpath()
        return path
    }
}
