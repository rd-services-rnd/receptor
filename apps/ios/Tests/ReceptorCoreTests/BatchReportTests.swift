import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct BatchReportTests {
    private static let lines = ["status", "contacts search 'Sam Lee'", "calendar delete E1", "notif post --text Done", "perms"]
    private let steps: [BatchStep]

    init() throws {
        steps = try BatchStep.parseAll(Self.lines.joined(separator: "\n"))
    }

    private func build(keepsGoing: Bool = false, _ outcomes: [(output: String, exitCode: ExitCode)]) -> BatchReport {
        var report = BatchReport(steps: steps, keepsGoing: keepsGoing)
        for (step, outcome) in zip(steps, outcomes) {
            report.record(step, output: outcome.output, exitCode: outcome.exitCode)
        }
        return report
    }

    @Test func eachStepSaysWhatItSaidOrItsOwnLine() {
        let long = String(repeating: "x", count: 101)
        let report = build([("", .ok), ("one line\n", .ok), ("{\"a\":1}\n{\"b\":2}\n", .ok), (long + "\n", .ok), (String(long.dropLast()), .ok)])
        #expect(report.output == """
        1 ok       status
        2 ok       one line
        3 ok       calendar delete E1
                   {"a":1}
                   {"b":2}
        4 ok       notif post --text Done
                   \(long)
        5 ok       \(long.dropLast())

        """)
        #expect(report.exitCode == .ok)
        #expect(!report.hasStopped)
    }

    @Test func theFirstFailureStopsAndSaysWhatRan() {
        let report = build([("on", .ok), ("", .ok), ("receptor: failed: No.\n", .failed)])
        #expect(report.output == """
        receptor: failed: No.
        1 ok       on
        2 ok       contacts search 'Sam Lee'
        3 failed   calendar delete E1 (exit 1)
                   Done: 1, 2. Not run: 4 to 5.

        """)
        #expect(report.exitCode == .failed)
        #expect(report.hasStopped)
    }

    @Test func aFailureOnTheFirstOrLastStepSaysNone() {
        #expect(build([("", .denied)]).output.hasSuffix("           Done: none. Not run: 2 to 5.\n"))
        #expect(build([("", .ok), ("", .ok), ("", .ok), ("", .ok), ("", .failed)]).output
            .hasSuffix("           Done: 1, 2, 3, 4. Not run: none after 5.\n"))
    }

    @Test func keepingGoingRunsOnAndAnswersWithTheFirstFailure() {
        let report = build(keepsGoing: true, [("a", .ok), ("no\n", .denied), ("c", .ok), ("never\n", .failed), ("e", .ok)])
        #expect(report.output == """
        no
        never
        1 ok       a
        2 failed   contacts search 'Sam Lee' (exit 77)
        3 ok       c
        4 failed   notif post --text Done (exit 1)
        5 ok       e

        """)
        #expect(report.exitCode == .denied)
        #expect(!report.hasStopped)
    }

    @Test(arguments: [false, true])
    func whenTheTimeIsUpItSaysWhatRanAndWhatDidNot(keepsGoing: Bool) {
        var report = build(keepsGoing: keepsGoing, [("a", .ok), ("b", .ok)])
        report.stopForTime(before: steps[2])
        #expect(report.output == """
        receptor: The call ran out of time before step 3.
        1 ok       a
        2 ok       b
                   Done: 1, 2. Not run: 3 to 5.

        """)
        #expect(report.exitCode == .timeout)
        #expect(report.hasStopped)
    }

    @Test func aStepThatFailedEarlierIsNotCountedAsDone() {
        var report = build(keepsGoing: true, [("a", .ok), ("", .failed), ("c", .ok)])
        report.stopForTime(before: steps[3])
        #expect(report.output.hasSuffix("           Done: 1, 3. Not run: 4 to 5.\n"))
        #expect(report.exitCode == .failed)
    }
}
