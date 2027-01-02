import Testing
@testable import Receptor

struct ModeOptionTests {
    @Test func allThreeModesExplainReadsAndChangesInOrder() {
        #expect(ModeOption.allCases.map { $0.line } == [
            "Can read shared data. Can’t make changes.",
            "Can read shared data. Asks before each change.",
            "Asks before each read or change.",
        ])
    }
}
