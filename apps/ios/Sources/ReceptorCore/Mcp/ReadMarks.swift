public struct ReadMarks: Sendable {
    private let sessions: AgentSessions
    private let clock: any Clock

    public init(sessions: AgentSessions, clock: any Clock) {
        self.sessions = sessions
        self.clock = clock
    }

    func markCommand(argv: [String], stdin: String?, result: ToolResult, connectionId: String) {
        guard let call = Self.findCallUnlessRunnerRefusedIt(argv: argv, stdin: stdin), !call.isHelpWanted else {
            return
        }
        mark(call.command.othersWords, result: result, connectionId: connectionId)
    }

    public func markStep(_ command: IosCommand, connectionId: String) {
        mark(command.othersWords, connectionId: connectionId)
    }

    func markView(result: ToolResult, connectionId: String) {
        mark(.inFile, result: result, connectionId: connectionId)
    }

    private func mark(_ words: OthersWords, result: ToolResult, connectionId: String) {
        guard !result.isError else {
            return
        }
        mark(words, connectionId: connectionId)
    }

    private func mark(_ words: OthersWords, connectionId: String) {
        guard let taint = words.buildTaint(nowMs: clock.nowMs()) else {
            return
        }
        sessions.mark(connectionId: connectionId, taint: taint)
    }

    private static func findCallUnlessRunnerRefusedIt(argv: [String], stdin: String?) -> IosCommandCall? {
        try? IosCommandCall.parse(argv: argv, stdin: stdin)
    }
}
