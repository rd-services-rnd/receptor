import Foundation
import ReceptorCore
import ReceptorProtocol

struct LocationProvider: CapabilityProvider {
    static let defaultTimeoutSeconds = 30
    static let maxTimeoutSeconds = 120

    let source: any LocationSource
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.locFix, .locLast]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment, access: (.location, source)) { printer in
            switch call.command {
            case .locFix:
                return try await fix(call, printer: printer)
            default:
                guard let last = source.findLast() else {
                    throw Reasons.fail(.notFound, "The phone has no recent position.", hint: "Use receptor loc fix.")
                }
                return printer.emit(buildFix(last))
            }
        }
    }

    private func fix(_ call: IosCommandCall, printer: CommandPrinter) async throws -> CommandOutcome {
        let timeoutSeconds = try call.args.findInt("timeout") ?? Self.defaultTimeoutSeconds
        guard (1...Self.maxTimeoutSeconds).contains(timeoutSeconds) else {
            throw UsageError("--timeout needs 1 to \(Self.maxTimeoutSeconds) seconds")
        }
        let rawPower = call.args.findOpt("power") ?? LocationPower.high.rawValue
        guard let power = LocationPower(rawValue: rawPower) else {
            throw UsageError("--power is high, balanced or low, got '\(rawPower)'")
        }
        guard let fix = await source.requestFix(power: power, timeoutMs: Int64(timeoutSeconds) * CommandTime.msPerSecond) else {
            let failure = CommandFailure(exitCode: .timeout, message: "No position within \(timeoutSeconds) s.")
            return .refused(failure)
        }
        return printer.emit(buildFix(fix))
    }

    func buildFix(_ fix: LocationFix) -> CommandRecord {
        let time = environment.buildTime()
        return CommandRecord([
            "lat": .rounded(fix.latitude, places: 6),
            "lon": .rounded(fix.longitude, places: 6),
            "accuracy_m": .rounded(fix.accuracyM, places: 1),
            "altitude_m": .rounded(fix.altitudeM, places: 1),
            "speed_mps": .rounded(fix.speedMps, places: 1),
            "bearing": .rounded(fix.courseDegrees, places: 0),
            "time": .string(time.format(fix.timeMs)),
            "age_s": .int(max(0, time.nowMs - fix.timeMs) / CommandTime.msPerSecond),
        ])
    }
}
