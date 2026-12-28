import Foundation
import Synchronization

final class ScopedAccess: Sendable {
    let url: URL
    private let isOpen: Mutex<Bool>

    private init(url: URL, isScoped: Bool) {
        self.url = url
        isOpen = Mutex(isScoped)
    }

    static func open(_ url: URL) -> ScopedAccess? {
        let isScoped = url.startAccessingSecurityScopedResource()
        guard isScoped || FileManager.default.isReadableFile(atPath: url.path(percentEncoded: false)) else {
            return nil
        }
        return ScopedAccess(url: url, isScoped: isScoped)
    }

    func end() {
        let wasOpen = isOpen.withLock { isOpen in
            defer { isOpen = false }
            return isOpen
        }
        if wasOpen {
            url.stopAccessingSecurityScopedResource()
        }
    }

    deinit {
        end()
    }
}
