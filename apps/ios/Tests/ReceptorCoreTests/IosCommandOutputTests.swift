import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("IosCommandOutput") struct IosCommandOutputTests {
    @Test("Output gets the exit and seconds trailer and the structured fields")
    func successResult() {
        let result = IosCommandOutput.buildResult(output: "3 contacts\n", exitCode: .ok, durationMs: 1250)
        #expect(result.content == [ToolResult.textContent("3 contacts\n[exit 0, 1.3 s]")])
        #expect(result.isError == false)
        #expect(result.structured == .object([
            "exit_code": .int(0),
            "output": .string("3 contacts\n"),
            "truncated": .bool(false),
            "duration_ms": .int(1250),
        ]))
    }

    @Test("A failing exit marks the result as an error and keeps every trailing part")
    func failureWithTimeoutAndPath() {
        let result = IosCommandOutput.buildResult(
            output: "partial\n\n",
            exitCode: .timeout,
            durationMs: 30_049,
            truncated: true,
            outputPath: "/tmp/out.txt",
            timedOutAfterSeconds: 30
        )
        #expect(result.content == [ToolResult.textContent(
            "partial\n[exit 124, timed out after 30 s, 30.0 s, full output: /tmp/out.txt]"
        )])
        #expect(result.isError)
        #expect(result.structured?.objectValue?["truncated"] == .bool(true))
        #expect(result.structured?.objectValue?["output_path"] == .string("/tmp/out.txt"))
    }

    @Test("Empty output is only the trailer")
    func emptyOutput() {
        let result = IosCommandOutput.buildResult(output: "", exitCode: .ok, durationMs: 0)
        #expect(result.content == [ToolResult.textContent("[exit 0, 0.0 s]")])
    }

    @Test("Seconds round half up to one decimal", arguments: [
        (Int64(0), "0.0"), (49, "0.0"), (50, "0.1"), (949, "0.9"), (950, "1.0"), (12_345, "12.3"), (-5, "0.0"),
    ])
    func seconds(durationMs: Int64, expected: String) {
        #expect(IosCommandOutput.formatSeconds(durationMs: durationMs) == expected)
    }

    @Test("A no-shell refusal keeps its exact text and fields")
    func noShellRefusal() async throws {
        let host = ReceptorOnlyToolHost(commandRunner: UnusedRunner(), fileViewer: UnusedViewer(), readMarks: .unused)
        let principal = Principal(connectionId: "c", clientId: "k", clientName: "Claude", grant: "g", execMode: .receptor)
        let result = try await host.call(
            name: "exec",
            arguments: ["cmd": .string("ls -la")],
            context: ToolContext(principal: principal, clientName: nil, progress: { _ in })
        )
        let output = "receptor: no-shell: a program other than receptor can't be used here.\n"
            + "hint: This phone has no shell. Each exec runs one receptor command, with plain or quoted words.\n"
        #expect(result.content == [ToolResult.textContent(
            "receptor: no-shell: a program other than receptor can't be used here.\n"
                + "hint: This phone has no shell. Each exec runs one receptor command, with plain or quoted words.\n"
                + "[exit 77, 0.0 s]"
        )])
        #expect(result.isError)
        #expect(result.structured == .object([
            "exit_code": .int(77),
            "output": .string(output),
            "truncated": .bool(false),
            "duration_ms": .int(0),
        ]))
    }
}

private struct UnusedRunner: ReceptorCommandRunner {
    func run(argv: [String], stdin: String?, input: ExecInput, context: ToolContext) async throws -> ToolResult {
        Issue.record("The runner must not run")
        return ToolResult.text("")
    }
}

private struct UnusedViewer: ReceptorFileViewer {
    func view(input: ViewInput, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        Issue.record("The viewer must not run")
        return ToolResult.text("")
    }
}
