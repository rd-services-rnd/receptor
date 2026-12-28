import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("Read reports") struct ReadReportTests {
    private static let marking: Set<IosCommand> = [
        .auditList,
        .contactsSearch, .contactsGet, .contactsAdd, .contactsEdit,
        .calendarList, .calendarEvents, .calendarAdd, .calendarEdit,
        .remindersLists, .remindersList, .remindersAdd, .remindersEdit, .remindersComplete,
        .photosAlbums, .photosSearch, .photosSheet, .photosGet,
        .filesList, .filesRead, .filesFetch, .filesRequest,
        .healthRead,
    ]

    private static func buildLine(_ command: IosCommand) -> String {
        let arguments = command.arguments.filter(\.isRequired).map { _ in " x" }.joined()
        return "receptor \(command.name)\(arguments)"
    }

    private static func send(
        _ tool: McpToolName,
        _ arguments: [String: JsonValue],
        exitCode: ExitCode = .ok,
        accept: String = "application/json"
    ) async throws -> JsonValue? {
        let harness = PhoneHttpHarness()
        let token = try await harness.signIn()
        harness.state.setExitCode(exitCode)
        let body: [String: JsonValue] = [
            "jsonrpc": .string("2.0"),
            "id": .int(1),
            "method": .string("tools/call"),
            "params": .object(["name": .string(tool.rawValue), "arguments": .object(arguments)]),
        ]
        let reply = try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(),
            method: "POST",
            path: "/mcp",
            headers: ["content-type": "application/json", "accept": accept, "authorization": "Bearer \(token)"],
            body: String(decoding: try JsonValue.object(body).toJsonData(), as: UTF8.self),
            call: .member(source: DeviceSet.Handle.find("tablet"), proof: nil)
        )
        #expect(reply.status == 200)
        return reply.end[DeviceSet.readUntrustedField]
    }

    private static func run(_ line: String, exitCode: ExitCode = .ok) async throws -> JsonValue? {
        try await send(.exec, ["cmd": .string(line)], exitCode: exitCode)
    }

    @Test("Looking at a file reports a read", arguments: ["application/json", "text/event-stream"])
    func viewIsReported(accept: String) async throws {
        #expect(try await Self.send(.view, ["path": .string("files/letter.txt")], accept: accept) == .bool(true))
    }

    @Test("A command that shows other people's words reports a read", arguments: [
        "receptor files read files/letter.txt",
        "receptor calendar events",
        "receptor contacts search sam",
        "receptor reminders list",
    ])
    func readIsReported(line: String) async throws {
        #expect(try await Self.run(line) == .bool(true))
    }

    @Test("Status reports no read")
    func statusIsClean() async throws {
        #expect(try await Self.run("receptor status") == .bool(false))
    }

    @Test("Each command reports a read only if its output can hold other people's words", arguments: IosCommand.allCases)
    func everyCommandIsDeclared(command: IosCommand) async throws {
        #expect(try await Self.run(Self.buildLine(command)) == .bool(Self.marking.contains(command)))
    }

    @Test("Writing the results to a file still reports a read", arguments: [
        "receptor calendar events --out events.jsonl",
        "receptor files read files/letter.txt --out copy.txt",
    ])
    func outIsReported(line: String) async throws {
        #expect(try await Self.run(line) == .bool(true))
    }

    @Test("A read that fails shows nothing and reports no read")
    func failedReadIsClean() async throws {
        #expect(try await Self.run("receptor files read files/letter.txt", exitCode: .failed) == .bool(false))
        #expect(try await Self.send(.view, ["path": .string("files/letter.txt")], exitCode: .failed) == .bool(false))
    }

    @Test("Help reports no read, but an option value that looks like help is still a read")
    func helpIsClean() async throws {
        #expect(try await Self.run("receptor calendar events --help") == .bool(false))
        #expect(try await Self.run("receptor help") == .bool(false))
        #expect(try await Self.run("receptor calendar events --calendar --help") == .bool(true))
    }

    @Test("The warning names what was read")
    func warningNamesTheRead() async throws {
        let sessions = AgentSessions(instanceId: "instance")
        let marks = ReadMarks(sessions: sessions, clock: PhoneHttpTestClock(state: PhoneHttpTestState()))
        marks.markCommand(argv: ["calendar", "events"], stdin: nil, result: .text("Lunch"), connectionId: "c")
        #expect(sessions.findWarning(connectionId: "c", clientName: "beta") == "beta recently read Calendar")
        marks.markView(result: .text("Dear Sam"), connectionId: "c")
        #expect(sessions.findWarning(connectionId: "c", clientName: "beta")
            == "beta has just opened a file that may hold other people's words")
    }
}
