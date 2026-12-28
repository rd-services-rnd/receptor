import Foundation
import ReceptorProtocol

public enum IosCommandOutput {
    public static func buildResult(
        output: String,
        exitCode: ExitCode,
        durationMs: Int64,
        truncated: Bool = false,
        outputPath: String? = nil,
        timedOutAfterSeconds: Int? = nil
    ) -> ToolResult {
        let trailer = buildTrailer(
            exitCode: exitCode,
            durationMs: durationMs,
            outputPath: outputPath,
            timedOutAfterSeconds: timedOutAfterSeconds
        )
        let text = output.isEmpty ? trailer : trimTrailingNewlines(output) + "\n" + trailer
        var structured: [String: JsonValue] = [
            "exit_code": .int(Int64(exitCode.rawValue)),
            "output": .string(output),
            "truncated": .bool(truncated),
            "duration_ms": .int(durationMs),
        ]
        if let outputPath {
            structured["output_path"] = .string(outputPath)
        }
        return ToolResult.text(text, structured: .object(structured), isError: exitCode != .ok)
    }

    public static func buildRefusalResult(_ failure: CommandFailure) -> ToolResult {
        buildResult(output: ToolRefusalText.build(failure), exitCode: failure.exitCode, durationMs: 0)
    }

    public static func buildTrailer(
        exitCode: ExitCode,
        durationMs: Int64,
        outputPath: String? = nil,
        timedOutAfterSeconds: Int? = nil
    ) -> String {
        var trailer = "[exit \(exitCode.rawValue)"
        if let timedOutAfterSeconds {
            trailer += ", timed out after \(timedOutAfterSeconds) s"
        }
        trailer += ", \(formatSeconds(durationMs: durationMs)) s"
        if let outputPath {
            trailer += ", full output: \(outputPath)"
        }
        return trailer + "]"
    }

    public static func formatSeconds(durationMs: Int64) -> String {
        let tenths = (max(durationMs, 0) + 50) / 100
        return "\(tenths / 10).\(tenths % 10)"
    }

    private static func trimTrailingNewlines(_ text: String) -> String {
        var trimmed = Substring(text)
        while trimmed.last == "\n" {
            trimmed = trimmed.dropLast()
        }
        return String(trimmed)
    }
}
