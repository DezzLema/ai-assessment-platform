import SwiftUI

struct SubjectDetailView: View {
    @EnvironmentObject var themeManager: ThemeManager
    let subject: Subject
    
    @State private var materials: [StudyMaterial] = []
    @State private var isLoadingMaterials = false
    @State private var downloadingMaterialId: UUID?
    @State private var downloadedFileURL: URL?
    @State private var downloadError: String?
    @State private var isStartingTest = false
    
    private let subjectService = RemoteSubjectService.shared
    
    var hasAttemptsLeft: Bool {
        guard let max = subject.maxAttempts else { return true }
        return subject.completedAttempts < max
    }
    
    var isAvailableNow: Bool {
        let now = Date()
        if subject.status != .published { return false }
        if let start = subject.availableFrom, now < start { return false }
        if let end = subject.deadline, now > end { return false }
        return hasAttemptsLeft
    }
    
    var unavailableReason: String {
        let now = Date()
        if let start = subject.availableFrom, now < start {
            return "Откроется \(start.formatted(date: .abbreviated, time: .shortened))"
        }
        if let end = subject.deadline, now > end {
            return "Срок сдачи истёк"
        }
        if !hasAttemptsLeft {
            return "Исчерпан лимит попыток (\(subject.completedAttempts)/\(subject.maxAttempts ?? 0))"
        }
        return "Тестирование недоступно"
    }
    
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                VStack(alignment: .leading, spacing: 10) {
                    Text(subject.title)
                        .font(.title2.bold())
                    
                    Text(subject.description)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                    
                    Divider()
                        .padding(.vertical, 4)
                    
                    HStack {
                        InfoPill(title: "Лимит времени", value: "\(subject.timeLimitMinutes) мин", icon: "timer")
                        Spacer()
                        InfoPill(title: "Вопросов", value: "\(subject.totalQuestions)", icon: "list.number")
                        Spacer()
                        InfoPill(title: "Лучший балл", value: subject.bestScore != nil ? "\(subject.bestScore!)%" : "—", icon: "chart.bar")
                    }
                    
                    if let max = subject.maxAttempts {
                        HStack(spacing: 6) {
                            Image(systemName: "arrow.counterclockwise")
                                .foregroundStyle(themeManager.accentColor)
                            Text("Использовано попыток: \(subject.completedAttempts) из \(max)")
                                .font(.caption.weight(.medium))
                        }
                        .padding(.top, 2)
                    }
                    
                    if let deadline = subject.deadline {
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
                                Task {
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
        .task {
            await loadMaterials()
        }
        .refreshable {
            await loadMaterials()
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
            TestSessionView(subject: subject)
        }
    }
    
    private func loadMaterials() async {
        isLoadingMaterials = true
        materials = (try? await subjectService.fetchMaterials(for: subject.id)) ?? []
        isLoadingMaterials = false
    }

    private func downloadAndOpen(_ material: StudyMaterial) async {
        downloadingMaterialId = material.id
        downloadError = nil
        do {
            let localURL = try await subjectService.downloadMaterialToTempFile(material)
            downloadedFileURL = localURL
        } catch {
            downloadError = error.localizedDescription
        }
        downloadingMaterialId = nil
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
