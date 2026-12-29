import Foundation
import Combine

@MainActor
final class DashboardViewModel: ObservableObject {
    @Published var subjects: [Subject] = []
    @Published var materials: [StudyMaterial] = []
    @Published var isLoading = false
    @Published var errorMessage: String?
    
    private let subjectService: SubjectServiceProtocol
    
    init(subjectService: SubjectServiceProtocol = RemoteSubjectService.shared) {
        self.subjectService = subjectService
    }
    
    // Загружает список предметов.
    func loadSubjects() async {
        isLoading = true
        errorMessage = nil
        do {
            subjects = try await subjectService.fetchSubjects()
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
    
    // Загружает материалы предмета, при ошибке оставляет пустой список.
    func loadMaterials(for subjectId: UUID) async {
        do {
            materials = try await subjectService.fetchMaterials(for: subjectId)
        } catch {
            materials = []
        }
    }
}
