import Foundation
import ReceptorCore
import ReceptorProtocol

enum CapabilityRun {
    static func run(
        _ call: IosCommandCall,
        caller: CommandCaller,
        environment: CommandEnvironment,
        access: (ability: IosAbility, source: any IosAccessSource)? = nil,
        body: (CommandPrinter) async throws -> CommandOutcome
    ) async -> CommandOutcome {
        do {
            let printer = try CommandPrinter.parse(call, files: environment.files.scoped(to: caller.connectionId))
            if let access, let failure = await IosAccessCheck.requireRead(access.ability, source: access.source) {
                return .refused(failure)
            }
            return try await body(printer)
        } catch {
            return toOutcome(error, command: call.command)
        }
    }

    static func toOutcome(_ error: any Error, command: IosCommand) -> CommandOutcome {
        if let error = error as? UsageError {
            return .usage(command, message: error.message)
        }
        if let failure = error as? CommandFailure {
            return .refused(failure)
        }
        AppLog.record(.capabilityFailed)
        return .refused(Reasons.fail(.failed, "iOS couldn't finish \(command.name)."))
    }
}
