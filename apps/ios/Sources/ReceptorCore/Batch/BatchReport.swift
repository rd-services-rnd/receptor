import Foundation
import ReceptorProtocol

public struct BatchReport: Sendable, Equatable {
    static let maxInlineLength = 100
    private static let indent = String(repeating: " ", count: 11)

    private let steps: [BatchStep]
    private let keepsGoing: Bool
    private var results: [String] = []
    private var errors = ""
    private var done: [Int] = []
    private var firstFailure: ExitCode?
    public private(set) var hasStopped = false

    public init(steps: [BatchStep], keepsGoing: Bool) {
        self.steps = steps
        self.keepsGoing = keepsGoing
    }

    public var exitCode: ExitCode {
        firstFailure ?? .ok
    }

    public var output: String {
        errors + results.joined(separator: "\n") + "\n"
    }

    public mutating func record(_ step: BatchStep, output: String, exitCode: ExitCode) {
        guard exitCode == .ok else {
            errors += output
            results.append("\(step.number) failed   \(step.line) (exit \(exitCode.rawValue))")
            firstFailure = firstFailure ?? exitCode
            if !keepsGoing {
                stop(after: step.number)
            }
            return
        }
        done.append(step.number)
        results.append("\(step.number) ok       \(Self.buildSaid(output, line: step.line))")
    }

    public mutating func stopForTime(before step: BatchStep) {
        errors += "receptor: The call ran out of time before step \(step.number).\n"
        firstFailure = firstFailure ?? .timeout
        stop(after: step.number - 1)
    }

    public static func buildOutOfTime() -> CommandFailure {
        CommandFailure(
            exitCode: .timeout,
            message: "The call ran out of time during this step.",
            hint: "Check whether it finished before you send it again."
        )
    }

    private mutating func stop(after number: Int) {
        let doneText = done.isEmpty ? "none" : done.map(String.init).joined(separator: ", ")
        let notRun = number < steps.count ? "\(number + 1) to \(steps.count)" : "none after \(number)"
        results.append("\(Self.indent)Done: \(doneText). Not run: \(notRun).")
        hasStopped = true
    }

    private static func buildSaid(_ output: String, line: String) -> String {
        var lines = output.components(separatedBy: "\n")
        while lines.last?.isEmpty == true {
            lines.removeLast()
        }
        guard let first = lines.first else {
            return line
        }
        if lines.count == 1, first.count <= maxInlineLength {
            return first
        }
        return ([line] + lines.map { indent + $0 }).joined(separator: "\n")
    }
}
