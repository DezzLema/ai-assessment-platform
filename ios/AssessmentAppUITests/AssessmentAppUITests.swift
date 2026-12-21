//
//  AssessmentAppUITests.swift
//  AssessmentAppUITests
//
//  Created by Данила Буглаев on 24.11.2026.
//

import XCTest

final class AssessmentAppUITests: XCTestCase {

    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    /// Сессия приложения хранится в Keychain и переживает переустановку.
    /// Флаг очищает её до восстановления, чтобы вход проверялся с нуля.
    @MainActor
    private func launchLoggedOutApp() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["UITEST_RESET_SESSION"] = "1"
        app.launch()
        return app
    }

    @MainActor
    func testLoginScreenShowsCredentialFieldsAndRegistrationEntry() {
        let app = launchLoggedOutApp()

        XCTAssertTrue(app.buttons["Войти"].waitForExistence(timeout: 20))
        XCTAssertTrue(app.textFields["Логин или email (student@ulstu.ru)"].exists)
        XCTAssertTrue(app.secureTextFields["Пароль"].exists)
        XCTAssertTrue(app.buttons["Регистрация нового студента / сотрудника"].exists)
    }

    @MainActor
    func testEmptyLoginShowsValidationError() {
        let app = launchLoggedOutApp()
        let loginButton = app.buttons["Войти"]
        XCTAssertTrue(loginButton.waitForExistence(timeout: 20))

        loginButton.tap()

        XCTAssertTrue(app.staticTexts["Введите электронную почту"].waitForExistence(timeout: 5))
    }
}
