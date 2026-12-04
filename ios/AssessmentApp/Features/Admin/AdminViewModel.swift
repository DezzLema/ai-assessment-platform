import Foundation
import SwiftUI
import Combine

@MainActor
final class AdminViewModel: ObservableObject {
    @Published var subjects: [Subject] = []
    @Published var availableModels: [String] = []
    @Published var studentResults: [StudentAttemptRecord] = []
    @Published var users: [UserProfile] = []
    @Published var isLoading = false
    
    private let adminService: AdminServiceProtocol
    private let subjectService: SubjectServiceProtocol
    
    init(
        adminService: AdminServiceProtocol = MockAssessmentService.shared,
        subjectService: SubjectServiceProtocol = MockAssessmentService.shared
    ) {
        self.adminService = adminService
        self.subjectService = subjectService
    }
    
    func loadAllData() async {
        isLoading = true
        async let fetchedSubjects = subjectService.fetchSubjects()
        async let fetchedModels = adminService.fetchAvailableModels()
        async let fetchedResults = adminService.fetchStudentResults(subjectId: nil)
        async let fetchedUsers = adminService.fetchAllUsers()
        
        subjects = (try? await fetchedSubjects) ?? []
        availableModels = (try? await fetchedModels) ?? []
        studentResults = (try? await fetchedResults) ?? []
        users = (try? await fetchedUsers) ?? []
        isLoading = false
    }
    
    func saveSubjectSettings(_ subject: Subject) async {
        try? await adminService.updateSubjectSettings(subject)
        if let idx = subjects.firstIndex(where: { $0.id == subject.id }) {
            subjects[idx] = subject
        }
    }
    
    func createSubject(title: String, description: String) async {
        guard !title.isEmpty else { return }
        if let created = try? await adminService.createSubject(title: title, description: description) {
            subjects.append(created)
        }
    }
    
    func deleteSubject(at offsets: IndexSet) async {
        for index in offsets {
            let subject = subjects[index]
            try? await adminService.deleteSubject(subjectId: subject.id)
        }
        subjects.remove(atOffsets: offsets)
    }
    
    func addUser(fullName: String, email: String, direction: String, role: UserRole) async {
        guard !fullName.isEmpty, !email.isEmpty else { return }
        if let newUser = try? await adminService.addUser(fullName: fullName, email: email, direction: direction, role: role) {
            users.append(newUser)
        }
    }
    
    func deleteUser(at offsets: IndexSet) async {
        for index in offsets {
            let user = users[index]
            try? await adminService.deleteUser(userId: user.id)
        }
        users.remove(atOffsets: offsets)
    }
}
