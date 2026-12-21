import Foundation
import Testing
@testable import AssessmentApp_VT

/// Проверка ключевых пунктов ответа: клиент только показывает серверный
/// результат и никогда не считает пункт зачтённым без явного `full`.
struct PointReviewTests {
    @Test func mapsEvaluatedStatusesAndTreatsOnlyFullAsAccepted() {
        let points = [
            makePoint(position: 1, text: "Первый", weight: 2.0),
            makePoint(position: 2, text: "Второй", weight: 1.0),
            makePoint(position: 3, text: "Третий", weight: 1.5)
        ]
        let results = [
            makeResult(position: 1, status: "full"),
            makeResult(position: 2, status: "partial", evidence: "  есть часть  "),
            makeResult(position: 3, status: "none")
        ]

        let reviews = QuestionPointReview.normalize(points: points, results: results)

        #expect(reviews.map(\.status) == [.full, .partial, .none])
        #expect(reviews.map(\.isAccepted) == [true, false, false])
        #expect(reviews.allSatisfy { $0.isEvaluated })
        #expect(reviews[1].evidence == "есть часть")
        #expect(reviews[2].evidence == nil)
        #expect(reviews.map(\.weight) == [2.0, 1.0, 1.5])
    }

    @Test func missingOrInvalidStatusBecomesUnknownWithoutEvidence() {
        let points = [
            makePoint(position: 1, text: "Без результата", weight: 1.0),
            makePoint(position: 2, text: "Пустой статус", weight: 1.0),
            makePoint(position: 3, text: "Неизвестный статус", weight: 1.0)
        ]
        let results = [
            makeResult(position: 2, status: nil, evidence: "не доверять"),
            makeResult(position: 3, status: "skipped", evidence: "не доверять")
        ]

        let reviews = QuestionPointReview.normalize(points: points, results: results)

        #expect(reviews.map(\.status) == [.unknown, .unknown, .unknown])
        #expect(reviews.allSatisfy { !$0.isEvaluated })
        #expect(reviews.allSatisfy { !$0.isAccepted })
        #expect(reviews.allSatisfy { $0.evidence == nil })
    }

    @Test func matchesResultsByPositionRegardlessOfOrder() {
        let points = [
            makePoint(position: 2, text: "Второй", weight: nil),
            makePoint(position: nil, text: "Третий без позиции", weight: nil)
        ]
        let results = [
            makeResult(position: 3, status: "partial", evidence: "частично"),
            makeResult(position: 2, status: "full", evidence: "полностью")
        ]

        let reviews = QuestionPointReview.normalize(points: points, results: results)

        #expect(reviews.map(\.position) == [2, 3])
        #expect(reviews.map(\.status) == [.full, .partial])
        #expect(reviews.map(\.evidence) == ["полностью", "частично"])
        #expect(reviews.map(\.weight) == [1.0, 1.0])
    }

    @Test func ignoresUnconfiguredResultsAndHandlesNoPoints() {
        let points = [makePoint(position: 1, text: "Только настроенный", weight: 1.0)]
        let results = [
            makeResult(position: 1, status: "full"),
            makeResult(position: 2, status: "full")
        ]

        let reviews = QuestionPointReview.normalize(points: points, results: results)

        #expect(reviews.map(\.position) == [1])
        #expect(reviews.map(\.status) == [.full])
        #expect(QuestionPointReview.normalize(points: [], results: results).isEmpty)
    }

    @Test func duplicateResultPositionsUseFirstResult() {
        let points = [makePoint(position: 1, text: "Пункт", weight: 1.0)]
        let results = [
            makeResult(position: 1, status: "partial", evidence: "первый"),
            makeResult(position: 1, status: "full", evidence: "второй")
        ]

        let reviews = QuestionPointReview.normalize(points: points, results: results)

        #expect(reviews.count == 1)
        #expect(reviews[0].status == .partial)
        #expect(reviews[0].evidence == "первый")
    }

    @Test func statusParsingIsTrimmedAndCaseInsensitive() {
        #expect(PointReviewStatus(serverValue: " FULL ") == .full)
        #expect(PointReviewStatus(serverValue: "Partial") == .partial)
        #expect(PointReviewStatus(serverValue: "none") == PointReviewStatus.none)
        #expect(PointReviewStatus(serverValue: "unexpected") == nil)
        #expect(PointReviewStatus(serverValue: "") == nil)
    }

    @Test func decodesLegacyBreakdownWithoutPointReviews() throws {
        let json = """
        {
          "id": "11111111-1111-1111-1111-111111111111",
          "position": 1,
          "questionText": "Вопрос",
          "userAnswer": "Ответ",
          "maxScore": 5.0
        }
        """
        let breakdown = try JSONDecoder().decode(QuestionResultBreakdown.self, from: Data(json.utf8))

        #expect(breakdown.pointReviews.isEmpty)
        #expect(breakdown.earnedScore == nil)
        #expect(breakdown.feedback == nil)
    }

    @Test func pointReviewsSurviveCodableRoundTrip() throws {
        let breakdown = QuestionResultBreakdown(
            id: UUID(),
            position: 1,
            questionText: "Вопрос",
            userAnswer: "Ответ",
            earnedScore: 2.0,
            maxScore: 5.0,
            feedback: "Комментарий",
            pointReviews: [
                QuestionPointReview(
                    position: 1,
                    text: "Пункт",
                    weight: 2.5,
                    status: .full,
                    evidence: "Цитата"
                )
            ]
        )

        let data = try JSONEncoder().encode(breakdown)
        let decoded = try JSONDecoder().decode(QuestionResultBreakdown.self, from: data)

        #expect(decoded.pointReviews == breakdown.pointReviews)
        #expect(decoded.earnedScore == 2.0)
    }

    @Test func dtoAdapterMapsPointsAndResults() {
        let points = [
            QuestionPointDto(id: nil, position: nil, text: "Пункт", quote: nil, weight: 2.5)
        ]
        let results = [
            PointResultSnapshotDto(position: 1, status: "full", evidence: "цитата")
        ]

        let reviews = RemoteTestSessionService.mapPointReviews(points: points, results: results)

        #expect(reviews.count == 1)
        #expect(reviews[0].position == 1)
        #expect(reviews[0].weight == 2.5)
        #expect(reviews[0].status == .full)
        #expect(reviews[0].evidence == "цитата")
    }

    private func makePoint(position: Int?, text: String, weight: Double?) -> PointReviewPointInput {
        PointReviewPointInput(position: position, text: text, weight: weight)
    }

    private func makeResult(position: Int, status: String?, evidence: String? = nil) -> PointReviewResultInput {
        PointReviewResultInput(position: position, status: status, evidence: evidence)
    }
}
