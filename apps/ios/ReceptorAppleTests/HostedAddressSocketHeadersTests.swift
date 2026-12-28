import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
struct HostedAddressSocketHeadersTests {
    @Test func thePhoneSocketNamesThisDevice() {
        let headers = HostedAddress.readSocketHeaders()
        #expect(headers.deviceName == UIDevice.current.name)
        #expect(headers.toPairs().contains { $0.0 == PhoneSocketHeaders.deviceNameHeader && $0.1 == UIDevice.current.name })
    }
}
