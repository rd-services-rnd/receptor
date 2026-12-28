import ReceptorProtocol
import Testing
@testable import ReceptorCore

func expectRefusal(
    _ reason: RefusalReason,
    _ message: String? = nil,
    sourceLocation: SourceLocation = #_sourceLocation,
    _ body: () async throws -> Void
) async {
    do {
        try await body()
        Issue.record("nothing was refused", sourceLocation: sourceLocation)
    } catch {
        expectRefusal(reason, message, sourceLocation: sourceLocation) { throw error }
    }
}
