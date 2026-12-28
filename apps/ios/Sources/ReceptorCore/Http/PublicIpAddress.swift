import Foundation

public enum PublicIpAddress {
    private struct Block {
        let prefix: [UInt8]
        let bits: Int

        func contains(_ address: [UInt8]) -> Bool {
            (0..<bits).allSatisfy { bit in
                let mask = UInt8(0x80) >> UInt8(bit % 8)
                let expected = bit / 8 < prefix.count ? prefix[bit / 8] : 0
                return address[bit / 8] & mask == expected & mask
            }
        }
    }

    private static let ipv4Bytes = 4
    private static let ipv6Bytes = 16
    private static let embeddedIpv4Offset = 12
    private static let sixToFourIpv4Offset = 2

    private static let nonPublicIpv4 = [
        Block(prefix: [0], bits: 8),
        Block(prefix: [10], bits: 8),
        Block(prefix: [100, 64], bits: 10),
        Block(prefix: [127], bits: 8),
        Block(prefix: [169, 254], bits: 16),
        Block(prefix: [172, 16], bits: 12),
        Block(prefix: [192, 0, 0], bits: 24),
        Block(prefix: [192, 0, 2], bits: 24),
        Block(prefix: [192, 168], bits: 16),
        Block(prefix: [198, 18], bits: 15),
        Block(prefix: [198, 51, 100], bits: 24),
        Block(prefix: [203, 0, 113], bits: 24),
        Block(prefix: [224], bits: 4),
        Block(prefix: [240], bits: 4),
    ]

    private static let nonPublicIpv6 = [
        Block(prefix: [0xfc], bits: 7),
        Block(prefix: [0xfe, 0x80], bits: 10),
        Block(prefix: [0xfe, 0xc0], bits: 10),
        Block(prefix: [0xff], bits: 8),
        Block(prefix: [0x20, 0x01, 0x0d, 0xb8], bits: 32),
        Block(prefix: [0x20, 0x01, 0, 0], bits: 32),
        Block(prefix: [0, 0x64, 0xff, 0x9b, 0, 0x01], bits: 48),
        Block(prefix: [0x01, 0, 0, 0, 0, 0, 0, 0], bits: 64),
        Block(prefix: [0x3f, 0xff], bits: 20),
    ]

    private static let sixToFour = Block(prefix: [0x20, 0x02], bits: 16)

    private static let ipv4InIpv6 = [
        Block(prefix: [], bits: 96),
        Block(prefix: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xff], bits: 96),
        Block(prefix: [0, 0x64, 0xff, 0x9b], bits: 96),
    ]

    public static func isPublic(_ address: [UInt8]) -> Bool {
        switch address.count {
        case ipv4Bytes:
            return !nonPublicIpv4.contains { $0.contains(address) }
        case ipv6Bytes:
            if ipv4InIpv6.contains(where: { $0.contains(address) }) {
                return isPublic(Array(address[embeddedIpv4Offset..<ipv6Bytes]))
            }
            if sixToFour.contains(address) {
                return isPublic(Array(address[sixToFourIpv4Offset..<(sixToFourIpv4Offset + ipv4Bytes)]))
            }
            return !nonPublicIpv6.contains { $0.contains(address) }
        default:
            return false
        }
    }
}
