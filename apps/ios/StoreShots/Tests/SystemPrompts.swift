import XCTest
import notify

@MainActor
enum SystemPrompts {
    static let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    private static let allowLabels = ["Allow", "OK", "Continue"]
    private static let enrolmentName = "com.apple.BiometricKit.enrollmentChanged"
    private static let matchName = "com.apple.BiometricKit_Sim.pearl.match"
    private static let matchSeconds: TimeInterval = 60

    static func enrolFace() {
        var token: Int32 = 0
        notify_register_check(enrolmentName, &token)
        notify_set_state(token, 1)
        notify_post(enrolmentName)
    }

    static func matchFace(until isDone: () -> Bool) -> Bool {
        let deadline = Date().addingTimeInterval(matchSeconds)
        while Date() < deadline, !isDone() {
            allowIfShown()
            notify_post(matchName)
            wait(seconds: 0.8)
        }
        return isDone()
    }

    @discardableResult
    static func allowIfShown() -> Bool {
        let alert = springboard.alerts.firstMatch
        guard alert.exists else {
            return false
        }
        for label in allowLabels where alert.buttons[label].exists {
            alert.buttons[label].tap()
            return true
        }
        return false
    }

    static func allowAll(forSeconds seconds: TimeInterval) {
        let deadline = Date().addingTimeInterval(seconds)
        while Date() < deadline {
            allowIfShown()
            wait(seconds: 0.4)
        }
    }

    static func wait(seconds: TimeInterval) {
        RunLoop.current.run(until: Date().addingTimeInterval(seconds))
    }
}
