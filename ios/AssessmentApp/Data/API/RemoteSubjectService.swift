import Foundation
import SwiftData

// Предметы, вопросы и материалы с сервера, плюс кэш в SwiftData.
final class RemoteSubjectService: SubjectServiceProtocol {
    static let shared = RemoteSubjectService()
    private let api = APIClient.shared
    private let localDB = LocalDatabaseManager.shared
    
    // Кэш вопросов из bootstrap.
    private var cachedQuestionsBySubject: [UUID: [TestQuestion]] = [:]
    // Банк вопросов теста, ключ — предмет и тест.
    private var cachedQuestionsByAssessment: [String: [TestQuestion]] = [:]

    // Ключ кэша вопросов для теста.
    private func assessmentCacheKey(subjectId: UUID, assessmentId: UUID?) -> String {
        "\(subjectId.uuidString.lowercased()):\(assessmentId?.uuidString.lowercased() ?? "legacy")"
    }
    
    // Предметы через bootstrap.
    func fetchSubjects() async throws -> [Subject] {
        do {
            let response: APIEnvelope<BootstrapDto> = try await api.request(
                endpoint: "/api/mobile/bootstrap",
                method: .get,
                requiresAuth: true
            )
            
            let bootstrap = response.data
            let directions = (bootstrap.directions ?? []).map { $0.toDomain() }
            
            // Сохраняем профиль и направления.
            let domainUser = bootstrap.user.toDomain(fallbackDirections: directions)
            await MainActor.run {
                try? localDB.context.delete(model: CachedUserEntity.self)
                localDB.context.insert(CachedUserEntity(from: domainUser))
                
                try? localDB.context.delete(model: CachedDirectionEntity.self)
                for dir in directions {
                    localDB.context.insert(CachedDirectionEntity(from: dir))
                }
            }
            
            // История попыток нужна для счётчиков и лучшего результата.
            let attemptsResponse: APIEnvelope<[AttemptDto]>? = try? await api.request(
                endpoint: "/api/mobile/attempts",
                method: .get,
                requiresAuth: true
            )
            let userAttempts = attemptsResponse?.data ?? []
            
            // Назначение evaluation даёт модель и промпт по умолчанию.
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
                
                var subject = dto.toDomain(
                    defaultModel: defaultModel,
                    defaultPrompt: defaultPrompt,
                    completedAttempts: completedCount,
                    bestScore: bestPct
                )
                // Раскладываем попытки по тестам для счётчиков и лучшего результата.
                if !subject.assessments.isEmpty {
                    for index in subject.assessments.indices {
                        let assessment = subject.assessments[index]
                        let assessmentAttempts = subjectAttempts.filter { attempt in
                            guard let attemptAssessmentId = attempt.assessmentId?.lowercased() else {
                                return assessment.isDefault
                            }
                            return attemptAssessmentId == assessment.id.uuidString.lowercased()
                        }
                        subject.assessments[index].completedAttempts = assessmentAttempts.count
                        subject.assessments[index].bestScore = assessmentAttempts
                            .compactMap { $0.percent }
                            .map { Int($0.rounded()) }
                            .max()
                    }
                }
                domainSubjects.append(subject)
                
                // Сохраняем вопросы предмета для старта теста.
                if let qDtos = dto.questions {
                    let mappedQuestions = qDtos.enumerated().map { idx, qDto in
                        qDto.toDomain(number: idx + 1)
                    }
                    cachedQuestionsBySubject[subjectUUID] = mappedQuestions
                    // Вопросы из bootstrap кэшируем и по тестам.
                    let grouped = Dictionary(grouping: mappedQuestions, by: { $0.assessmentId })
                    for (assessmentId, questions) in grouped {
                        cachedQuestionsByAssessment[
                            assessmentCacheKey(subjectId: subjectUUID, assessmentId: assessmentId)
                        ] = questions
                    }
                }
            }
            
            // Обновляем кэш предметов.
            await MainActor.run {
                try? localDB.context.delete(model: CachedSubjectEntity.self)
                for subj in domainSubjects {
                    localDB.context.insert(CachedSubjectEntity(from: subj))
                }
                try? localDB.context.save()
            }
            
            return domainSubjects
        } catch {
            // Без сети отдаём кэш.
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
    
    // Вопросы предмета из кэша.
    func cachedQuestions(for subjectId: UUID) -> [TestQuestion]? {
        cachedQuestionsBySubject[subjectId]
    }

    // Вопросы теста из кэша.
    func cachedQuestions(for subjectId: UUID, assessmentId: UUID?) -> [TestQuestion]? {
        if let questions = cachedQuestionsByAssessment[
            assessmentCacheKey(subjectId: subjectId, assessmentId: assessmentId)
        ] {
            return questions
        }
        // Общий кэш без привязки к тесту подмешиваем только к legacy-запросу.
        guard assessmentId == nil else { return nil }
        return cachedQuestionsBySubject[subjectId]
    }
    
    // Вопросы предмета для студента: только активные и опубликованные.
    func fetchSubjectQuestions(for subjectId: UUID, assessmentId: UUID? = nil) async throws -> [TestQuestion] {
        let queryItems = assessmentId.map {
            [URLQueryItem(name: "assessment_id", value: $0.uuidString.lowercased())]
        }
        let response: APIEnvelope<[QuestionDto]> = try await api.request(
            endpoint: "/api/mobile/subjects/\(subjectId.uuidString.lowercased())/questions",
            method: .get,
            queryItems: queryItems,
            requiresAuth: true
        )
        let questions = response.data.enumerated().map { idx, dto in
            dto.toDomain(number: idx + 1)
        }
        cachedQuestionsByAssessment[
            assessmentCacheKey(subjectId: subjectId, assessmentId: assessmentId)
        ] = questions
        return questions
    }
    
    // Материалы предмета.
    func fetchMaterials(for subjectId: UUID) async throws -> [StudyMaterial] {
        try await fetchMaterials(for: subjectId, assessmentId: nil)
    }

    // Материалы предмета или теста.
    func fetchMaterials(for subjectId: UUID, assessmentId: UUID? = nil) async throws -> [StudyMaterial] {
        // Один маршрут для студентов и менеджеров.
        let queryItems = assessmentId.map {
            [URLQueryItem(name: "assessment_id", value: $0.uuidString.lowercased())]
        }
        let response: APIEnvelope<[MaterialDto]> = try await api.request(
            endpoint: "/api/mobile/subjects/\(subjectId.uuidString.lowercased())/materials",
            method: .get,
            queryItems: queryItems,
            requiresAuth: true
        )
        return response.data.map { $0.toStudyMaterial() }
    }
    
    // Скачивает файл материала во временную папку.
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
