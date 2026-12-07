import XCTest

/// The Year Card (docs/designs/year-card.md): the Drive banner, the sheet with the map on and off, and closing the
/// banner. Uses the App Store sample history, which is dated from today, so it runs only in the season (Dec–Jan).
final class YearCardEvidenceTests: XCTestCase {
    @MainActor
    private func shot(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    @MainActor
    func testBannerSheetAndShowMap() throws {
        let month = Calendar.current.component(.month, from: Date())
        try XCTSkipUnless(month == 12 || month == 1, "The Year Card season is Dec 1 – Jan 31")
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = [
            "-RPEntitlement", "free", "-RPAppStoreScreenshots", "YES", "-RPYearCardEvidence", "YES",
            "-RPDebugTheme", "night", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"
        ]
        app.launchSkippingFirstLaunch()
        defer { app.terminate() }

        let banner = app.buttons["yearCardBanner"]
        XCTAssertTrue(banner.waitForExistence(timeout: 30))
        shot(app, "year-card-drive-banner")
        banner.tap()

        let preview = app.descendants(matching: .any)["yearCardPreview"]
        XCTAssertTrue(preview.waitForExistence(timeout: 30))
        XCTAssertTrue(app.buttons["shareYearCardButton"].waitForExistence(timeout: 30))
        shot(app, "year-card-sheet")

        let toggle = app.switches["yearCardShowMap"]
        XCTAssertTrue(toggle.exists)
        let before = toggle.value as? String
        // A SwiftUI Toggle fills the row: tap its switch at the right end, not the label in the middle.
        toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        XCTAssertNotEqual(toggle.value as? String, before)
        XCTAssertTrue(app.buttons["shareYearCardButton"].waitForExistence(timeout: 30))
        shot(app, "year-card-sheet-map-toggled")

        app.buttons["Done"].tap()
        let close = app.buttons["yearCardBannerClose"]
        XCTAssertTrue(close.waitForExistence(timeout: 5))
        close.tap()
        XCTAssertFalse(banner.waitForExistence(timeout: 2))

        app.tabBars.buttons["Map"].tap()
        XCTAssertTrue(app.buttons["myMapYearCardRow"].waitForExistence(timeout: 30))
        shot(app, "year-card-my-map-row")
    }
}
