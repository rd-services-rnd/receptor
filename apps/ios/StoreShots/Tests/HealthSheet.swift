import XCTest

@MainActor
struct HealthSheet {
    private static let serviceId = "com.apple.HealthPrivacyService"
    private static let selectAll = ["Select All", "Turn On All"]
    private static let allHistory = ["All Recorded Data and Future Data"]
    private static let advance = ["UIA.Health.Allow.Button", "UIA.Health.Done.Button", "Allow", "Next", "Continue", "Done", "Not Now"]
    private static let answerSeconds: TimeInterval = 150

    let host: XCUIApplication
    let test: XCTestCase

    var isShown: Bool {
        find(Self.selectAll) != nil
    }

    func allowEverything(until isDone: () -> Bool, onPage: (Int) -> Void = { _ in }) {
        let deadline = Date().addingTimeInterval(Self.answerSeconds)
        var page = 0
        var hasSelected = false
        while Date() < deadline {
            if isDone() {
                return
            }
            if let button = find(Self.selectAll) {
                button.tap()
                hasSelected = true
            }
            find(Self.allHistory)?.tap()
            SystemPrompts.wait(seconds: 0.5)
            if let button = find(Self.advance, among: .button), button.isEnabled {
                page += 1
                attachTree("page-\(page)")
                onPage(page)
                button.tap()
            } else if hasSelected, let app = listApps().last {
                let list = app.tables.firstMatch
                (list.exists ? list : app).swipeUp(velocity: .fast)
            }
            SystemPrompts.wait(seconds: 1)
        }
        attachTree("unanswered")
        XCTFail("Apple's Health sheet wasn't answered")
    }

    private func find(_ names: [String], among type: XCUIElement.ElementType = .any) -> XCUIElement? {
        for app in listApps() {
            for name in names {
                let match = app.descendants(matching: type)
                    .matching(NSPredicate(format: "identifier == %@ OR label BEGINSWITH %@", name, name))
                    .firstMatch
                if match.exists, match.isHittable {
                    return match
                }
            }
        }
        return nil
    }

    private func listApps() -> [XCUIApplication] {
        let service = XCUIApplication(bundleIdentifier: Self.serviceId)
        let isServiceShown = service.state == .runningForeground
        return isServiceShown ? [host, service] : [host]
    }

    private func attachTree(_ moment: String) {
        for (index, app) in listApps().enumerated() {
            let tree = XCTAttachment(string: app.debugDescription)
            tree.name = "health-sheet-\(moment)-\(index)"
            tree.lifetime = .keepAlways
            test.add(tree)
        }
    }
}
