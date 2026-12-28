import XCTest

@MainActor
struct HomeScreenWidget {
    static let springboardId = "com.apple.springboard"
    static let widgetName = "Receptor"
    static let gallerySheetId = "add-sheet-collection-view"
    static let editLabels = ["Edit", "Edit Home Screen"]
    static let addWidgetLabels = ["Add Widget", "Add Widgets"]
    static let doneLabel = "Done"
    static let updatedWord = "Updated "
    static let pressSeconds: TimeInterval = 1.6
    static let emptySpot = CGVector(dx: 0.5, dy: 0.62)

    let springboard = XCUIApplication(bundleIdentifier: springboardId)
    let test: XCTestCase

    func add() {
        XCUIDevice.shared.press(.home)
        springboard.coordinate(withNormalizedOffset: Self.emptySpot).press(forDuration: Self.pressSeconds)
        tapFirst(Self.editLabels, isRequired: false)
        tapFirst(Self.addWidgetLabels, isRequired: true)
        let search = springboard.searchFields.firstMatch
        require(search)
        search.tap()
        search.typeText(Self.widgetName)
        let result = springboard.collectionViews[Self.gallerySheetId].cells
            .matching(NSPredicate(format: "label == %@", Self.widgetName))
            .firstMatch
        require(result)
        result.tap()
        tapFirst(Self.addWidgetLabels, isRequired: true)
        tapFirst([Self.doneLabel], isRequired: false)
    }

    func findWidget() -> XCUIElement {
        springboard.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@", Self.updatedWord))
            .firstMatch
    }

    private func tapFirst(_ labels: [String], isRequired: Bool) {
        for label in labels {
            let button = springboard.buttons.matching(NSPredicate(format: "label ENDSWITH %@", label)).firstMatch
            if button.waitForExistence(timeout: ScreenTour.timeoutSeconds / 2) {
                button.tap()
                return
            }
        }
        if isRequired {
            fail("none of \(labels) shown")
        }
    }

    private func require(_ element: XCUIElement) {
        if !element.waitForExistence(timeout: ScreenTour.timeoutSeconds) {
            fail("\(element) not shown")
        }
    }

    private func fail(_ message: String) {
        print(springboard.debugDescription)
        let tree = XCTAttachment(string: springboard.debugDescription)
        tree.name = "springboard"
        tree.lifetime = .keepAlways
        test.add(tree)
        XCTFail(message)
    }
}
