import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("View crop") struct ViewCropTests {
    private static func isInside(_ spec: String) throws -> Bool {
        let input = try ViewInput.parse(["path": .string("a.png"), "crop": .string(spec)], recordInputFailure: { _ in })
        let crop = try #require(try input.crop.get())
        return crop.isInside(imageWidth: 40, imageHeight: 20)
    }

    @Test("A crop within the image is inside", arguments: ["0,0,40,20", "39,19,1,1", "10,5,30,15"])
    func inside(spec: String) throws {
        #expect(try Self.isInside(spec))
    }

    @Test("A crop past an edge, empty or too large is outside", arguments: [
        "30,0,20,20", "0,10,40,11", "-1,0,10,10", "0,-1,10,10", "0,0,0,10", "0,0,10,-1",
        "1,0,\(Int.max),10", "\(Int.max),0,1,10", "0,1,10,\(Int.max)", "0,\(Int.max),10,\(Int.max)", "\(Int.min),0,\(Int.max),10",
    ])
    func outside(spec: String) throws {
        #expect(try !Self.isInside(spec))
    }
}
