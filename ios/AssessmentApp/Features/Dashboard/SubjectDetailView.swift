import SwiftUI

struct SubjectDetailView: View {
    @EnvironmentObject var themeManager: ThemeManager
    let subject: Subject
    
    @State private var liveSubject: Subject
    @State private var materials: [StudyMaterial] = []
    @State private var isLoadingMaterials = false
    @State private var downloadingMaterialId: UUID?
    @State private var downloadedFileURL: URL?
    @State private var downloadError: String?
    @State private var downloadTask: Task<Void, Never>?
    @State private var isStartingTest = false
    @State private var selectedAssessmentId: UUID?
    
    private let subjectService = RemoteSubjectService.shared

    init(subject: Subject) {
        self.subject = subject
        _liveSubject = State(initialValue: subject)
    }

    /// Студенту доступны только опубликованные тесты. Если расширенный
    /// контракт не пришёл (assessments пуст), работаем по legacy-настройкам
    /// предмета.
    private var availableAssessments: [Assessment] {
        liveSubject.assessments.filter { $0.status == .published }
    }

    private var selectedAssessment: Assessment? {
        guard !liveSubject.assessments.isEmpty else { return nil }
        if let selectedAssessmentId,
           let selected = availableAssessments.first(where: { $0.id == selectedAssessmentId }) {
            return selected
        }
        return availableAssessments.first(where: \.isDefault)
            ?? availableAssessments.first
    }

    private var activeSubject: Subject {
        guard let selectedAssessment else { return liveSubject }
        return liveSubject.scoped(to: selectedAssessment)
    }

    private var hasAvailableTest: Bool {
        liveSubject.assessments.isEmpty || selectedAssessment != nil
    }
    
    var hasAttemptsLeft: Bool {
        guard let max = activeSubject.maxAttempts else { return true }
        return activeSubject.completedAttempts < max
    }
    
    var isAvailableNow: Bool {
        let now = Date()
        guard hasAvailableTest else { return false }
        if activeSubject.status != .published { return false }
        if let start = activeSubject.availableFrom, now < start { return false }
        if let end = activeSubject.deadline, now > end { return false }
        return hasAttemptsLeft
    }
    
    var unavailableReason: String {
        let now = Date()
        guard hasAvailableTest else { return "Нет доступных тестов" }
        if let start = activeSubject.availableFrom, now < start {
            return "Откроется \(start.formatted(date: .abbreviated, time: .shortened))"
        }
        if let end = activeSubject.deadline, now > end {
            return "Срок сдачи истёк"
        }
        if !hasAttemptsLeft {
            return "Исчерпан лимит попыток (\(activeSubject.completedAttempts)/\(activeSubject.maxAttempts ?? 0))"
        }
        return "Тестирование недоступно"
    }
    
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if !liveSubject.assessments.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Тест")
                            .font(.headline)
                        if availableAssessments.isEmpty {
                            Text("Опубликованных тестов пока нет")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        } else {
                            Picker("Тест", selection: Binding(
                                get: { selectedAssessment?.id ?? availableAssessments[0].id },
                                set: { selectedAssessmentId = $0 }
                            )) {
                                ForEach(availableAssessments) { assessment in
                                    Text(assessment.name).tag(assessment.id)
                                }
                            }
                            .pickerStyle(.menu)
                            .tint(themeManager.accentColor)
                            if let selectedAssessment {
                                Text("Время: \(selectedAssessment.durationMinutes) мин · вопросов: \(selectedAssessment.questionsCount)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                    .padding()
                    .brandCardStyle()
                }

                VStack(alignment: .leading, spacing: 10) {
                    Text(liveSubject.title)
                        .font(.title2.bold())
                    
                    Text(liveSubject.description)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                    
                    Divider()
                        .padding(.vertical, 4)
                    
                    HStack {
                        InfoPill(title: "Лимит времени", value: "\(activeSubject.timeLimitMinutes) мин", icon: "timer")
                        Spacer()
                        InfoPill(title: "Вопросов", value: "\(activeSubject.totalQuestions)", icon: "list.number")
                        Spacer()
                        InfoPill(title: "Лучший балл", value: activeSubject.bestScore != nil ? "\(activeSubject.bestScore!)%" : "—", icon: "chart.bar")
                    }
                    
                    if let max = activeSubject.maxAttempts {
                        HStack(spacing: 6) {
                            Image(systemName: "arrow.counterclockwise")
                                .foregroundStyle(themeManager.accentColor)
                            Text("Использовано попыток: \(activeSubject.completedAttempts) из \(max)")
                                .font(.caption.weight(.medium))
                        }
                        .padding(.top, 2)
                    }
                    
                    if let deadline = activeSubject.deadline {
                        HStack(spacing: 6) {
                            Image(systemName: "calendar.badge.clock")
                                .foregroundStyle(themeManager.accentColor)
                            Text("Срок сдачи до: \(deadline.formatted(date: .long, time: .shortened))")
                                .font(.caption.weight(.medium))
                        }
                        .padding(.top, 2)
                    }
                }
                .padding()
                .brandCardStyle()
                
                VStack(alignment: .leading, spacing: 12) {
                    Text("Материалы для подготовки")
                        .font(.headline)
                    
                    if let downloadError {
                        Text(downloadError)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }
                    
                    if isLoadingMaterials {
                        ProgressView()
                    } else if materials.isEmpty {
                        Text("Дополнительные материалы не прикреплены")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(materials) { item in
                            Button {
                                downloadTask?.cancel()
                                downloadTask = Task {
                                    await downloadAndOpen(item)
                                }
                            } label: {
                                HStack(spacing: 12) {
                                    ZStack {
                                        RoundedRectangle(cornerRadius: 8)
                                            .fill(themeManager.accentColor)
                                            .frame(width: 36, height: 36)
                                        if downloadingMaterialId == item.id {
                                            ProgressView().tint(.white)
                                        } else {
                                            Image(systemName: "arrow.down.to.line")
                                                .font(.caption.bold())
                                                .foregroundStyle(.white)
                                        }
                                    }
                                    
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(item.title)
                                            .font(.subheadline.weight(.medium))
                                            .foregroundStyle(.primary)
                                            .multilineTextAlignment(.leading)
                                        Text(item.fileType)
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    Image(systemName: "chevron.right")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                .padding(12)
                                .brandCardStyle()
                            }
                            .buttonStyle(.plain)
                            .disabled(downloadingMaterialId != nil)
                        }
                    }
                }
                
                Button {
                    isStartingTest = true
                } label: {
                    HStack {
                        Image(systemName: "play.fill")
                        Text(isAvailableNow ? (themeManager.currentBrand == .vtDepartment ? "Начать тестирование" : "Начать аттестацию") : unavailableReason)
                            .fontWeight(.semibold)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 16)
                }
                .buttonStyle(BrandPrimaryButtonStyle(isDisabled: !isAvailableNow))
                .disabled(!isAvailableNow)
                .padding(.top, 8)
            }
            .padding()
        }
        .background(themeManager.backgroundColor)
        .navigationTitle(themeManager.currentBrand == .vtDepartment ? "О дисциплине" : "О модуле")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: selectedAssessment?.id) {
            resetDownloadState()
            await loadMaterials()
        }
        .task {
            await refreshSubject()
        }
        .refreshable {
            await refreshSubject()
            await loadMaterials()
        }
        .onChange(of: isStartingTest) { _, isPresented in
            guard !isPresented else { return }
            Task { await refreshSubject() }
        }
        .onDisappear {
            downloadTask?.cancel()
            downloadTask = nil
        }
        .sheet(isPresented: Binding(
            get: { downloadedFileURL != nil },
            set: { if !$0 { downloadedFileURL = nil } }
        )) {
            if let fileURL = downloadedFileURL {
                ActivityShareSheet(items: [fileURL])
            }
        }
        .fullScreenCover(isPresented: $isStartingTest) {
            TestSessionView(subject: activeSubject)
        }
    }
    
    private func loadMaterials() async {
        guard hasAvailableTest else {
            materials = []
            return
        }
        isLoadingMaterials = true
        materials = (try? await subjectService.fetchMaterials(
            for: activeSubject.id,
            assessmentId: activeSubject.assessmentId
        )) ?? []
        isLoadingMaterials = false
    }

    /// После прохождения теста обновляем счётчики попыток и список тестов,
    /// чтобы лимит и лучший результат на экране дисциплины были актуальны.
    private func refreshSubject() async {
        guard let subjects = try? await subjectService.fetchSubjects(),
              let updated = subjects.first(where: { $0.id == liveSubject.id }) else {
            return
        }
        liveSubject = updated
        if let selectedAssessmentId,
           !updated.assessments.contains(where: {
               $0.id == selectedAssessmentId && $0.status == .published
           }) {
            self.selectedAssessmentId = nil
        }
    }

    private func resetDownloadState() {
        downloadTask?.cancel()
        downloadTask = nil
        downloadedFileURL = nil
        downloadError = nil
        downloadingMaterialId = nil
    }

    private func downloadAndOpen(_ material: StudyMaterial) async {
        downloadingMaterialId = material.id
        downloadError = nil
        do {
            let localURL = try await subjectService.downloadMaterialToTempFile(material)
            guard !Task.isCancelled else { return }
            downloadedFileURL = localURL
        } catch {
            guard !Task.isCancelled else { return }
            downloadError = error.localizedDescription
        }
        if !Task.isCancelled {
            downloadingMaterialId = nil
        }
    }
}

private struct InfoPill: View {
    @EnvironmentObject var themeManager: ThemeManager
    let title: String
    let value: String
    let icon: String
    
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .foregroundStyle(themeManager.accentColor)
                Text(title)
            }
            .font(.caption2)
            .foregroundStyle(.secondary)
            
            Text(value)
                .font(.subheadline.bold())
        }
    }
}

/// Системный share sheet для скачанного материала. Общий для экрана дисциплины
/// (студент) и админ-панели (предпросмотр материала преподавателем).
struct ActivityShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    
    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
