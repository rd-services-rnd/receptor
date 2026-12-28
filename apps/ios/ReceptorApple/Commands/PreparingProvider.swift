import Foundation
import ReceptorCore

enum PreparedCommand: Sendable {
    case ready(AskSubject, run: @Sendable () async -> CommandOutcome)
    case refused(CommandOutcome)
}

protocol PreparingProvider: CapabilityProvider {
    func prepare(_ call: IosCommandCall, caller: CommandCaller) async -> PreparedCommand
}

extension PreparingProvider {
    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        switch await prepare(call, caller: caller) {
        case .ready(_, let run): await run()
        case .refused(let outcome): outcome
        }
    }
}
