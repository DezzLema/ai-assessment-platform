//
//  AssessmentAppTests.swift
//  AssessmentAppTests
//
//  Created by Данила Буглаев on 24.11.2026.
//

import Foundation
import Testing
// Модуль приложения называется по имени таргета: PRODUCT_NAME = $(TARGET_NAME).
// Юнит-тесты собраны против основного продукта AssessmentApp_VT
// (TEST_HOST/BUNDLE_LOADER в project.pbxproj); для бренда РИТГ отдельного
// тест-таргета нет — схема AssessmentApp_RITG запускается без юнит-тестов.
@testable import AssessmentApp_VT

struct AssessmentAppTests {

    /// Итог попытки приходит только с сервера: без ответа сервера результат не
    /// должен содержать локально придуманных процента/оценки (docs/exam-flow.md §1).
    @Test func resultHasNoLocallyInventedGrade() {
        let result = TestResult(
            id: UUID(),
            aiFeedback: "Ожидает проверки",
            completedAt: Date()
        )

        #expect(result.percent == nil)
        #expect(result.gradeCode == nil)
        #expect(result.earnedPoints == nil)
        #expect(result.needsReview == false)
    }
}
