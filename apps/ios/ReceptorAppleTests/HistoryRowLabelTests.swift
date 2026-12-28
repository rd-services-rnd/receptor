import ReceptorCore
import SwiftUI
import Testing
import UIKit
@testable import Receptor

@MainActor
struct HistoryRowLabelTests {
    @Test func theLargestTextUsesMoreLinesWhenSpaceIsTight() {
        let item = ConnectionEvent(
            atMs: 0,
            event: .replyEnded(requestId: nil, durationMs: 61_000, outcome: .unreachable)
        )
        let row = HistoryRowLabel(item: item).dynamicTypeSize(.accessibility5)
        let host = UIHostingController(rootView: row)
        let wide = host.sizeThatFits(in: CGSize(width: 1600, height: CGFloat.greatestFiniteMagnitude))
        let narrow = host.sizeThatFits(in: CGSize(width: 280, height: CGFloat.greatestFiniteMagnitude))
        #expect(narrow.width <= 280)
        #expect(narrow.height > wide.height * 2)
    }
}
