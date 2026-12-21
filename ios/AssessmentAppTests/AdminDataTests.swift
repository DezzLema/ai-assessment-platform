import Foundation
import Testing
@testable import AssessmentApp_VT

struct AdminDataTests {

    // MARK: - AdminResultsFilter

    @Test func emptyResultsFilterProducesNoQueryItems() {
        let filter = AdminResultsFilter()

        #expect(filter.isEmpty)
        #expect(filter.queryItems.isEmpty)
    }

    @Test func resultsFilterEncodesLowercasedIDsAndDayStrings() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        let from = try #require(calendar.date(from: DateComponents(
            year: 2026, month: 1, day: 5, hour: 23, minute: 30
        )))
        let to = try #require(calendar.date(from: DateComponents(
            year: 2026, month: 2, day: 10, hour: 0, minute: 5
        )))
        let subjectId = UUID(uuidString: "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE")!
        let directionId = UUID(uuidString: "11111111-2222-3333-4444-555555555555")!
        let studentId = UUID(uuidString: "ABCDEF01-2345-6789-ABCD-EF0123456789")!
        let filter = AdminResultsFilter(
            subjectId: subjectId,
            directionId: directionId,
            studentId: studentId,
            from: from,
            to: to
        )

        #expect(!filter.isEmpty)
        #expect(filter.queryItems == [
            URLQueryItem(name: "subject_id", value: "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"),
            URLQueryItem(name: "direction_id", value: "11111111-2222-3333-4444-555555555555"),
            URLQueryItem(name: "student_id", value: "abcdef01-2345-6789-abcd-ef0123456789"),
            URLQueryItem(name: "from", value: "2026-01-05"),
            URLQueryItem(name: "to", value: "2026-02-10"),
        ])
    }

    @Test func resultsFilterEncodesAssessmentScope() {
        let subjectId = UUID(uuidString: "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE")!
        let assessmentId = UUID(uuidString: "11111111-2222-3333-4444-555555555555")!
        let filter = AdminResultsFilter(
            subjectId: subjectId,
            assessmentId: assessmentId
        )

        #expect(!filter.isEmpty)
        #expect(filter.queryItems == [
            URLQueryItem(name: "subject_id", value: "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"),
            URLQueryItem(name: "assessment_id", value: "11111111-2222-3333-4444-555555555555"),
        ])
    }

    // MARK: - AdminStatsDto

    @Test func adminStatsDecodesTotalsAndBreakdowns() throws {
        let json = """
        {
          "totals": {
            "attempts": 7,
            "students": 3,
            "averagePercent": 71.5,
            "gradeDistribution": { "5": 2, "4": 1, "3": 0, "2": 1 },
            "needsReview": 1
          },
          "subjects": [
            { "id": "s1", "title": "Test", "attempts": 7, "averagePercent": 71.5, "students": 3 }
          ],
          "directions": [
            { "id": null, "title": "Без направления", "attempts": 4, "students": 2, "averagePercent": 65.0 }
          ],
          "students": [
            {
              "id": "u1",
              "fullName": "Иванов Иван",
              "attempts": 2,
              "averagePercent": 80.0,
              "bestPercent": 90.0,
              "lastAttemptAt": "2026-01-05T10:00:00Z"
            }
          ]
        }
        """

        let stats = try JSONDecoder().decode(AdminStatsDto.self, from: Data(json.utf8))

        #expect(stats.totals.attempts == 7)
        #expect(stats.totals.students == 3)
        #expect(stats.totals.averagePercent == 71.5)
        #expect(stats.totals.needsReview == 1)
        #expect(stats.totals.gradeCount(5) == 2)
        #expect(stats.totals.gradeCount(2) == 1)
        #expect(stats.totals.gradeCount(3) == 0)
        #expect(stats.totals.gradeCount(99) == 0)
        #expect(stats.subjects.first?.id == "s1")
        #expect(stats.subjects.first?.title == "Test")
        #expect(stats.directions.first?.id == nil)
        #expect(stats.directions.first?.title == "Без направления")
        #expect(stats.students.first?.fullName == "Иванов Иван")
        #expect(stats.students.first?.lastAttemptAt == "2026-01-05T10:00:00Z")
    }

    // MARK: - APIErrorPayload

    @Test func errorPayloadFormatsNestedRoleAndValidationErrors() throws {
        let json = """
        {
          "message": "Ошибка запроса",
          "details": {
            "role": "Роль заблокирована",
            "errors": {
              "role": ["Недопустимая роль"],
              "email": ["Укажите email"]
            }
          },
          "errors": {
            "status": ["Недопустимый статус"]
          }
        }
        """

        let payload = try JSONDecoder().decode(APIErrorPayload.self, from: Data(json.utf8))

        #expect(payload.formattedDescription == [
            "Ошибка запроса",
            "• Роль заблокирована",
            "• Укажите email",
            "• Недопустимая роль",
            "• Недопустимый статус",
        ].joined(separator: "\n"))
    }

    @Test func emptyErrorPayloadHasReadableFallback() throws {
        let payload = try JSONDecoder().decode(APIErrorPayload.self, from: Data("{}".utf8))

        #expect(payload.formattedDescription == "Неизвестная ошибка сервера")
    }

    // MARK: - AdminUpdateUserRequestDto

    @Test func updateUserRequestOmitsNilFieldsAndUsesSnakeCase() throws {
        let request = AdminUpdateUserRequestDto(
            fullName: "Иванов Иван",
            role: "student",
            status: nil,
            directionId: nil
        )

        let data = try JSONEncoder().encode(request)
        let object = try #require(JSONSerialization.jsonObject(with: data) as? [String: String])

        #expect(object == ["full_name": "Иванов Иван", "role": "student"])
    }

    @Test func updateUserRequestCanEncodeStatusAndDirection() throws {
        let request = AdminUpdateUserRequestDto(
            fullName: nil,
            role: "teacher",
            status: "blocked",
            directionId: "11111111-2222-3333-4444-555555555555"
        )

        let data = try JSONEncoder().encode(request)
        let object = try #require(JSONSerialization.jsonObject(with: data) as? [String: String])

        #expect(object == [
            "role": "teacher",
            "status": "blocked",
            "direction_id": "11111111-2222-3333-4444-555555555555",
        ])
    }
}
