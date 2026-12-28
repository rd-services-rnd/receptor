import Foundation
import Testing
@testable import ReceptorCore

@Suite("Device transfer") struct DeviceTransferTests {
    private static let origin = "https://mcp.receptor.sh"
    private static let token = String(repeating: "t", count: 40)

    @Test("A link must be an https device link on this address with an opaque token")
    func links() {
        let url = "\(Self.origin)/f/device.\(Self.token)"
        #expect(DeviceTransfer.Link.find(origin: Self.origin, url: url)?.url == url)
        #expect(DeviceTransfer.Link.find(origin: "http://mcp.receptor.sh", url: "http://mcp.receptor.sh/f/device.\(Self.token)") == nil)
        #expect(DeviceTransfer.Link.find(origin: Self.origin, url: "https://evil.example/f/device.\(Self.token)") == nil)
        #expect(DeviceTransfer.Link.find(origin: Self.origin, url: "\(Self.origin)/f/device.short") == nil)
        #expect(DeviceTransfer.Link.find(origin: Self.origin, url: "\(url)/../x") == nil)
        #expect(DeviceTransfer.Link.find(origin: Self.origin, url: "\(Self.origin)/f/other.\(Self.token)") == nil)
    }

    @Test("Proofs are opaque tokens of 32 to 4096 characters")
    func proofs() {
        #expect(DeviceTransfer.Proof.find(String(repeating: "a", count: 32)) != nil)
        #expect(DeviceTransfer.Proof.find(String(repeating: "_", count: 4096)) != nil)
        #expect(DeviceTransfer.Proof.find(String(repeating: "a", count: 31)) == nil)
        #expect(DeviceTransfer.Proof.find(String(repeating: "a", count: 4097)) == nil)
        #expect(DeviceTransfer.Proof.find(String(repeating: "a", count: 31) + "=") == nil)
    }

    @Test("File names arrive percent-encoded and must be safe single names")
    func fileInfo() {
        let info = DeviceTransfer.FileInfo.find(source: "tablet", encoded: "my%20photo.jpg")
        #expect(info?.source.value == "tablet")
        #expect(info?.name == "my photo.jpg")
        #expect(DeviceTransfer.FileInfo.find(source: "tablet", encoded: "caf%C3%A9.txt")?.name == "café.txt")
        #expect(DeviceTransfer.FileInfo.find(source: "all", encoded: "a.jpg") == nil)
        for bad in ["", ".", "..", "%2E%2E", "a%2Fb", "a%5Cb", "a%0Ab", "%20", "a b", "a+b", "a%2", "a%zz"] {
            #expect(DeviceTransfer.FileInfo.find(source: "tablet", encoded: bad) == nil, "\(bad)")
        }
    }
}
