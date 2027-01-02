import ReceptorCore

struct CommandCaller: Sendable, Equatable {
    let connectionId: String
    let agentName: String
    let deadline: CallDeadline
    var grant = ""
    var cameraTicket: CameraSession.Ticket?

    func reserving(_ ms: Int64) -> CommandCaller {
        CommandCaller(connectionId: connectionId, agentName: agentName, deadline: deadline.reserving(ms), grant: grant, cameraTicket: cameraTicket)
    }
}

protocol CapabilityProvider: Sendable {
    var commands: Set<IosCommand> { get }
    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome
}
