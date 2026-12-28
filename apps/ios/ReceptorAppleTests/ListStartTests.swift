import SwiftUI
import Testing
import UIKit
@testable import Receptor

@MainActor
struct ListStartTests {
    private struct Probe: View {
        let start: ListStart
        let onTop: (CGFloat) -> Void

        var body: some View {
            NavigationStack {
                List {
                    Section { text.bareRow() }
                }
                .receptorList(startsWith: start)
                .navigationTitle("Page")
                .toolbarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Settings", systemImage: "gearshape") {} } }
            }
        }

        private var text: some View {
            Text("First").frame(height: Dimens.row).onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: { onTop($0) }
        }
    }

    private func measureGapPt(_ start: ListStart) async throws -> CGFloat {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        var topPt: CGFloat?
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: Probe(start: start) { topPt = $0 })
        window.isHidden = false
        defer { window.isHidden = true }
        var barBottomPt: CGFloat?
        for _ in 0..<40 {
            window.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(25))
            barBottomPt = Self.findBar(in: window).map { $0.convert($0.bounds, to: nil).maxY }
        }
        return try #require(topPt) - #require(barBottomPt)
    }

    private static func findBar(in view: UIView) -> UINavigationBar? {
        (view as? UINavigationBar) ?? view.subviews.lazy.compactMap(findBar).first
    }

    @Test func aPageThatOpensWithBareTextStartsOneInsetUnderItsBar() async throws {
        let gapPt = try await measureGapPt(.bareRow)
        #expect(gapPt == Dimens.inset)
    }

    @Test func aCardUnderBareTextDoesNotAddItsOwnTopSpace() {
        let plainPt = measureHeightPt(Text("Card").bareRow())
        let stackedPt = measureHeightPt(Text("Card").bareRow(isAfterBareRow: true))
        #expect(plainPt - stackedPt == Dimens.inset)
    }

    private func measureHeightPt(_ row: some View) -> CGFloat {
        UIHostingController(rootView: row).sizeThatFits(in: CGSize(width: 390, height: CGFloat.greatestFiniteMagnitude)).height
    }

    @Test func aPageThatOpensWithACardKeepsTheSpaceIosAdds() async throws {
        let gapPt = try await measureGapPt(.card)
        #expect(ListStart.card.topMarginPt == nil)
        #expect(gapPt > Dimens.inset + Dimens.section)
    }
}
