import Darwin
import Foundation

enum HostAddressLookup {
    static func list(host: String) async -> [[UInt8]]? {
        await Task.detached { listBlocking(host: host) }.value
    }

    private static func listBlocking(host: String) -> [[UInt8]]? {
        var hints = addrinfo()
        hints.ai_family = AF_UNSPEC
        hints.ai_socktype = SOCK_STREAM
        var first: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, nil, &hints, &first) == 0 else {
            return nil
        }
        defer { freeaddrinfo(first) }
        var addresses: [[UInt8]] = []
        var next = first
        while let entry = next {
            if let found = toBytes(entry.pointee) {
                addresses.append(found)
            }
            next = entry.pointee.ai_next
        }
        return addresses
    }

    private static func toBytes(_ entry: addrinfo) -> [UInt8]? {
        guard let socketAddress = entry.ai_addr else {
            return nil
        }
        switch entry.ai_family {
        case AF_INET:
            var address = socketAddress.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee.sin_addr }
            return withUnsafeBytes(of: &address) { Array($0) }
        case AF_INET6:
            var address = socketAddress.withMemoryRebound(to: sockaddr_in6.self, capacity: 1) { $0.pointee.sin6_addr }
            return withUnsafeBytes(of: &address) { Array($0) }
        default:
            return nil
        }
    }
}
