import SwiftUI

struct AdminQuestionsEditorView: View {
    @EnvironmentObject var themeManager: ThemeManager
    let subject: Subject
    
    @State private var questions: [TestQuestion] = []
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var editingQuestion: TestQuestion?
    @State private var showCreateSheet = false
    
    private let adminService = RemoteAdminService.shared
    
    var body: some View {
        List {
            if let errorMessage {
                Section {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundStyle(.red)
                }
            }
            
            if isLoading && questions.isEmpty {
                Section {
                    HStack {
                        Spacer()
                        ProgressView("Загрузка вопросов...")
                        Spacer()
                    }
                }
            } else if questions.isEmpty {
                Section {
                    Text("В банке вопросов пока пусто. Нажмите «+», чтобы добавить первый вопрос.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            } else {
                Section("Вопросы дисциплины (\(questions.count))") {
                    ForEach(questions) { q in
                        Button {
                            editingQuestion = q
                        } label: {
                            VStack(alignment: .leading, spacing: 6) {
                                HStack {
                                    Text("Вопрос №\(q.number)")
                                        .font(.caption.bold())
                                        .foregroundStyle(themeManager.accentColor)
                                    Spacer()
                                    Text("Макс. балл: \(NSDecimalNumber(decimal: q.maxScore).doubleValue, specifier: "%.1f")")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                                
                                Text(q.text)
                                    .font(.subheadline)
                                    .foregroundStyle(.primary)
                                    .lineLimit(3)
                                
                                if !q.points.isEmpty {
                                    Text("Ключевых пунктов оценки: \(q.points.count)")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                        .buttonStyle(.plain)
                    }
                    .onDelete { offsets in
                        Task { await deleteQuestions(at: offsets) }
                    }
                }
            }
        }
        .navigationTitle("Банк вопросов")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showCreateSheet = true
                } label: {
                    Image(systemName: "plus")
                }
            }
        }
        .task {
            await loadQuestions()
        }
        .refreshable {
            await loadQuestions()
        }
        .sheet(isPresented: $showCreateSheet) {
            QuestionFormSheet(subjectId: subject.id, existingQuestion: nil) {
                Task { await loadQuestions() }
            }
        }
        .sheet(item: $editingQuestion) { question in
            QuestionFormSheet(subjectId: subject.id, existingQuestion: question) {
                Task { await loadQuestions() }
            }
        }
    }
    
    private func loadQuestions() async {
        isLoading = true
        errorMessage = nil
        do {
            questions = try await adminService.fetchQuestions(for: subject.id)
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    private func deleteQuestions(at offsets: IndexSet) async {
        for idx in offsets {
            let q = questions[idx]
            do {
                try await adminService.deleteQuestion(subjectId: subject.id, questionId: q.id)
                questions.remove(at: idx)
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }
}

private struct QuestionFormSheet: View {
    @Environment(\.dismiss) private var dismiss
    let subjectId: UUID
    let existingQuestion: TestQuestion?
    let onSaved: () -> Void
    
    @State private var text: String
    @State private var maxScore: Double
    @State private var explanation: String
    @State private var points: [EditablePoint]
    @State private var isSaving = false
    @State private var errorMessage: String?
    
    struct EditablePoint: Identifiable {
        let id: UUID
        var text: String
        var weight: Double
    }
    
    init(subjectId: UUID, existingQuestion: TestQuestion?, onSaved: @escaping () -> Void) {
        self.subjectId = subjectId
        self.existingQuestion = existingQuestion
        self.onSaved = onSaved
        
        _text = State(initialValue: existingQuestion?.text ?? "")
        _maxScore = State(initialValue: existingQuestion.map { NSDecimalNumber(decimal: $0.maxScore).doubleValue } ?? 1.0)
        _explanation = State(initialValue: existingQuestion?.explanation ?? "")
        _points = State(initialValue: (existingQuestion?.points ?? []).map {
            EditablePoint(id: $0.id, text: $0.text, weight: NSDecimalNumber(decimal: $0.weight).doubleValue)
        })
    }
    
    var body: some View {
        NavigationStack {
            Form {
                if let errorMessage {
                    Section {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }
                }
                
                Section("Формулировка вопроса") {
                    TextEditor(text: $text)
                        .frame(minHeight: 100)
                    
                    Stepper("Максимальный балл: \(maxScore, specifier: "%.1f")", value: $maxScore, in: 0.5...20.0, step: 0.5)
                }
                
                Section("Эталонное пояснение для ИИ (необязательно)") {
                    TextEditor(text: $explanation)
                        .frame(minHeight: 70)
                }
                
                Section {
                    ForEach($points) { $point in
                        VStack(alignment: .leading, spacing: 6) {
                            TextField("Критерий / ключевой тезис ответа", text: $point.text)
                            Stepper("Вес пункта: \(point.weight, specifier: "%.1f")", value: $point.weight, in: 0.5...10.0, step: 0.5)
                                .font(.caption)
                        }
                        .padding(.vertical, 2)
                    }
                    .onDelete { offsets in
                        points.remove(atOffsets: offsets)
                    }
                    
                    Button {
                        points.append(EditablePoint(id: UUID(), text: "", weight: 1.0))
                    } label: {
                        Label("Добавить ключевой пункт", systemImage: "plus.circle")
                    }
                } header: {
                    Text("Ключевые пункты для ИИ-оценки")
                } footer: {
                    Text("ИИ проверяет наличие каждого ключевого пункта в ответе студента.")
                }
            }
            .navigationTitle(existingQuestion == nil ? "Новый вопрос" : "Редактирование вопроса")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Отмена") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button {
                        Task { await save() }
                    } label: {
                        if isSaving {
                            ProgressView()
                        } else {
                            Text("Сохранить").fontWeight(.semibold)
                        }
                    }
                    .disabled(isSaving || text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }
    
    private func save() async {
        isSaving = true
        errorMessage = nil
        let domainPoints = points.enumerated()
            .filter { !$0.element.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .map { idx, pt in
                QuestionPoint(
                    id: pt.id,
                    position: idx + 1,
                    text: pt.text.trimmingCharacters(in: .whitespacesAndNewlines),
                    quote: nil,
                    weight: Decimal(pt.weight)
                )
            }
        
        do {
            if let existing = existingQuestion {
                _ = try await RemoteAdminService.shared.updateQuestion(
                    subjectId: subjectId,
                    questionId: existing.id,
                    text: text,
                    type: existing.type,
                    maxScore: maxScore,
                    explanation: explanation.isEmpty ? nil : explanation,
                    points: domainPoints
                )
            } else {
                _ = try await RemoteAdminService.shared.createQuestion(
                    subjectId: subjectId,
                    text: text,
                    type: .open,
                    maxScore: maxScore,
                    explanation: explanation.isEmpty ? nil : explanation,
                    points: domainPoints
                )
            }
            onSaved()
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
        isSaving = false
    }
}
