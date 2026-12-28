import ReceptorCore
import ReceptorProtocol
import Testing

struct ViewRequestLineTests {
    private func build(_ options: [String: JsonValue]) throws -> String {
        let arguments = options.merging(["path": .string("~/files/./a.txt")]) { $1 }
        let input = try ViewInput.parse(arguments, recordInputFailure: { _ in })
        return try ViewRequestLine.build(agentPath: "files/a.txt", input: input, arguments: arguments)
    }

    @Test(arguments: [
        ([:], "view files/a.txt"),
        (["lines": .string("50-80")], "view files/a.txt lines=\"50-80\""),
        (["lines": .string("15-")], "view files/a.txt lines=\"15-214\""),
        (["lines": .string("0-5")], "view files/a.txt lines=\"1-5\""),
        (["crop": .string("10, 20,300,400")], "view files/a.txt crop=\"10,20,300,400\""),
        (["max_px": .int(800)], "view files/a.txt max_px=800"),
        (["max_px": .string("9999")], "view files/a.txt max_px=4096"),
        (["max_px": .string("big")], "view files/a.txt"),
        (["max_px": .int(1568), "crop": .string("0,0,9,9"), "lines": .string("7")], "view files/a.txt lines=\"7-206\" crop=\"0,0,9,9\" max_px=1568"),
    ] as [([String: JsonValue], String)])
    func theLineShowsTheOptionsThatWereGivenAsTheyWillBeUsed(options: [String: JsonValue], line: String) throws {
        #expect(try build(options) == line)
    }

    @Test(arguments: [["lines": JsonValue.string("90-10")], ["lines": .string("")], ["crop": .string("1,2,3")]])
    func anOptionThatCannotBeReadIsRefused(options: [String: JsonValue]) {
        #expect(throws: ToolInputError.self) { try build(options) }
    }
}
