import Foundation
import Testing
@testable import ReceptorCore

@Suite struct ParsedArgsTests {
    private let options = [
        CommandOption(name: "number", value: "N", help: ""),
        CommandOption(name: "json", value: nil, help: ""),
    ]

    @Test func parsesOptionsAndPositionalsWithoutDiscardingRepeatedValues() throws {
        let args = try ParsedArgs.parse(
            argv: ["first", "--number=1", "--number", "-2", "--json", "-h", "--", "--number", "last", "-"],
            options: options
        )
        #expect(args.positionals == ["first", "--number", "last", "-"])
        #expect(args.listAll("number") == ["1", "-2"])
        #expect(args.findOpt("number") == "-2")
        #expect(try args.findInt("number") == -2)
        #expect(args.hasFlag("json"))
        #expect(args.hasFlag("help"))
        #expect(try args.getPositional(at: 0, label: "first") == "first")
    }

    @Test func optionErrorsKeepExactTextAndOrder() throws {
        let cases: [([String], String)] = [
            (["--missing", "--json=yes"], "unknown option --missing"),
            (["--json=yes"], "--json takes no value"),
            (["--number"], "--number needs a value (N)"),
            (["-n"], "unknown option -n (use --long-form options)"),
        ]
        for (argv, expected) in cases {
            #expect(throws: UsageError(expected)) {
                try ParsedArgs.parse(argv: argv, options: options)
            }
        }

        let overflow = try ParsedArgs.parse(argv: ["--number", "2147483648"], options: options)
        #expect(throws: UsageError("--number needs a whole number, got '2147483648'")) {
            try overflow.findInt("number")
        }
        #expect(throws: UsageError("missing point")) {
            try overflow.getPositional(at: 0, label: "point")
        }
    }
}
