public enum StoredFileCheck: Sendable, Equatable {
    case absent
    case readable
    case unreadable
}

public enum StorageReadiness: Sendable, Equatable {
    case ready
    case waitsForFirstUnlock

    public static func decide(isProtectedDataAvailable: Bool, checkFiles: () -> [StoredFileCheck]) -> StorageReadiness {
        guard !isProtectedDataAvailable, checkFiles().contains(.unreadable) else {
            return .ready
        }
        return .waitsForFirstUnlock
    }
}
