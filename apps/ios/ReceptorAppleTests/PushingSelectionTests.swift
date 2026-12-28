import SwiftUI
import Testing
@testable import Receptor

@MainActor
struct PushingSelectionTests {
    private final class Pages {
        var path: [String] = []
    }

    private let pages = Pages()

    private var selection: Binding<String?> {
        PushingSelection.build(onto: Binding(get: { pages.path }, set: { pages.path = $0 }))
    }

    @Test func aRowReportedTwiceOpensOnePage() {
        selection.wrappedValue = "contacts"
        selection.wrappedValue = "contacts"
        #expect(pages.path == ["contacts"])
    }

    @Test func clearingTheChoiceKeepsThePageOpen() {
        selection.wrappedValue = "contacts"
        selection.wrappedValue = nil
        #expect(pages.path == ["contacts"])
    }

    @Test func noRowStaysChosen() {
        selection.wrappedValue = "contacts"
        #expect(selection.wrappedValue == nil)
    }
}
