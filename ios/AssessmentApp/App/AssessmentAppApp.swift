import SwiftUI

// Точка входа: показывает экран входа или основное приложение.
@main
struct AssessmentAppApp: App {
    @StateObject private var themeManager = ThemeManager()
    @StateObject private var voiceService = VoiceService()
    @StateObject private var authViewModel = AuthViewModel()
    
    // Собирает окно и раздаёт общие объекты окружения.
    var body: some Scene {
        WindowGroup {
            Group {
                if authViewModel.isAuthenticated {
                    ContentView()
                        .environmentObject(authViewModel)
                } else {
                    AuthView(authViewModel: authViewModel)
                }
            }
            .environmentObject(themeManager)
            .environmentObject(voiceService)
            .tint(themeManager.accentColor)
            .preferredColorScheme(themeManager.selectedScheme.colorScheme)
        }
    }
}
