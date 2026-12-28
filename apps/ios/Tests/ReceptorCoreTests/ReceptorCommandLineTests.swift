import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

private struct CommandLineVectorFile: Decodable {
    let accepted: [AcceptedCase]
    let refused: [RefusedCase]
}

private struct AcceptedCase: Decodable {
    let line: String
    let argv: [String]
    let stdin: String?
}

private struct RefusedCase: Decodable {
    let line: String
    let what: String
}

@Suite struct ReceptorCommandLineTests {
    @Test func acceptedAndRefusedVectorsMatchKotlinParser() throws {
        let vectors = try VectorFiles.decode(CommandLineVectorFile.self, from: "receptor-command-line.json")

        for item in vectors.accepted {
            #expect(
                ReceptorCommandLine.parse(item.line) == .accepted(argv: item.argv, stdin: item.stdin),
                "Expected accepted for: \(item.line)"
            )
            #expect(ReceptorCommandLine.isOneReceptorCommand(item.line))
        }

        for item in vectors.refused {
            #expect(
                ReceptorCommandLine.parse(item.line) == .refused(what: item.what),
                "Expected refused(\(item.what)) for: \(item.line)"
            )
            #expect(!ReceptorCommandLine.isOneReceptorCommand(item.line))
        }
    }

    @Test func noShellFormatsRefusalTextWithHint() {
        let failure = NoShell.buildRefusal("`|`")
        #expect(failure.exitCode == .denied)
        #expect(failure.refusal == .noShell)
        #expect(failure.reason == "no-shell")
        #expect(failure.message == "`|` can't be used here.")
        #expect(
            NoShell.buildRefusalText("`|`")
                == "receptor: no-shell: `|` can't be used here.\nhint: This phone has no shell. Each exec runs one receptor command, with plain or quoted words.\n"
        )
    }

    @Test func toolRefusalTextOmitsNilReasonAndHint() {
        let failure = CommandFailure(exitCode: .failed, message: "not found")
        #expect(ToolRefusalText.build(failure) == "receptor: not found\n")
    }

    @Test func heredocWithCrLfBodyAndLeadingControlCharactersMatchKotlin() {
        #expect(
            ReceptorCommandLine.parse("receptor batch <<'EOF'\nstatus\r\nEOF")
                == .accepted(argv: ["batch"], stdin: "status\r\n")
        )
        #expect(
            ReceptorCommandLine.parse("\u{0007}receptor status")
                == .refused(what: "`\u{0007}`")
        )
    }
}
