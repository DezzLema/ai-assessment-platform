import SwiftUI

struct TestSessionView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @EnvironmentObject var voiceService: VoiceService
    @Environment(\.dismiss) private var dismiss
    
    let subject: Subject
    @StateObject private var viewModel: TestSessionViewModel
    
    @State private var flaggedQuestionIds: Set<UUID> = []
    @State private var showFinishAlert = false
    
    init(subject: Subject) {
        self.subject = subject
        _viewModel = StateObject(wrappedValue: TestSessionViewModel(subject: subject))
    }
    
    var body: some View {
        NavigationStack {
            Group {
                if viewModel.isLoading && viewModel.questions.isEmpty {
                    ProgressView("Подготовка вопросов...")
                } else if let result = viewModel.testResult {
                    completedView(result: result)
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
                ToolbarItem(placement: .topBarLeading) {
                    Button("Закрыть") {
                        voiceService.stopSpeaking()
                        voiceService.stopRecording()
                        dismiss()
                    }
                    .foregroundStyle(themeManager.accentColor)
                }
                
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
                    viewModel.currentAnswerText = newValue
                }
            }
            .alert("Завершить попытку?", isPresented: $showFinishAlert) {
                Button("Отмена", role: .cancel) {}
                Button("Отправить всё и завершить", role: .destructive) {
                    voiceService.stopSpeaking()
                    voiceService.stopRecording()
                    Task {
                        await viewModel.finishTest()
                    }
                }
            } message: {
                Text("После завершения изменить ответы будет нельзя.")
            }
        }
    }
    
    // MARK: - Макет теста в стиле СДО УлГТУ
    private var ulstuTestLayout: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if let question = viewModel.currentQuestion {
                    let isFlagged = flaggedQuestionIds.contains(question.id)
                    let isAnswered = question.status == .answered || !viewModel.currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    
                    // 1. Инфо-блок статуса вопроса (Moodle УлГТУ)
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(alignment: .firstTextBaseline, spacing: 4) {
                            Text("Вопрос")
                                .font(.subheadline)
                            Text("\(viewModel.currentIndex + 1)")
                                .font(.title3.bold())
                        }
                        
                        Text(question.status == .answered ? "Ответ принят" : (isAnswered ? "Черновик сохранён" : "Пока нет ответа"))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        
                        Text("Балл: 1,00")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        
                        Button {
                            if isFlagged {
                                flaggedQuestionIds.remove(question.id)
                            } else {
                                flaggedQuestionIds.insert(question.id)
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
                    
                    // 2. Светло-голубая плашка самого вопроса и ответа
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
                            TextEditor(text: $viewModel.currentAnswerText)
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
                                    Text("Проверить ответ")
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
                        
                        // Логи диалога / комментарий ИИ по текущему вопросу
                        if !viewModel.currentQuestionLogs.isEmpty {
                            VStack(alignment: .leading, spacing: 8) {
                                ForEach(viewModel.currentQuestionLogs) { log in
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(log.sender == .user ? "Ваш ответ:" : "Комментарий системы:")
                                            .font(.caption2.bold())
                                            .foregroundStyle(log.sender == .user ? .secondary : themeManager.accentColor)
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
                        
                        // Нижняя панель навигации вопроса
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
                                    if !viewModel.currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && question.status != .answered {
                                        await viewModel.submitCurrentAnswer()
                                    }
                                    if viewModel.currentIndex + 1 >= viewModel.questions.count {
                                        showFinishAlert = true
                                    } else {
                                        viewModel.moveToNextAvailableQuestion()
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
                
                // 3. Нижний блок "Навигация по тесту"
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
                                let isAnswered = q.status == .answered || !q.userAnswer.isEmpty
                                let isFlagged = flaggedQuestionIds.contains(q.id)
                                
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
    
    // MARK: - Макет теста в стиле РИТГ (ritg.ru)
    private var ritgTestLayout: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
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
                        
                        TextEditor(text: $viewModel.currentAnswerText)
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
                    
                    if !viewModel.currentQuestionLogs.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("Диалог с ИИ-экспертом РИТГ")
                                .font(.caption.bold())
                                .foregroundStyle(themeManager.accentColor)
                            
                            ForEach(viewModel.currentQuestionLogs) { log in
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(log.sender == .user ? "Вы" : "ИИ-эксперт")
                                        .font(.caption2.bold())
                                        .foregroundStyle(.secondary)
                                    Text(log.text)
                                        .font(.subheadline)
                                }
                                .padding(12)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .brandCardStyle()
                            }
                        }
                    }
                    
                    VStack(spacing: 10) {
                        Button {
                            voiceService.stopRecording()
                            Task {
                                await viewModel.submitCurrentAnswer()
                                if viewModel.currentIndex + 1 < viewModel.questions.count {
                                    viewModel.moveToNextAvailableQuestion()
                                } else {
                                    showFinishAlert = true
                                }
                            }
                        } label: {
                            HStack {
                                if viewModel.isSendingAnswer {
                                    ProgressView().tint(.white)
                                } else {
                                    Text(viewModel.currentIndex + 1 >= viewModel.questions.count ? "Отправить и завершить" : "Отправить и далее")
                                        .fontWeight(.semibold)
                                }
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 16)
                        }
                        .buttonStyle(BrandPrimaryButtonStyle(isDisabled: viewModel.isSendingAnswer || viewModel.currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                        .disabled(viewModel.isSendingAnswer || viewModel.currentAnswerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        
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
    
    // MARK: - Экран результатов
    private func completedView(result: TestResult) -> some View {
        ScrollView {
            VStack(spacing: 20) {
                Image(systemName: "checkmark.seal.fill")
                    .font(.system(size: 64))
                    .foregroundStyle(themeManager.accentColor)
                    .padding(.top, 32)
                
                Text(themeManager.currentBrand == .vtDepartment ? "Попытка завершена" : "Аттестация завершена")
                    .font(.title2.bold())
                
                Text("Итоговый балл: \(result.score)%")
                    .font(.title3.bold())
                    .foregroundStyle(themeManager.accentColor)
                
                Button {
                    dismiss()
                } label: {
                    Text("Вернуться к списку")
                        .fontWeight(.semibold)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 15)
                }
                .buttonStyle(BrandPrimaryButtonStyle())
                .padding(.top, 8)
            }
            .padding(.horizontal, 24)
        }
    }
    
    private func toggleVoiceInput() {
        if voiceService.isRecording {
            voiceService.stopRecording()
        } else {
            Task {
                try? await voiceService.startRecording()
            }
        }
    }
}

private struct TriangleFlag: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
        path.closeSubpath()
        return path
    }
}
