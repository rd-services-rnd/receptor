import ReceptorCore

struct PerRunProvider: CapabilityProvider {
    let commands: Set<IosCommand>
    private let build: @Sendable () -> any CapabilityProvider

    init(build: @escaping @Sendable () -> any CapabilityProvider) {
        commands = build().commands
        self.build = build
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await build().run(call, caller: caller)
    }
}

struct PerRunChangeProvider: ChangeProviding {
    let build: @Sendable () -> any ChangeProviding

    func prepare(_ call: IosCommandCall, caller: CommandCaller) async throws -> PreparedChange<CommandOutcome> {
        try await build().prepare(call, caller: caller)
    }
}
