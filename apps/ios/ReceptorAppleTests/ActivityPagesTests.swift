import Contacts
import ContactsUI
import SwiftUI
import Testing
import UIKit
@testable import Receptor

@MainActor
struct ActivityPagesTests {
    @Test(arguments: [ScenePhase.inactive, .background])
    func aShownLinkIsHiddenAsSoonAsReceptorIsNotInFront(phase: ScenePhase) {
        #expect(ActivityLinkSection.hidesLink(in: phase))
    }

    @Test func aShownLinkStaysWhileReceptorIsInFront() {
        #expect(!ActivityLinkSection.hidesLink(in: .active))
    }

    @Test func aContactPageShowsASpinnerThatItsPageCovers() throws {
        let controller = CNContactViewController(for: CNMutableContact())
        SpinnerBehind.add(to: controller)
        let content = UIView()
        controller.view.addSubview(content)

        let spinner = try #require(controller.view.subviews.first as? UIActivityIndicatorView)
        #expect(spinner.isAnimating)
        #expect(controller.view.subviews.last === content)
    }
}
