import Foundation
import ReceptorCore

enum LinkCodeState: Equatable {
    case none
    case asking
    case answered(GatewayLinkCode, answeredAtMs: Int64)
}
