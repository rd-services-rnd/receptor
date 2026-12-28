import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

private struct RecordedCommand: Equatable, Sendable {
    let argv: [String]
    let stdin: String?
    let timeoutSeconds: Int
    let cwd: String?
}

private final class StubCommandRunner: ReceptorCommandRunner, @unchecked Sendable {
    private let lock = NSLock()
    private var calls: [RecordedCommand] = []

    func run(
        argv: [String],
        stdin: String?,
        input: ExecInput,
        context: ToolContext
    ) async throws -> ToolResult {
        lock.withLock {
            calls.append(
                RecordedCommand(
                    argv: argv,
                    stdin: stdin,
                    timeoutSeconds: input.timeoutSeconds,
                    cwd: input.cwd
                )
            )
        }
        return ToolResult.text("ok \(argv.joined(separator: " "))")
    }

    func recordedCalls() -> [RecordedCommand] {
        lock.withLock { calls }
    }
}

private final class StubFileViewer: ReceptorFileViewer, @unchecked Sendable {
    private let lock = NSLock()
    private var paths: [String] = []

    func view(
        input: ViewInput,
        arguments: [String: JsonValue],
        context: ToolContext
    ) async throws -> ToolResult {
        lock.withLock { paths.append(input.path) }
        return ToolResult.text("viewed \(input.path)")
    }

    func recordedPaths() -> [String] {
        lock.withLock { paths }
    }
}

private final class InputFailureBox: @unchecked Sendable {
    private let lock = NSLock()
    private var items: [String] = []

    func record(_ message: String) {
        lock.withLock { items.append(message) }
    }

    func list() -> [String] {
        lock.withLock { items }
    }
}

@Suite struct McpReceptorHostTests {
    private let shellModePrincipal = Principal(
        connectionId: "conn1",
        clientId: "client1",
        clientName: "Claude",
        grant: "grant1",
        execMode: .shell
    )

    private func makeContext(principal: Principal? = nil) -> ToolContext {
        ToolContext(
            principal: principal ?? shellModePrincipal,
            clientName: "Claude",
            progress: { _ in }
        )
    }

    @Test func execInputParsesDefaultsAndClampsTimeout() throws {
        #expect(throws: ToolInputError.self) {
            try ExecInput.parse([:])
        }
        #expect(throws: ToolInputError.self) {
            try ExecInput.parse(["cmd": .string("   ")])
        }

        let defaults = try ExecInput.parse(["cmd": .string("receptor status")])
        #expect(defaults.cmd == "receptor status")
        #expect(defaults.timeoutSeconds == 120)
        #expect(defaults.cwd == nil)
        #expect(!defaults.isBackground)

        let clampedLow = try ExecInput.parse(["cmd": .string("receptor status"), "timeout_s": .int(0)])
        #expect(clampedLow.timeoutSeconds == 1)

        let clampedHigh = try ExecInput.parse([
            "cmd": .string("receptor status"),
            "timeout_s": .int(9999),
            "cwd": .string("/tmp"),
            "background": .bool(true),
        ])
        #expect(clampedHigh.timeoutSeconds == 3600)
        #expect(clampedHigh.cwd == "/tmp")
        #expect(clampedHigh.isBackground)

        let hugeDoubleTimeout = try ExecInput.parse([
            "cmd": .string("receptor status"),
            "timeout_s": .double(9_223_372_036_854_775_808.0),
        ])
        #expect(hugeDoubleTimeout.timeoutSeconds == 3600)

        let hugeStringTimeout = try ExecInput.parse([
            "cmd": .string("receptor status"),
            "timeout_s": .string("9223372036854775808"),
        ])
        #expect(hugeStringTimeout.timeoutSeconds == 3600)

        let negativeHugeTimeout = try ExecInput.parse([
            "cmd": .string("receptor status"),
            "timeout_s": .double(-9_223_372_036_854_775_808.0),
        ])
        #expect(negativeHugeTimeout.timeoutSeconds == 1)
    }

    @Test func viewInputParsesCropLinesAndMaxPx() throws {
        #expect(throws: ToolInputError.self) {
            try ViewInput.parse([:], recordInputFailure: { _ in })
        }

        let failures = InputFailureBox()
        let valid = try ViewInput.parse(
            [
                "path": .string("notes.txt"),
                "crop": .string("10, 20, 300, 400"),
                "max_px": .int(9999),
                "lines": .string("50-80"),
            ],
            recordInputFailure: { failures.record($0) }
        )
        #expect(valid.path == "notes.txt")
        #expect(try valid.crop.get() == ViewInput.Crop(x: 10, y: 20, width: 300, height: 400))
        #expect(valid.maxPx == 4096)
        #expect(try valid.lines.get() == ViewInput.LineRange(first: 50, last: 80))
        #expect(failures.list().isEmpty)

        let openEnd = try ViewInput.parse(
            ["path": .string("a.txt"), "lines": .string("15-"), "max_px": .int(10)],
            recordInputFailure: { failures.record($0) }
        )
        #expect(openEnd.maxPx == 64)
        #expect(try openEnd.lines.get() == ViewInput.LineRange(first: 15, last: 214))

        let hugeMaxPx = try ViewInput.parse(
            ["path": .string("a.txt"), "max_px": .double(9_223_372_036_854_775_808.0)],
            recordInputFailure: { failures.record($0) }
        )
        #expect(hugeMaxPx.maxPx == 4096)

        let invalid = try ViewInput.parse(
            ["path": .string("a.txt"), "crop": .string("1,2,3"), "lines": .string("90-10")],
            recordInputFailure: { failures.record($0) }
        )
        #expect(throws: ToolInputError.self) { _ = try invalid.crop.get() }
        #expect(throws: ToolInputError.self) { _ = try invalid.lines.get() }
        #expect(failures.list() == ["Invalid view crop", "Invalid view lines"])
    }

    @Test func viewOutcomeCodableMatchesProtocolTags() throws {
        let outcomes: [ViewOutcome] = [
            .outsideRoots(path: "/etc/x"),
            .missing(path: "a"),
            .folder(path: "d"),
            .unreadable(path: "u"),
            .undecodable(path: "i.png"),
            .binary(path: "b", sizeBytes: 42),
            .inputRefused(message: "crop is x,y,w,h in pixels"),
            .image(
                path: "p.jpg",
                mimeType: "image/jpeg",
                width: 100,
                height: 50,
                sourceWidth: 200,
                sourceHeight: 100,
                crop: [0, 0, 200, 100]
            ),
            .text(first: 1, last: 200, more: true, cut: false),
        ]
        for outcome in outcomes {
            let encoded = try JSONEncoder().encode(outcome)
            let decoded = try JSONDecoder().decode(ViewOutcome.self, from: encoded)
            #expect(decoded == outcome)
            let json = try JsonValue.parseData(encoded)
            #expect(json["type"]?.stringValue == outcome.typeName)
        }
    }

    @Test func receptorOnlyHostAcceptsReceptorAndRefusesShellAndBackground() async throws {
        let runner = StubCommandRunner()
        let viewer = StubFileViewer()
        let host = ReceptorOnlyToolHost(
            commandRunner: runner,
            fileViewer: viewer,
            readMarks: .unused,
            owner: { "Alex" }
        )

        #expect(host.tools(principal: shellModePrincipal).map(\.title) == [
            "Run a receptor command on the phone",
            "Look at a file on the phone",
        ])

        let execOk = try await host.call(
            name: "exec",
            arguments: ["cmd": .string("receptor batch <<'EOF'\nstatus\nEOF")],
            context: makeContext()
        )
        #expect(!execOk.isError)
        #expect(runner.recordedCalls() == [
            RecordedCommand(argv: ["batch"], stdin: "status\n", timeoutSeconds: 120, cwd: nil),
        ])

        let backgroundRefused = try await host.call(
            name: "exec",
            arguments: ["cmd": .string("receptor status"), "background": .bool(true)],
            context: makeContext()
        )
        #expect(backgroundRefused.isError)
        #expect(backgroundRefused.structured?["exit_code"]?.intValue == 77)
        #expect(backgroundRefused.content.first?["text"]?.stringValue?.contains("no-shell") == true)

        let shellRefused = try await host.call(
            name: "exec",
            arguments: ["cmd": .string("receptor status | head")],
            context: makeContext()
        )
        #expect(shellRefused.isError)
        #expect(shellRefused.structured?["exit_code"]?.intValue == 77)
        #expect(shellRefused.content.first?["text"]?.stringValue?.contains("no-shell") == true)
        #expect(runner.recordedCalls().count == 1)

        let viewOk = try await host.call(
            name: "view",
            arguments: ["path": .string("photo.jpg")],
            context: makeContext()
        )
        #expect(!viewOk.isError)
        #expect(viewer.recordedPaths() == ["photo.jpg"])

        await #expect(throws: ToolInputError.self) {
            try await host.call(name: "unknown", arguments: [:], context: makeContext())
        }
    }

    @Test func agentsAreToldToReadTheGuideBeforeTheCommandList() throws {
        for text in [ReceptorToolDefs.instructions, ReceptorToolDefs.buildExec(owner: "Alex").description] {
            let guide = try #require(text.range(of: "Run `receptor skill` first"))
            let commandList = try #require(text.range(of: "then `receptor help`"))
            #expect(guide.upperBound <= commandList.lowerBound)
        }
    }

    @Test func agentsAreToldThatChangesAskOnThePhone() {
        let description = ReceptorToolDefs.buildExec(owner: "Alex").description
        #expect(description.contains("running a shortcut ask Alex on the phone each time"))
        #expect(!description.contains("acting don't ask"))
    }

    @Test func liveToolsListMatchesProtocolMcpToolsJsonInReceptorMode() async throws {
        let packageRoot = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
        let protocolUrl = packageRoot.appendingPathComponent("../../protocol/mcp-tools.json").standardizedFileURL
        let document = try JSONDecoder().decode(McpToolsDocument.self, from: Data(contentsOf: protocolUrl))
        let expectedContracts = document.tools.map { $0.resolved(for: .receptor) }
        let expectedData = try JSONEncoder().encode(expectedContracts)
        let expectedArray = try JsonValue.parseData(expectedData).arrayValue ?? []

        let host = ReceptorOnlyToolHost(commandRunner: StubCommandRunner(), fileViewer: StubFileViewer(), readMarks: .unused, owner: { "Alex" })
        let server = McpServer(
            host: host,
            serverName: "receptor",
            serverVersion: "1.0",
            instructions: ReceptorToolDefs.instructions,
            recordInputFailure: { _ in }
        )
        let body = """
        {"jsonrpc":"2.0","id":1,"method":"tools/list","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}
        """
        let headers: (String) -> String? = { name in
            switch name.lowercased() {
            case "mcp-protocol-version": "2026-07-28"
            case "mcp-method": "tools/list"
            default: nil
            }
        }
        guard case .ok(let req) = server.parse(body: body, header: headers) else {
            Issue.record("Expected tools/list parse ok")
            return
        }
        let reply = try await server.execute(req, principal: shellModePrincipal)
        let actualTools = reply.body?["result"]?.objectValue?["tools"]?.arrayValue ?? []
        let strippedTools = actualTools.map(stripDescriptions)
        #expect(strippedTools == expectedArray)
    }

    private func stripDescriptions(_ tool: JsonValue) -> JsonValue {
        guard var obj = tool.objectValue else { return tool }
        obj.removeValue(forKey: "description")
        if var schema = obj["inputSchema"]?.objectValue,
           let props = schema["properties"]?.objectValue {
            let strippedProps = props.mapValues { prop -> JsonValue in
                guard var propObj = prop.objectValue else { return prop }
                propObj.removeValue(forKey: "description")
                return .object(propObj)
            }
            schema["properties"] = .object(strippedProps)
            obj["inputSchema"] = .object(schema)
        }
        return .object(obj)
    }
}
