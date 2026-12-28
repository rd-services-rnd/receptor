import SwiftUI
import Testing
import UIKit
@testable import Receptor

struct RootLayoutTests {
    @Test(arguments: [
        (UIUserInterfaceIdiom.pad, UserInterfaceSizeClass?.some(.regular), RootLayout.sidebar),
        (.pad, .some(.compact), .tabs),
        (.pad, nil, .tabs),
        (.phone, .some(.regular), .tabs),
        (.phone, .some(.compact), .tabs),
    ])
    func onlyAWideIpadWindowGetsTheSidebar(idiom: UIUserInterfaceIdiom, sizeClass: UserInterfaceSizeClass?, layout: RootLayout) {
        #expect(RootLayout.find(idiom: idiom, sizeClass: sizeClass) == layout)
    }
}
