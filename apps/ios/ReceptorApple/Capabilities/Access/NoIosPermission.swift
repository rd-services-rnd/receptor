import Foundation
import ReceptorCore

struct NoIosPermission: IosAccessSource {
    func findAccess() -> IosAccess {
        .granted
    }

    func askAccess() async -> IosAccess {
        .granted
    }
}
