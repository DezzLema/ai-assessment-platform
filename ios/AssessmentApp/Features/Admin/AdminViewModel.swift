import Foundation
import Combine

@MainActor
final class AdminViewModel: ObservableObject {
    @Published var subjects: [Subject] = []
    @Published var availableModels: [String] = []
    @Published var aiPrompts: [PromptDto] = []
    @Published var selectedGradingModelCode: String = ""
    @Published var activeGradingPromptCode: String = ""
    @Published var activeGradingPromptBody: String = ""
    
    @Published var studentResults: [StudentAttemptRecord] = []
    @Published var users: [UserProfile] = []
    @Published var isLoading = false
    @Published var errorMessage: String?
    
    private let adminService = RemoteAdminService.shared
    private let subjectService = RemoteSubjectService.shared
    
    /// `includeAi` включается только для администратора: раздел ИИ
    /// преподавателю недоступен, и запрос настроек получает 403.
    func loadAllData(includeUsers: Bool = true, includeAi: Bool = true) async {
        isLoading = true
        errorMessage = nil
        
        do {
            subjects = try await subjectService.fetchSubjects()
            // Отказ по попыткам не должен скрывать остальные разделы админки.
            studentResults = (try? await adminService.fetchStudentResults(subjectId: nil)) ?? []
            
            if includeAi, let aiConfig = try? await adminService.fetchAiConfiguration() {
                let models = (aiConfig.models ?? [])
                    .filter { $0.isActive ?? true }
                    .map { $0.code }
                availableModels = models
                aiPrompts = aiConfig.prompts ?? []
                
                // Назначения в API: generation / evaluation (промпт проверки — evaluation).
                if let gradingSetting = aiConfig.settings?.first(where: { $0.purpose == "evaluation" }) {
                    selectedGradingModelCode = gradingSetting.modelCode
                } else if let firstModel = models.first {
                    selectedGradingModelCode = firstModel
                }
                
                if let gradingPrompt = aiPrompts.first(where: { $0.purpose == "evaluation" }) ?? aiPrompts.first {
                    activeGradingPromptCode = gradingPrompt.code
                    activeGradingPromptBody = gradingPrompt.body ?? ""
                }
            }
            
            if includeUsers {
                users = (try? await adminService.fetchAllUsers()) ?? []
            }
        } catch {
            errorMessage = error.localizedDescription
        }
        
        isLoading = false
    }
    
    func saveSubjectSettings(_ updated: Subject) async {
        errorMessage = nil
        do {
            try await adminService.updateSubjectSettings(updated)
            
            if !updated.selectedModel.isEmpty {
                try? await adminService.updateAiModelSetting(purpose: "evaluation", modelCode: updated.selectedModel)
            }
            if !activeGradingPromptCode.isEmpty, !updated.systemPrompt.isEmpty {
                try? await adminService.updatePromptBody(code: activeGradingPromptCode, bodyText: updated.systemPrompt)
            }
            
            if let idx = subjects.firstIndex(where: { $0.id == updated.id }) {
                subjects[idx] = updated
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }
    
    func createSubject(title: String, description: String) async {
        errorMessage = nil
        do {
            let created = try await adminService.createSubject(title: title, description: description)
            subjects.append(created)
        } catch {
            errorMessage = error.localizedDescription
        }
    }
    
    func deleteSubject(at offsets: IndexSet) async {
        for idx in offsets {
            let subj = subjects[idx]
            do {
                try await adminService.deleteSubject(subjectId: subj.id)
                subjects.remove(at: idx)
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }
    
    func fetchMaterials(for subjectId: UUID) async -> [StudyMaterial] {
        (try? await subjectService.fetchMaterials(for: subjectId)) ?? []
    }
    
    func uploadMaterialFile(subjectId: UUID, fileURL: URL) async throws -> StudyMaterial {
        try await adminService.uploadMaterialFile(subjectId: subjectId, fileURL: fileURL)
    }
    
    func deleteMaterial(materialId: UUID) async throws {
        try await adminService.deleteMaterial(materialId: materialId)
    }
    
    /// Скачивание материала во временный файл для предпросмотра/шаринга.
    func downloadMaterial(_ material: StudyMaterial) async throws -> URL {
        try await subjectService.downloadMaterialToTempFile(material)
    }
    
    func addUser(fullName: String, email: String, password: String, directionId: UUID?, role: UserRole) async {
        errorMessage = nil
        do {
            let user = try await adminService.createUserWithPassword(
                fullName: fullName,
                email: email,
                password: password,
                directionId: directionId,
                role: role
            )
            users.append(user)
        } catch {
            errorMessage = error.localizedDescription
        }
    }
    
    func deleteUser(at offsets: IndexSet) async {
        for idx in offsets {
            let user = users[idx]
            do {
                try await adminService.deleteUser(userId: user.id)
                users.remove(at: idx)
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }
}
