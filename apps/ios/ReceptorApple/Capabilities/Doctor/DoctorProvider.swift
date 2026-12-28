import ReceptorCore

struct DoctorProvider: CapabilityProvider {
    let readFacts: @Sendable () async -> DoctorFacts
    let environment: CommandEnvironment
    let commands: Set<IosCommand> = [.doctor]

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let report = DoctorReport(await readFacts())
            guard printer.isJson || printer.fields != nil else {
                return .ok(report.toText())
            }
            return printer.emit(CommandRecord(fields: report.fields.map { CommandField(key: $0.key, value: $0.value) }))
        }
    }
}
