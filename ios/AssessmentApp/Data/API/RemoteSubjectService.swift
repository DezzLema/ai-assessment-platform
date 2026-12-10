import Foundation
import SwiftData

final class RemoteSubjectService: SubjectServiceProtocol {
    static let shared = RemoteSubjectService()
    private let api = APIClient.shared
    private let localDB = LocalDatabaseManager.shared
    
    // Кэш вопросов по предметам, полученных из /api/mobile/bootstrap
    private var cachedQuestionsBySubject: [UUID: [TestQuestion]] = [:]
    
    // MARK: - Загрузка предметов, направлений и статистики через /api/mobile/bootstrap
    
    func fetchSubjects() async throws -> [Subject] {
        do {
            let response: APIEnvelope<BootstrapDto> = try await api.request(
                endpoint: "/api/mobile/bootstrap",
                method: .get,
                requiresAuth: true
            )
            
            let bootstrap = response.data
            let directions = (bootstrap.directions ?? []).map { $0.toDomain() }
            
            // Сохраняем актуального пользователя и направления в SwiftData
            let domainUser = bootstrap.user.toDomain(fallbackDirections: directions)
            await MainActor.run {
                try? localDB.context.delete(model: CachedUserEntity.self)
                localDB.context.insert(CachedUserEntity(from: domainUser))
                
                try? localDB.context.delete(model: CachedDirectionEntity.self)
                for dir in directions {
                    localDB.context.insert(CachedDirectionEntity(from: dir))
                }
            }
            
            // Подтягиваем историю попыток пользователя, чтобы вычислить completedAttempts и bestScore
            let attemptsResponse: APIEnvelope<[AttemptDto]>? = try? await api.request(
                endpoint: "/api/mobile/attempts",
                method: .get,
                requiresAuth: true
            )
            let userAttempts = attemptsResponse?.data ?? []
            
            // Backend хранит назначения как generation / evaluation (не "grading").
            let defaultModel = bootstrap.ai?.settings?.first(where: { $0.purpose == "evaluation" })?.modelCode
                ?? bootstrap.ai?.models?.first?.code
                ?? ""
            let defaultPrompt = bootstrap.ai?.prompts?.first(where: { $0.purpose == "evaluation" })?.body ?? ""
            
            var domainSubjects: [Subject] = []
            for dto in bootstrap.subjects ?? [] {
                let subjectUUID = UUID(uuidString: dto.id) ?? UUID()
                let subjectAttempts = userAttempts.filter {
                    $0.subjectId?.lowercased() == dto.id.lowercased()
                }
                let completedCount = subjectAttempts.count
                let bestPct = subjectAttempts
                    .compactMap { $0.percent }
                    .map { Int($0.rounded()) }
                    .max()
                
                let subject = dto.toDomain(
                    defaultModel: defaultModel,
                    defaultPrompt: defaultPrompt,
                    completedAttempts: completedCount,
                    bestScore: bestPct
                )
                domainSubjects.append(subject)
                
                // Сохраняем вопросы предмета для старта тестирования
                if let qDtos = dto.questions {
                    let mappedQuestions = qDtos.enumerated().map { idx, qDto in
                        qDto.toDomain(number: idx + 1)
                    }
                    cachedQuestionsBySubject[subjectUUID] = mappedQuestions
                }
            }
            
            // Обновляем локальный кэш предметов в SwiftData
            await MainActor.run {
                try? localDB.context.delete(model: CachedSubjectEntity.self)
                for subj in domainSubjects {
                    localDB.context.insert(CachedSubjectEntity(from: subj))
                }
                try? localDB.context.save()
            }
            
            return domainSubjects
        } catch {
            // При отсутствии сети возвращаем кэш из SwiftData
            let cachedSubjects = await MainActor.run { () -> [Subject] in
                let descriptor = FetchDescriptor<CachedSubjectEntity>(sortBy: [SortDescriptor(\.title)])
                return (try? localDB.context.fetch(descriptor).map { $0.toDomain() }) ?? []
            }
            if !cachedSubjects.isEmpty {
                return cachedSubjects
            }
            throw error
        }
    }
    
    func cachedQuestions(for subjectId: UUID) -> [TestQuestion]? {
        cachedQuestionsBySubject[subjectId]
    }
    
    // MARK: - Банк вопросов предмета для студента
    //
    // `GET /api/mobile/subjects/{id}/questions` отдаёт только активные вопросы
    // доступного (опубликованного) предмета и не требует роли менеджера.
    func fetchSubjectQuestions(for subjectId: UUID) async throws -> [TestQuestion] {
        let response: APIEnvelope<[QuestionDto]> = try await api.request(
            endpoint: "/api/mobile/subjects/\(subjectId.uuidString.lowercased())/questions",
            method: .get,
            requiresAuth: true
        )
        return response.data.enumerated().map { idx, dto in
            dto.toDomain(number: idx + 1)
        }
    }
    
    // MARK: - Материалы предмета (метаданные и скачивание файла)
    
    func fetchMaterials(for subjectId: UUID) async throws -> [StudyMaterial] {
        // Единый маршрут для студентов и менеджеров: студенту он отдаёт материалы
        // только опубликованного и активного предмета, менеджеру — любые
        // (docs/exam-flow.md §5.4). Менеджерский /admin/... больше не нужен.
        let response: APIEnvelope<[MaterialDto]> = try await api.request(
            endpoint: "/api/mobile/subjects/\(subjectId.uuidString.lowercased())/materials",
            method: .get,
            requiresAuth: true
        )
        return response.data.map { $0.toStudyMaterial() }
    }
    
    func downloadMaterialToTempFile(_ material: StudyMaterial) async throws -> URL {
        let endpoint = material.urlString.hasPrefix("http")
            ? "/api/mobile/materials/\(material.id.uuidString.lowercased())/download"
            : material.urlString
        
        let (data, suggestedName) = try await api.downloadFile(endpoint: endpoint)
        let fileName = suggestedName ?? material.title
        let safeName = fileName.replacingOccurrences(of: "/", with: "_")
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent(safeName)
        try data.write(to: tempURL, options: .atomic)
        return tempURL
    }
}
