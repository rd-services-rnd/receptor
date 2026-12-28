import Foundation
import ReceptorCore
@testable import Receptor

final class InMemoryActivityReferenceStore: ActivityReferenceStore, @unchecked Sendable {
    private let lock = NSLock()
    private var file = ActivityReferencesFile.empty

    func find() -> ActivityReferencesFile {
        lock.withLock { file }
    }

    func update(_ change: (ActivityReferencesFile) -> ActivityReferencesFile) -> Bool {
        lock.withLock { file = change(file) }
        return true
    }
}

extension ActivityReferences {
    static func buildInMemory() -> ActivityReferences {
        ActivityReferences(store: InMemoryActivityReferenceStore(), recordFailure: { _ in })
    }
}
