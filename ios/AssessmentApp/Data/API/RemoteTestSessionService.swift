import Foundation
import SwiftData

final class RemoteTestSessionService: TestSessionServiceProtocol {
    static let shared = RemoteTestSessionService()
    private let api = APIClient.shared
    private let subjectService = RemoteSubjectService.shared
    private let localDB = LocalDatabaseManager.shared

    // MARK: - Локальный старт и восстановление попытки

    func startTest(subject: Subject) async throws -> StartedTestSession {
        guard let cachedSubject = localDB.fetchCachedSubject(withId: subject.id) else {
            throw Self.error("Тест не найден")
        }
        guard let user = localDB.fetchCurrentUserProfile() else {
            throw Self.error("Пользователь не найден")
        }
        let cachedDomain = cachedSubject.toDomain()
        // Выбранный тест мог прийти из свежего bootstrap, а кэш мог быть
        // сохранён до появления assessments. Объединяем оба источника:
        // описание из свежего bootstrap важнее, а тесты, которых там нет,
        // остаются доступными из кэша.
        let freshByID = Dictionary(
            subject.assessments.map { ($0.id, $0) },
            uniquingKeysWith: { _, fresh in fresh }
        )
        var assessments = cachedDomain.assessments.map { freshByID[$0.id] ?? $0 }
        let cachedIDs = Set(assessments.map(\.id))
        assessments.append(contentsOf: subject.assessments.filter { !cachedIDs.contains($0.id) })

        let requestedAssessmentID = subject.assessmentId
            ?? assessments.first(where: \.isDefault)?.id
            ?? assessments.first?.id
        let selectedAssessment = requestedAssessmentID.flatMap { selectedId in
            assessments.first(where: { $0.id == selectedId })
        }
        // Если сервер уже прислал список тестов, но выбранного в нём нет,
        // это устаревший выбор. Не подменяем его молча первым тестом.
        if let requestedAssessmentID, !assessments.isEmpty, selectedAssessment == nil {
            throw Self.error("Тест не найден")
        }
        let assessment = selectedAssessment.map { cachedDomain.scoped(to: $0) } ?? cachedDomain
        // Старые попытки без assessment_id относятся к тесту по умолчанию
        // (так же, как legacy-вопросы и legacy-материалы на сервере).
        let selectedIsDefault = selectedAssessment?.isDefault
            ?? (assessment.assessments.isEmpty || assessment.assessmentId == nil)
        let includeLegacyAttempts = selectedIsDefault
        let userID = user.id
        let now = Date()
        let assessmentID = assessment.assessmentId ?? assessment.id
        let inProgress = localDB.fetchInProgressAttempts(userId: userID)


        // Возобновляем только последнюю незавершённую попытку пользователя и
        // только если она относится к этому тесту. Более старые попытки не
        // просматриваем: их закроет следующий шаг.
        if let resumable = inProgress.first,
           (resumable.assessmentId ?? resumable.subjectId) == assessmentID {
            if resumable.expiresAt > now {
                guard let session = makeStartedSession(attempt: resumable) else {
                    throw Self.error("Не удалось загрузить попытку")
                }
                return session
            }
            localDB.closeExpiredAttempt(attemptId: resumable.id, at: resumable.expiresAt)
        }

        // Незавершённые попытки по другим тестам закрываем, чтобы они не висели
        // активными и не считались в лимите попыток.
        for stale in inProgress
        where (stale.assessmentId ?? stale.subjectId) != assessmentID {
            localDB.abandonAttempt(attemptId: stale.id, at: now)
        }

        // Проверки доступа выполняются после возобновления и закрытия чужих
        // попыток — так же, как в Android-приложении.
        guard assessment.status == .published else {
            throw Self.error("Тест ещё не опубликован")
        }
        if let availableFrom = assessment.availableFrom, availableFrom > now {
            throw Self.error("Тест откроется позже")
        }
        if let deadline = assessment.deadline, deadline < now {
            throw Self.error("Срок сдачи истёк")
        }
        if let maxAttempts = assessment.maxAttempts {
            let used = localDB.countAttempts(
                subjectId: assessment.id,
                userId: userID,
                assessmentId: assessment.assessmentId,
                includeUnscoped: includeLegacyAttempts
            )
            if used >= maxAttempts {
                throw Self.error("Использованы все попытки")
            }
        }

        let bank = await selectQuestionBank(
            for: assessment,
            fallbackToSubjectCache: includeLegacyAttempts
        )
        guard !bank.isEmpty else {
            throw Self.error("Вопросы ещё не добавлены. Администратор может сгенерировать их по материалу")
        }

        let attemptNumber = localDB.maxAttemptNumber(
            subjectId: assessment.id,
            userId: userID,
            assessmentId: assessment.assessmentId,
            includeUnscoped: includeLegacyAttempts
        ) + 1
        let attemptID = localDB.createAttempt(
            userId: userID,
            subject: assessment,
            questions: bank,
            attemptNumber: attemptNumber
        )

        guard let attempt = localDB.fetchAttempt(withId: attemptID),
              let session = makeStartedSession(attempt: attempt) else {
            throw Self.error("Не удалось создать попытку")
        }
        return session
    }

    private func selectQuestionBank(
        for subject: Subject,
        fallbackToSubjectCache: Bool
    ) async -> [TestQuestion] {
        var bank: [TestQuestion]
        do {
            // Серверный список имеет приоритет и используется как есть, даже если
            // он пуст: локальный кэш подмешивается только при ошибке запроса.
            bank = try await subjectService.fetchSubjectQuestions(
                for: subject.id,
                assessmentId: subject.assessmentId
            )
        } catch {
            bank = subjectService.cachedQuestions(
                for: subject.id,
                assessmentId: subject.assessmentId
            ) ?? []
            // Bootstrap-вопросы не содержат assessment_id. Они подходят только
            // как офлайн-fallback для legacy-предмета или теста по умолчанию.
            if bank.isEmpty, fallbackToSubjectCache {
                bank = subjectService.cachedQuestions(for: subject.id) ?? []
            }
        }

        let limit = max(subject.totalQuestions, 1)
        if bank.count > limit {
            bank = Array(bank.shuffled().prefix(limit))
        }
        if subject.shuffleQuestions {
            bank.shuffle()
        }
        return bank.enumerated().map { index, question in
            TestQuestion(
                id: question.id,
                attemptQuestionId: nil,
                subjectId: question.subjectId ?? subject.id,
                number: index + 1,
                text: question.text,
                type: question.type,
                maxScore: question.maxScore,
                explanation: question.explanation,
                points: question.points,
                userAnswer: "",
                answerFormat: .text,
                status: .notAnswered
            )
        }
    }

    private func makeStartedSession(attempt: CachedAttemptEntity) -> StartedTestSession? {
        let rows = attempt.questions.sorted { $0.position < $1.position }
        guard !rows.isEmpty else { return nil }
        let questions = rows.map { row in
            TestQuestion(
                id: row.questionId,
                attemptQuestionId: row.id,
                subjectId: attempt.subjectId,
                number: row.position,
                text: row.questionTextSnapshot,
                type: QuestionType(rawValue: row.questionTypeRaw) ?? .open,
                maxScore: row.maxScoreSnapshot,
                explanation: nil,
                points: row.decodedPoints,
                userAnswer: row.answerText,
                answerFormat: AnswerFormat(rawValue: row.answerFormatRaw) ?? .text,
                status: AnswerStatus(rawValue: row.answerStatusRaw) ?? .notAnswered
            )
        }
        return StartedTestSession(attemptId: attempt.id, questions: questions, expiresAt: attempt.expiresAt)
    }

    // MARK: - Завершение, локальный расчёт и синхронизация

    func finishTest(attemptId: UUID, expired: Bool) async throws -> TestResult {
        _ = expired
        guard let attempt = localDB.fetchAttempt(withId: attemptId) else {
            throw Self.error("Попытка не найдена")
        }

        if attempt.statusRaw == AttemptStatus.graded.rawValue
            || attempt.statusRaw == AttemptStatus.expired.rawValue {
            var uploadedAttempt: AttemptDto?
            if attempt.syncedAt == nil,
               let subject = localDB.fetchCachedSubject(withId: attempt.subjectId) {
                uploadedAttempt = try? await uploadAttempt(attempt, subject: subject)
            }
            let result = localDB.makeTestResult(attemptId: attemptId) ?? makeResult(attempt)
            return enriching(
                result,
                with: uploadedAttempt,
                fallbackAttempt: localDB.fetchAttempt(withId: attemptId)
            )
        }

        guard attempt.statusRaw == AttemptStatus.inProgress.rawValue
            || attempt.statusRaw == AttemptStatus.submitted.rawValue
            || attempt.statusRaw == AttemptStatus.grading.rawValue else {
            throw Self.error("Попытка уже завершена")
        }
        // Прерванная прошлая отправка могла оставить статус GRADING и старый
        // журнал. Чистим его до проверок теста/вопросов, как на Android, чтобы
        // повторное завершение не задвоило сообщения.
        if attempt.statusRaw == AttemptStatus.grading.rawValue {
            _ = localDB.beginAttemptGrading(attemptId: attemptId)
        }
        guard let subject = localDB.fetchCachedSubject(withId: attempt.subjectId) else {
            throw Self.error("Тест удалён")
        }
        guard !attempt.questions.isEmpty else {
            throw Self.error("В попытке нет вопросов")
        }
        guard localDB.beginAttemptGrading(attemptId: attemptId) else {
            throw Self.error("Попытка уже завершена")
        }
        guard localDB.finalizeAttempt(attemptId: attemptId, assessment: subject.toDomain()) else {
            throw Self.error("Попытка уже завершена")
        }

        var uploadedAttempt: AttemptDto?
        if let finalized = localDB.fetchAttempt(withId: attemptId), finalized.syncedAt == nil {
            // Без сети снимок остаётся pending. Следующий запуск или повторное
            // завершение отправит его без повторного расчёта.
            do {
                uploadedAttempt = try await uploadAttempt(finalized, subject: subject)
                localDB.recordGradedEvent(attemptId: attemptId)
            } catch {
                // Снимок останется pending и будет отправлен позже.
            }
        }

        guard let refreshed = localDB.fetchAttempt(withId: attemptId) else {
            throw Self.error("Попытка не найдена")
        }
        let result = localDB.makeTestResult(attemptId: attemptId) ?? makeResult(refreshed)
        return enriching(result, with: uploadedAttempt, fallbackAttempt: refreshed)
    }

    func uploadPendingAttempts() async {
        for attempt in localDB.fetchPendingAttempts() {
            guard attempt.statusRaw != AttemptStatus.inProgress.rawValue,
                  attempt.syncedAt == nil,
                  let subject = localDB.fetchCachedSubject(withId: attempt.subjectId) else {
                continue
            }
            try? await uploadAttempt(attempt, subject: subject)
        }
    }

    @discardableResult
    private func uploadAttempt(_ attempt: CachedAttemptEntity, subject: CachedSubjectEntity) async throws -> AttemptDto {
        let payload = makeSubmitPayload(attempt, subject: subject)
        let response: APIEnvelope<AttemptDto> = try await api.request(
            endpoint: "/api/mobile/attempts",
            method: .post,
            body: payload,
            requiresAuth: true
        )
        localDB.applyServerAttempt(attemptId: attempt.id, server: response.data)
        localDB.markAttemptSynced(attemptId: attempt.id)
        return response.data
    }

    private func makeSubmitPayload(
        _ attempt: CachedAttemptEntity,
        subject: CachedSubjectEntity
    ) -> SubmitAttemptRequestDto {
        let questions = attempt.questions.sorted { $0.position < $1.position }
        let questionSnapshots = questions.map { row in
            AttemptQuestionSnapshotDto(
                questionId: row.questionId.uuidString.lowercased(),
                position: row.position,
                text: row.questionTextSnapshot,
                maxScore: NSDecimalNumber(decimal: row.maxScoreSnapshot).doubleValue,
                answer: row.answerText,
                answerStatus: row.answerStatusRaw,
                score: row.earnedScore.map { NSDecimalNumber(decimal: $0).doubleValue },
                feedback: row.feedback,
                points: row.decodedPoints.map { point in
                    QuestionPointDto(
                        id: point.id.uuidString.lowercased(),
                        position: point.position,
                        text: point.text,
                        quote: point.quote,
                        weight: NSDecimalNumber(decimal: point.weight).doubleValue
                    )
                },
                needsReview: row.needsReview,
                pointResults: []
            )
        }
        let messageDtos = attempt.messages
            .sorted { $0.sequence < $1.sequence }
            .map { message in
                let metadata: [String: AnyCodable]? = message.metadataJSON.flatMap { data in
                    guard let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                        return nil
                    }
                    return object.mapValues { AnyCodable($0) }
                }
                return AttemptMessageRequestDto(
                    id: message.id.uuidString.lowercased(),
                    sequence: message.sequence,
                    role: message.roleRaw,
                    messageType: message.messageTypeRaw,
                    questionId: message.questionId?.uuidString.lowercased(),
                    content: message.content,
                    contentFormat: message.contentFormatRaw,
                    metadata: metadata
                )
            }
        let settings = attempt.settingsJSON.flatMap {
            try? JSONDecoder().decode(AttemptSettingsSnapshotDto.self, from: $0)
        }
        return SubmitAttemptRequestDto(
            id: attempt.id.uuidString.lowercased(),
            subjectId: subject.id.uuidString.lowercased(),
            assessmentId: (attempt.assessmentId ?? subject.assessmentId)?.uuidString.lowercased(),
            attemptNumber: attempt.attemptNumber,
            status: attempt.statusRaw,
            startedAt: MobileDateParser.format(attempt.startedAt),
            expiresAt: MobileDateParser.format(attempt.expiresAt),
            submittedAt: attempt.submittedAt.map { MobileDateParser.format($0) },
            finishedAt: attempt.finishedAt.map { MobileDateParser.format($0) },
            durationSeconds: attempt.durationSeconds,
            earnedPoints: attempt.earnedPoints.map { NSDecimalNumber(decimal: $0).doubleValue },
            maxPoints: attempt.maxPoints.map { NSDecimalNumber(decimal: $0).doubleValue },
            percent: attempt.percent.map { NSDecimalNumber(decimal: $0).doubleValue },
            gradeCode: attempt.gradeCode,
            needsReview: attempt.needsReview,
            settings: settings,
            result: AttemptResultSnapshotDto(
                attemptNumber: attempt.attemptNumber,
                assessment: settings,
                questions: questionSnapshots,
                summaryFeedback: attempt.summaryFeedback
            ),
            messages: messageDtos
        )
    }

    private func makeResult(_ attempt: CachedAttemptEntity) -> TestResult {
        let rows = attempt.questions.sorted { $0.position < $1.position }
        let breakdowns = rows.map { row in
            QuestionResultBreakdown(
                id: row.id,
                position: row.position,
                questionText: row.questionTextSnapshot,
                userAnswer: row.answerText,
                earnedScore: row.earnedScore.map { NSDecimalNumber(decimal: $0).doubleValue },
                maxScore: NSDecimalNumber(decimal: row.maxScoreSnapshot).doubleValue,
                feedback: row.feedback,
                pointReviews: Self.mapConfiguredPointReviews(row.decodedPoints)
            )
        }
        return TestResult(
            id: attempt.id,
            percent: attempt.percent.map { NSDecimalNumber(decimal: $0).doubleValue },
            earnedPoints: attempt.earnedPoints.map { NSDecimalNumber(decimal: $0).doubleValue },
            maxPoints: attempt.maxPoints.map { NSDecimalNumber(decimal: $0).doubleValue },
            gradeCode: attempt.gradeCode,
            needsReview: attempt.needsReview,
            aiFeedback: attempt.summaryFeedback ?? "",
            completedAt: attempt.finishedAt ?? attempt.submittedAt ?? Date(),
            breakdowns: breakdowns,
            messages: localDB.fetchDialogMessages(attemptId: attempt.id)
        )
    }

    private static func error(_ message: String) -> APIError {
        APIError.serverError(statusCode: 422, code: nil, message: message)
    }
    
    /// Переносит проверку ключевых пунктов из ответа сервера в разбор попытки.
    /// Если сервер не прислал пункты для вопроса, используется локальная
    /// конфигурация с неизвестным статусом: клиент не выдумывает зачёт.
    private func enriching(
        _ result: TestResult,
        with serverAttempt: AttemptDto?,
        fallbackAttempt: CachedAttemptEntity?
    ) -> TestResult {
        var reviewsByPosition: [Int: [QuestionPointReview]] = [:]
        if let serverAttempt {
            for breakdown in mapBreakdowns(serverAttempt.attemptQuestions) where !breakdown.pointReviews.isEmpty {
                reviewsByPosition[breakdown.position] = breakdown.pointReviews
            }
        }
        if let fallbackAttempt {
            for row in fallbackAttempt.questions where reviewsByPosition[row.position] == nil {
                let reviews = Self.mapConfiguredPointReviews(row.decodedPoints)
                if !reviews.isEmpty {
                    reviewsByPosition[row.position] = reviews
                }
            }
        }
        guard !reviewsByPosition.isEmpty else { return result }
        let breakdowns = result.breakdowns.map { item in
            guard let reviews = reviewsByPosition[item.position] else { return item }
            return item.withPointReviews(reviews)
        }
        return TestResult(
            id: result.id,
            percent: result.percent,
            earnedPoints: result.earnedPoints,
            maxPoints: result.maxPoints,
            gradeCode: result.gradeCode,
            needsReview: result.needsReview,
            aiFeedback: result.aiFeedback,
            completedAt: result.completedAt,
            breakdowns: breakdowns,
            messages: result.messages
        )
    }
    
    /// Адаптер DTO → доменная модель проверки ключевых пунктов.
    static func mapPointReviews(
        points: [QuestionPointDto]?,
        results: [PointResultSnapshotDto]?
    ) -> [QuestionPointReview] {
        QuestionPointReview.normalize(
            points: (points ?? []).map {
                PointReviewPointInput(position: $0.position, text: $0.text, weight: $0.weight)
            },
            results: (results ?? []).map {
                PointReviewResultInput(position: $0.position, status: $0.status, evidence: $0.evidence)
            }
        )
    }
    
    /// Пункты из локальной конфигурации вопроса без результатов проверки.
    static func mapConfiguredPointReviews(_ points: [QuestionPoint]) -> [QuestionPointReview] {
        QuestionPointReview.normalize(
            points: points.map {
                PointReviewPointInput(
                    position: $0.position,
                    text: $0.text,
                    weight: NSDecimalNumber(decimal: $0.weight).doubleValue
                )
            },
            results: []
        )
    }

    // MARK: - История попыток пользователя (GET /api/mobile/attempts)

    func fetchUserAttempts(subjectId: UUID? = nil) async throws -> [StudentAttemptRecord] {
        var query: [URLQueryItem]? = nil
        if let subjectId {
            query = [URLQueryItem(name: "subject_id", value: subjectId.uuidString.lowercased())]
        }

        let response: APIEnvelope<[AttemptDto]> = try await api.request(
            endpoint: "/api/mobile/attempts",
            method: .get,
            queryItems: query,
            requiresAuth: true
        )
        return response.data.map { $0.toStudentAttemptRecord() }
    }

    // MARK: - Карточка попытки с логом диалога (GET /api/mobile/attempts/{id})

    /// Преподаватель/админ открывает попытку и видит ответы, баллы и лог диалога,
    /// сохранённые сервером (включая снимок, присланный iOS).
    func fetchAttemptDetail(attemptId: UUID) async throws -> AttemptDetail {
        let response: APIEnvelope<AttemptDto> = try await api.request(
            endpoint: "/api/mobile/attempts/\(attemptId.uuidString.lowercased())",
            method: .get,
            requiresAuth: true
        )
        let attempt = response.data
        let messages = (attempt.messages ?? [])
            .sorted { $0.sequence < $1.sequence }
            .map { $0.toChatLogMessage(attemptId: attemptId) }

        return AttemptDetail(
            record: attempt.toStudentAttemptRecord(),
            breakdowns: mapBreakdowns(attempt.attemptQuestions),
            messages: messages
        )
    }

    private func mapBreakdowns(_ snapshots: [AttemptQuestionSnapshotDto]) -> [QuestionResultBreakdown] {
        snapshots.map { qSnap in
            QuestionResultBreakdown(
                id: UUID(uuidString: qSnap.questionId) ?? UUID(),
                position: qSnap.position,
                questionText: qSnap.text,
                userAnswer: qSnap.answer,
                earnedScore: qSnap.score,
                maxScore: qSnap.maxScore,
                feedback: qSnap.feedback,
                pointReviews: Self.mapPointReviews(points: qSnap.points, results: qSnap.pointResults)
            )
        }
    }
}
