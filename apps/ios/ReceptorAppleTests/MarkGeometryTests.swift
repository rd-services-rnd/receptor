import Testing
@testable import Receptor

struct MarkGeometryTests {
    @Test func gapIsCentredOnTheDot() {
        #expect((MarkGeometry.gapStartDegrees + MarkGeometry.gapEndDegrees) / 2 == -MarkGeometry.dotDegrees)
    }
}
