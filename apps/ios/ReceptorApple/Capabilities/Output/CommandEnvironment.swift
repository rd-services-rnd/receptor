import Foundation
import ReceptorCore

struct CommandEnvironment: Sendable {
    let files: any OutputFiles
    let clock: any Clock
    let timeZone: TimeZone

    func buildTime() -> CommandTime {
        CommandTime(nowMs: clock.nowMs(), timeZone: timeZone)
    }
}
