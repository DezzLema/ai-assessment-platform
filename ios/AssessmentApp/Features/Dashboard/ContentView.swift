import SwiftUI

// Главный экран: админка для преподавателей, вкладки для студентов.
struct ContentView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @EnvironmentObject var authViewModel: AuthViewModel
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var dashboardVM = DashboardViewModel(subjectService: RemoteSubjectService.shared)
    // Стек навигации вне @State, чтобы переживать пересоздание представлений.
    @StateObject private var router = DashboardRouter()
    @SceneStorage("student.selectedTab") private var selectedTab = 0
    
    // Доступен ли преподавательский раздел.
    var canAccessManagement: Bool {
        let role = authViewModel.currentUser?.role
        return role == .teacher || role == .admin
    }
    
    // Админка или студенческие вкладки.
    var body: some View {
        Group {
            if canAccessManagement {
                // Преподаватель и админ сразу попадают в панель.
                AdminPanelView(authViewModel: authViewModel)
            } else {
                studentTabs
            }
        }
    }

    // Вкладки дисциплин и профиля.
    private var studentTabs: some View {
        TabView(selection: $selectedTab) {
            NavigationStack(path: $router.path) {
                Group {
                    if dashboardVM.isLoading && dashboardVM.subjects.isEmpty {
                        ProgressView("Загрузка...")
                    } else {
                        ScrollView {
                            VStack(alignment: .leading, spacing: 16) {
                                BrandHeaderBanner()
                                
                                if let error = dashboardVM.errorMessage {
                                    Text(error)
                                        .font(.footnote)
                                        .foregroundStyle(.red)
                                        .padding(12)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .brandCardStyle()
                                }
                                
                                if themeManager.currentBrand == .ritg {
                                    BrandSectionEyebrow(text: "Доступные направления оценки")
                                        .padding(.top, 4)
                                }
                                
                                if dashboardVM.subjects.isEmpty && !dashboardVM.isLoading {
                                    Text("Пока нет доступных дисциплин. Потяните вниз, чтобы обновить.")
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                        .padding(.top, 20)
                                }
                                
                                ForEach(Array(dashboardVM.subjects.enumerated()), id: \.element.id) { index, subject in
                                    NavigationLink(value: DashboardRoute.tests(subjectID: subject.id)) {
                                        if themeManager.currentBrand == .vtDepartment {
                                            UlstuModuleCardView(index: index + 1, subject: subject)
                                        } else {
                                            RitgModuleCardView(subject: subject)
                                        }
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding()
                        }
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(themeManager.backgroundColor)
                .navigationTitle(themeManager.currentBrand == .vtDepartment ? "Дисциплины" : "Аттестация")
                .refreshable {
                    await dashboardVM.loadSubjects()
                }
                .navigationDestination(for: DashboardRoute.self) { route in
                    destination(for: route)
                }
                .task {
                    await dashboardVM.loadSubjects()
                    await RemoteTestSessionService.shared.uploadPendingAttempts()
                }
                .onChange(of: scenePhase) { _, newPhase in
                    guard newPhase == .active else { return }
                    Task {
                        await RemoteTestSessionService.shared.uploadPendingAttempts()
                    }
                }
            }
            .tag(0)
            .tabItem {
                Label(themeManager.currentBrand == .vtDepartment ? "Дисциплины" : "Модули", systemImage: "checklist")
            }

            ProfileView(authViewModel: authViewModel)
                .tag(1)
                .tabItem {
                    Label("Профиль", systemImage: "person.crop.circle")
                }
        }
    }

    // Экран по маршруту.
    @ViewBuilder
    private func destination(for route: DashboardRoute) -> some View {
        switch route {
        case .tests(let subjectID):
            if let subject = dashboardVM.subjects.first(where: { $0.id == subjectID }) {
                SubjectTestsView(subject: subject)
            } else {
                ProgressView()
                    .task { await dashboardVM.loadSubjects() }
            }
        case .test(let subjectID, let assessmentID):
            if let subject = dashboardVM.subjects.first(where: { $0.id == subjectID }) {
                SubjectDetailView(subject: subject, assessmentID: assessmentID)
            } else {
                ProgressView()
                    .task { await dashboardVM.loadSubjects() }
            }
        }
    }
}

// Шапка с названием бренда.
private struct BrandHeaderBanner: View {
    @EnvironmentObject var themeManager: ThemeManager
    
    // Свой вид для каждого бренда.
    var body: some View {
        if themeManager.currentBrand == .ritg {
            VStack(alignment: .leading, spacing: 10) {
                Text("RUSSIAN IT GROUP • АТТЕСТАЦИЯ")
                    .font(.caption2.bold())
                    .tracking(1.0)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Color.white.opacity(0.12))
                    .foregroundStyle(.white)
                    .clipShape(Capsule())
                
                Text("Оценка технических компетенций специалистов")
                    .font(.headline)
                    .foregroundStyle(.white)
                
                Text("Выберите модуль для прохождения тестирования с ИИ-ассистентом РИТГ")
                    .font(.caption)
                    .foregroundStyle(Color.white.opacity(0.75))
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(18)
            .background(themeManager.darkBrandSurface)
            .clipShape(RoundedRectangle(cornerRadius: themeManager.cardCornerRadius))
        } else {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 6)
                        .fill(themeManager.accentColor)
                        .frame(width: 40, height: 40)
                    Image(systemName: "gearshape.2.fill")
                        .foregroundStyle(.white)
                }
                
                VStack(alignment: .leading, spacing: 2) {
                    Text("УлГТУ • Кафедра ВТ")
                        .font(.subheadline.bold())
                        .foregroundStyle(themeManager.accentColor)
                    Text("Система дистанционного тестирования")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
            }
            .padding(14)
            .brandCardStyle()
        }
    }
}

// Карточка дисциплины в стиле УлГТУ.
private struct UlstuModuleCardView: View {
    @EnvironmentObject var themeManager: ThemeManager
    let index: Int
    let subject: Subject
    
    // Название, описание, счётчики и срок.
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Rectangle()
                .fill(Color(red: 0.11, green: 0.77, blue: 0.91))
                .frame(height: 4)
            
            VStack(alignment: .leading, spacing: 4) {
                Text("\(index). \(subject.title)")
                    .font(.headline)
                    .foregroundStyle(themeManager.accentColor)
                    .multilineTextAlignment(.leading)
                
                Text(subject.description)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(themeManager.accentColor.opacity(0.08))
            
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 10) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 4)
                            .fill(Color(red: 0.55, green: 0.78, blue: 0.25))
                            .frame(width: 28, height: 28)
                        Image(systemName: "list.bullet.clipboard.fill")
                            .font(.caption.bold())
                            .foregroundStyle(.white)
                    }
                    
                    Text("Итоговый тест • \(subject.totalQuestions) вопр. (\(subject.timeLimitMinutes) мин)")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.primary)
                }
                
                HStack {
                    if let score = subject.bestScore {
                        HStack(spacing: 4) {
                            Image(systemName: "checkmark")
                                .font(.caption2.bold())
                            Text("Выполнено (\(score)%)")
                                .font(.caption.weight(.medium))
                        }
                        .foregroundStyle(Color(red: 0.28, green: 0.58, blue: 0.20))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .overlay(
                            RoundedRectangle(cornerRadius: 4)
                                .stroke(Color(red: 0.28, green: 0.58, blue: 0.20).opacity(0.6), lineWidth: 1)
                        )
                    } else {
                        Text("Доступно к прохождению")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .overlay(
                                RoundedRectangle(cornerRadius: 4)
                                    .stroke(Color(.systemGray4), lineWidth: 1)
                            )
                    }
                    
                    Spacer()
                    
                    if let deadline = subject.deadline {
                        Text("до \(deadline.formatted(date: .numeric, time: .omitted))")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }
            }
            .padding(14)
            .background(Color(.systemBackground))
        }
        .clipShape(RoundedRectangle(cornerRadius: 6))
        .overlay(
            RoundedRectangle(cornerRadius: 6)
                .stroke(Color(.systemGray4), lineWidth: 1)
        )
    }
}

// Карточка модуля в стиле РИТГ.
private struct RitgModuleCardView: View {
    @EnvironmentObject var themeManager: ThemeManager
    let subject: Subject
    
    // Название, балл, описание и параметры.
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .center, spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 12)
                        .fill(themeManager.softAccentTint)
                        .frame(width: 40, height: 40)
                    Image(systemName: "chevron.left.forwardslash.chevron.right")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(themeManager.accentColor)
                }
                
                Text(subject.title)
                    .font(.headline)
                    .multilineTextAlignment(.leading)
                
                Spacer()
                
                if let score = subject.bestScore {
                    Text("\(score)%")
                        .font(.caption.bold())
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(themeManager.softAccentTint)
                        .foregroundStyle(themeManager.accentColor)
                        .clipShape(Capsule())
                } else {
                    Text("Открыто")
                        .font(.caption.weight(.medium))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color(.systemGray5))
                        .foregroundStyle(.secondary)
                        .clipShape(Capsule())
                }
            }
            
            Text(subject.description)
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .lineLimit(2)
            
            HStack(spacing: 8) {
                TagBadge(icon: "clock", text: "\(subject.timeLimitMinutes) мин")
                TagBadge(icon: "questionmark.circle", text: "\(subject.totalQuestions) вопр.")
                Spacer()
                if let deadline = subject.deadline {
                    Text("до \(deadline.formatted(date: .numeric, time: .omitted))")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
        }
        .padding(16)
        .brandCardStyle()
    }
}

// Бейдж с иконкой и подписью.
private struct TagBadge: View {
    let icon: String
    let text: String
    
    // Иконка и текст в капсуле.
    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: icon)
            Text(text)
        }
        .font(.caption2.weight(.medium))
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(Color(.systemGray6))
        .foregroundStyle(.secondary)
        .clipShape(Capsule())
    }
}
