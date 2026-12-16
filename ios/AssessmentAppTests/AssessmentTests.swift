import Foundation
import Testing
@testable import AssessmentApp_VT

struct AssessmentTests {

    // MARK: - DTO

    @Test func assessmentDtoAppliesServerDefaults() throws {
        let json = """
        {
          "id": "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
          "subjectId": "11111111-2222-3333-4444-555555555555",
          "name": "Итоговый тест"
        }
        """

        let dto = try JSONDecoder().decode(AssessmentDto.self, from: Data(json.utf8))
        let assessment = dto.toDomain()

        #expect(assessment.name == "Итоговый тест")
        #expect(assessment.status == .draft)
        #expect(assessment.isDefault == false)
        #expect(assessment.durationMinutes == 20)
        #expect(assessment.questionsCount == 10)
        #expect(assessment.timezone == "Europe/Samara")
        #expect(assessment.passingScore == 60)
        #expect(assessment.maxAttempts == nil)
        #expect(assessment.shuffleQuestions)
        #expect(assessment.showResultsImmediately)
        #expect(assessment.questionsTotal == 0)
        #expect(assessment.materialsTotal == 0)
        #expect(assessment.availableFrom == nil)
        #expect(assessment.availableUntil == nil)
    }

    @Test func assessmentDtoAcceptsNumericCreatorID() throws {
        let json = """
        {
          "id": "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
          "subjectId": "11111111-2222-3333-4444-555555555555",
          "name": "Новый тест",
          "createdBy": 1,
          "passingScore": 60,
          "questionsTotal": 0,
          "materialsTotal": 0
        }
        """

        let dto = try JSONDecoder().decode(AssessmentDto.self, from: Data(json.utf8))
        let assessment = dto.toDomain()

        #expect(assessment.name == "Новый тест")
        #expect(assessment.createdBy == "1")
        #expect(assessment.passingScore == 60)
    }

    @Test func subjectDtoDecodesAssessmentsWithNumericCreatorID() throws {
        let json = """
        {
          "id": "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
          "title": "Дисциплина",
          "assessments": [
            {
              "id": "11111111-2222-3333-4444-555555555555",
              "subjectId": "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
              "name": "Тест администратора",
              "createdBy": 1,
              "isDefault": false,
              "status": "draft"
            }
          ]
        }
        """

        let dto = try JSONDecoder().decode(SubjectDto.self, from: Data(json.utf8))

        #expect(dto.toDomain().assessments.first?.createdBy == "1")
    }

    @Test func subjectDtoDecodesAssessments() throws {
        let json = """
        {
          "id": "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
          "title": "Дисциплина",
          "assessments": [
            {
              "id": "11111111-2222-3333-4444-555555555555",
              "subjectId": "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
              "name": "Основной тест",
              "isDefault": true,
              "status": "published"
            }
          ]
        }
        """

        let dto = try JSONDecoder().decode(SubjectDto.self, from: Data(json.utf8))
        let subject = dto.toDomain()

        #expect(subject.assessments.count == 1)
        #expect(subject.assessments.first?.name == "Основной тест")
        #expect(subject.assessments.first?.isDefault == true)
        #expect(subject.defaultAssessment?.name == "Основной тест")
    }

    @Test func assessmentRequestEncodesNullableFieldsExplicitly() throws {
        let request = AdminAssessmentRequestDto(
            name: "Итоговый тест",
            description: nil,
            code: nil,
            status: nil,
            availableFrom: nil,
            availableUntil: nil,
            durationMinutes: nil,
            questionsCount: nil,
            timezone: nil,
            passingScore: nil,
            maxAttempts: nil,
            shuffleQuestions: nil,
            showResultsImmediately: nil,
            isDefault: nil
        )

        let data = try JSONEncoder().encode(request)
        let object = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])

        #expect(object["name"] as? String == "Итоговый тест")
        #expect(object["description"] is NSNull)
        #expect(object["code"] is NSNull)
        #expect(object["available_from"] is NSNull)
        #expect(object["available_until"] is NSNull)
        #expect(object["max_attempts"] is NSNull)
        #expect(object["status"] == nil)
        #expect(object["duration_minutes"] == nil)
        #expect(object["is_default"] == nil)
    }

    // MARK: - Валидация и нормализация

    @MainActor
    @Test func assessmentValidationTrimsAndClearsBlankFields() throws {
        let subjectId = UUID()
        let assessment = makeAssessment(
            subjectId: subjectId,
            name: "  Итоговый тест  ",
            description: "   ",
            code: "  EXAM-1  "
        )

        let request = try AdminViewModel().validatedAssessmentRequest(from: assessment)

        #expect(request.name == "Итоговый тест")
        #expect(request.description == nil)
        #expect(request.code == "EXAM-1")
        #expect(request.timezone == "Europe/Samara")
        #expect(request.durationMinutes == 45)
        #expect(request.questionsCount == 15)
    }

    @MainActor
    @Test func assessmentValidationRejectsInvalidDrafts() {
        let subjectId = UUID()
        let viewModel = AdminViewModel()

        let blankName = makeAssessment(subjectId: subjectId, name: "   ")
        #expect(throws: AdminAssessmentValidationError.self) {
            try viewModel.validatedAssessmentRequest(from: blankName)
        }

        let emptyQuestions = makeAssessment(subjectId: subjectId, questionsCount: 0)
        #expect(throws: AdminAssessmentValidationError.self) {
            try viewModel.validatedAssessmentRequest(from: emptyQuestions)
        }

        let zeroAttempts = makeAssessment(subjectId: subjectId, maxAttempts: 0)
        #expect(throws: AdminAssessmentValidationError.self) {
            try viewModel.validatedAssessmentRequest(from: zeroAttempts)
        }

        let reversedDates = makeAssessment(
            subjectId: subjectId,
            availableFrom: Date(timeIntervalSince1970: 200),
            availableUntil: Date(timeIntervalSince1970: 100)
        )
        #expect(throws: AdminAssessmentValidationError.self) {
            try viewModel.validatedAssessmentRequest(from: reversedDates)
        }
    }

    // MARK: - Доменные правила

    @Test func scopedSubjectUsesAssessmentRulesAndKeepsLocalCounters() {
        let subject = makeSubject(
            title: "Базовая дисциплина",
            completedAttempts: 0,
            bestScore: nil
        )
        var assessment = makeAssessment(
            subjectId: subject.id,
            name: "Итоговый тест",
            status: .published,
            durationMinutes: 45,
            questionsCount: 15,
            passingScore: 70,
            maxAttempts: 2,
            shuffleQuestions: false,
            showResultsImmediately: false
        )
        assessment.completedAttempts = 1
        assessment.bestScore = 80
        var subjectWithAssessments = subject
        subjectWithAssessments.assessments = [assessment]

        let scoped = subjectWithAssessments.scoped(to: assessment)

        #expect(scoped.assessmentId == assessment.id)
        #expect(scoped.status == .published)
        #expect(scoped.timeLimitMinutes == 45)
        #expect(scoped.totalQuestions == 15)
        #expect(scoped.maxAttempts == 2)
        #expect(scoped.passingScore == 70)
        #expect(scoped.shuffleQuestions == false)
        #expect(scoped.showResultsImmediately == false)
        #expect(scoped.completedAttempts == 1)
        #expect(scoped.bestScore == 80)
        #expect(scoped.title == "Базовая дисциплина")
        #expect(scoped.assessments.count == 1)
    }

    @MainActor
    @Test func deleteAssessmentRejectsDefaultAttemptedAndLast() async {
        let subject = makeSubject()
        let defaultAssessment = makeAssessment(
            subjectId: subject.id, isDefault: true
        )
        var attemptedAssessment = makeAssessment(subjectId: subject.id)
        attemptedAssessment.completedAttempts = 1
        let lastAssessment = makeAssessment(subjectId: subject.id)

        let viewModel = AdminViewModel()

        await #expect(throws: AdminAssessmentValidationError.self) {
            try await viewModel.deleteAssessment(defaultAssessment)
        }
        await #expect(throws: AdminAssessmentValidationError.self) {
            try await viewModel.deleteAssessment(attemptedAssessment)
        }

        var subjectWithSingleAssessment = subject
        subjectWithSingleAssessment.assessments = [lastAssessment]
        viewModel.subjects = [subjectWithSingleAssessment]
        await #expect(throws: AdminAssessmentValidationError.self) {
            try await viewModel.deleteAssessment(lastAssessment)
        }
    }

    // MARK: - Фикстуры

    private func makeAssessment(
        subjectId: UUID,
        name: String = "Тест",
        description: String? = nil,
        isDefault: Bool = false,
        code: String? = nil,
        status: AssessmentStatus = .draft,
        availableFrom: Date? = nil,
        availableUntil: Date? = nil,
        durationMinutes: Int = 45,
        questionsCount: Int = 15,
        timezone: String = "Europe/Samara",
        passingScore: Decimal = 70,
        maxAttempts: Int? = nil,
        shuffleQuestions: Bool = true,
        showResultsImmediately: Bool = true
    ) -> Assessment {
        Assessment(
            id: UUID(),
            subjectId: subjectId,
            name: name,
            description: description,
            isDefault: isDefault,
            code: code,
            status: status,
            availableFrom: availableFrom,
            availableUntil: availableUntil,
            durationMinutes: durationMinutes,
            questionsCount: questionsCount,
            timezone: timezone,
            passingScore: passingScore,
            maxAttempts: maxAttempts,
            shuffleQuestions: shuffleQuestions,
            showResultsImmediately: showResultsImmediately,
            questionsTotal: 0,
            materialsTotal: 0,
            createdBy: nil,
            publishedAt: nil,
            createdAt: nil,
            updatedAt: nil
        )
    }

    private func makeSubject(
        title: String = "Дисциплина",
        completedAttempts: Int = 0,
        bestScore: Int? = nil
    ) -> Subject {
        Subject(
            id: UUID(),
            assessmentId: nil,
            code: nil,
            title: title,
            description: "",
            status: .draft,
            availableFrom: nil,
            deadline: nil,
            timeLimitMinutes: 60,
            totalQuestions: 10,
            maxAttempts: nil,
            passingScore: 60,
            timezone: "Europe/Samara",
            shuffleQuestions: true,
            showResultsImmediately: true,
            completedAttempts: completedAttempts,
            bestScore: bestScore,
            selectedModel: "",
            systemPrompt: "",
            assessments: []
        )
    }
}
