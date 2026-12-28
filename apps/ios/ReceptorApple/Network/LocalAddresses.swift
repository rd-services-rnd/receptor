import Darwin
import Foundation
import ReceptorCore

enum LocalAddresses {
    static let loopback = "127.0.0.1"
    private static let wifiPrefix = "en"
    private static let tunnelPrefix = "utun"

    static func list() -> [String] {
        var head: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&head) == 0, let first = head else {
            return []
        }
        defer { freeifaddrs(head) }
        var addresses: [String] = []
        for pointer in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let entry = pointer.pointee
            guard let socketAddress = entry.ifa_addr, socketAddress.pointee.sa_family == UInt8(AF_INET) else {
                continue
            }
            let name = String(cString: entry.ifa_name)
            guard let address = toText(socketAddress), isUsable(interface: name, address: address) else {
                continue
            }
            if !addresses.contains(address) {
                addresses.append(address)
            }
        }
        return addresses
    }

    static func isUsable(interface: String, address: String) -> Bool {
        if interface.hasPrefix(wifiPrefix) {
            return address != loopback
        }
        return interface.hasPrefix(tunnelPrefix) && isTailnetAddress(address)
    }

    private static func toText(_ address: UnsafeMutablePointer<sockaddr>) -> String? {
        var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
        let length = socklen_t(address.pointee.sa_len)
        guard getnameinfo(address, length, &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 else {
            return nil
        }
        return String(decoding: host.prefix { $0 != 0 }.map { UInt8(bitPattern: $0) }, as: UTF8.self)
    }
}
