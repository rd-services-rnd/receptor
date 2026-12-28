import Foundation
import ReceptorCore

protocol IosAccessSource: Sendable {
    func findAccess() -> IosAccess
    func askAccess() async -> IosAccess
    func refresh() async
}

extension IosAccessSource {
    func refresh() async {}
}
