import Foundation
import ReceptorProtocol

public protocol ReceptorCommandRunner: Sendable {
    func run(
        argv: [String],
        stdin: String?,
        input: ExecInput,
        context: ToolContext
    ) async throws -> ToolResult
}

public protocol ReceptorFileViewer: Sendable {
    func view(
        input: ViewInput,
        arguments: [String: JsonValue],
        context: ToolContext
    ) async throws -> ToolResult
}

public final class ReceptorOnlyToolHost: ToolHost, Sendable {
    private let commandRunner: any ReceptorCommandRunner
    private let fileViewer: any ReceptorFileViewer
    private let readMarks: ReadMarks
    private let owner: @Sendable () -> String
    private let recordInputFailure: @Sendable (String) -> Void

    public init(
        commandRunner: any ReceptorCommandRunner,
        fileViewer: any ReceptorFileViewer,
        readMarks: ReadMarks,
        owner: @escaping @Sendable () -> String = { "the owner" },
        recordInputFailure: @escaping @Sendable (String) -> Void = { _ in }
    ) {
        self.commandRunner = commandRunner
        self.fileViewer = fileViewer
        self.readMarks = readMarks
        self.owner = owner
        self.recordInputFailure = recordInputFailure
    }

    public func tools(principal: Principal) -> [ToolDef] {
        ReceptorToolDefs.buildTools(owner: owner())
    }

    public func call(
        name: String,
        arguments: [String: JsonValue],
        context: ToolContext
    ) async throws -> ToolResult {
        switch McpToolName.find(name) {
        case .exec:
            let input = try ExecInput.parse(arguments)
            if input.isBackground {
                return buildNoShellResult(NoShell.background)
            }
            switch ReceptorCommandLine.parse(input.cmd) {
            case .refused(let what):
                return buildNoShellResult(what)
            case .accepted(let argv, let stdin):
                let result = try await commandRunner.run(
                    argv: argv,
                    stdin: stdin,
                    input: input,
                    context: context
                )
                readMarks.markCommand(argv: argv, stdin: stdin, result: result, connectionId: context.principal.connectionId)
                return result
            }
        case .view:
            let input = try ViewInput.parse(arguments, recordInputFailure: recordInputFailure)
            let result = try await fileViewer.view(input: input, arguments: arguments, context: context)
            readMarks.markView(result: result, connectionId: context.principal.connectionId)
            return result
        case nil:
            throw ToolInputError("Unknown tool: \(name)")
        }
    }

    private func buildNoShellResult(_ what: String) -> ToolResult {
        IosCommandOutput.buildRefusalResult(NoShell.buildRefusal(what))
    }
}
