import SwiftUI

struct SubjectDetailView: View {
    @EnvironmentObject var themeManager: ThemeManager
    let subject: Subject
    
    @State private var materials: [StudyMaterial] = []
    @State private var isLoadingMaterials = false
    @State private var isStartingTest = false
    
    private let subjectService: SubjectServiceProtocol = MockAssessmentService.shared
    
    var isAvailableNow: Bool {
        let now = Date()
        if let start = subject.availableFrom, now < start { return false }
        if let end = subject.deadline, now > end { return false }
        return true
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
                    
                    if let deadline = subject.deadline {
                        HStack(spacing: 6) {
                            Image(systemName: "calendar.badge.clock")
                                .foregroundStyle(themeManager.accentColor)
                            Text("Срок сдачи до: \(deadline.formatted(date: .long, time: .shortened))")
                                .font(.caption.weight(.medium))
                        }
                        .padding(.top, 4)
                    }
                }
                .padding()
                .brandCardStyle()
                
                VStack(alignment: .leading, spacing: 12) {
                    Text("Материалы для подготовки")
                        .font(.headline)
                    
                    if isLoadingMaterials {
                        ProgressView()
                    } else if materials.isEmpty {
                        Text("Дополнительные материалы не прикреплены")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(materials) { item in
                            HStack(spacing: 12) {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 8)
                                        .fill(themeManager.accentColor)
                                        .frame(width: 36, height: 36)
                                    Image(systemName: "arrow.down.to.line")
                                        .font(.caption.bold())
                                        .foregroundStyle(.white)
                                }
                                
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(item.title)
                                        .font(.subheadline.weight(.medium))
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
                    }
                }
                
                Button {
                    isStartingTest = true
                } label: {
                    HStack {
                        Image(systemName: "play.fill")
                        Text(isAvailableNow ? (themeManager.currentBrand == .vtDepartment ? "Начать тестирование" : "Начать аттестацию") : "Тестирование недоступно")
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
            isLoadingMaterials = true
            materials = (try? await subjectService.fetchMaterials(for: subject.id)) ?? []
            isLoadingMaterials = false
        }
        .fullScreenCover(isPresented: $isStartingTest) {
            TestSessionView(subject: subject)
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
