import Foundation
import ReceptorCore
import ReceptorProtocol

struct MotionProvider: CapabilityProvider {
    static let maxDurationMs: Int64 = 60_000

    let source: any MotionSource
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.sensorList, .sensorRead]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        guard call.command == .sensorRead else {
            return await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
                try printer.emitList(SensorType.allCases.map(buildSensor), environment: environment)
            }
        }
        let rawType = call.positionals[0]
        guard let type = SensorType(rawValue: rawType) else {
            let names = SensorType.allCases.map(\.rawValue).joined(separator: ", ")
            return .usage(call.command, message: "unknown sensor '\(rawType)'; use one of \(names)")
        }
        let access = type.needsMotionAccess ? (IosAbility.motion, source as any IosAccessSource) : nil
        return await CapabilityRun.run(call, caller: caller, environment: environment, access: access) { printer in
            try await read(type, call: call, printer: printer)
        }
    }

    private func read(_ type: SensorType, call: IosCommandCall, printer: CommandPrinter) async throws -> CommandOutcome {
        guard source.isAvailable(type) else {
            throw Reasons.fail(.unavailable, "This phone has no \(type.rawValue).")
        }
        if let days = try StepDays.parse(call.args) {
            return try await readStepDays(days, type: type, call: call, printer: printer)
        }
        let rate = try SensorRate.parse(call.args)
        let durationMs = try call.args.findOpt("duration").map { try CommandTime.parseDurationMs($0, option: "duration") }
        if let durationMs, durationMs > Self.maxDurationMs {
            throw UsageError("--duration can be at most \(Self.maxDurationMs / CommandTime.msPerSecond)s")
        }
        let samples = await source.read(type, durationMs: durationMs ?? 0, rate: rate)
        let time = environment.buildTime()
        let records = samples.map { buildSample(type, sample: $0, time: time) }
        guard durationMs != nil || printer.outPath != nil else {
            guard let first = records.first else {
                throw Reasons.fail(.failed, "The \(type.rawValue) gave no reading.")
            }
            return printer.emit(first)
        }
        return try printer.emitList(records, environment: environment)
    }

    private func readStepDays(
        _ count: Int, type: SensorType, call: IosCommandCall, printer: CommandPrinter
    ) async throws -> CommandOutcome {
        guard type == .pedometer, call.args.findOpt("duration") == nil, call.args.findOpt("rate") == nil else {
            throw UsageError("--days works only with pedometer, and without --duration or --rate")
        }
        var records: [CommandRecord] = []
        for day in StepDays.listComplete(count, nowMs: environment.clock.nowMs(), zone: environment.timeZone) {
            guard let steps = await source.countSteps(day), steps > 0 else {
                continue
            }
            records.append(CommandRecord(["date": .string(day.date), "steps": .count(steps)]))
        }
        let listed = try printer.emitList(records, empty: StepDays.emptyText, environment: environment)
        return .ok(listed.output + printer.renderNotes(StepDays.listNotes(counted: records.count)))
    }

    private func buildSensor(_ type: SensorType) -> CommandRecord {
        CommandRecord([
            "type": .string(type.rawValue),
            "name": .string(type.name),
            "unit": .string(type.unit),
            "available": .bool(source.isAvailable(type)),
        ])
    }

    private func buildSample(_ type: SensorType, sample: SensorSample, time: CommandTime) -> CommandRecord {
        CommandRecord([
            "type": .string(type.rawValue),
            "time": .string(time.format(sample.timeMs)),
            "values": .array(sample.values.compactMap { .rounded($0, places: 4) }),
            "unit": .string(type.unit),
        ])
    }
}
