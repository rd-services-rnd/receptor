import SwiftUI
import Testing
import UIKit
@testable import Receptor

@MainActor
struct PageActionsTests {
    private static let window = CGSize(width: 375, height: 667)
    private static let linesPastOneScreen = 40

    private struct Probe: View {
        var isShown = true
        let onBottom: (CGFloat) -> Void

        var body: some View {
            CardScreen {
                ForEach(0..<PageActionsTests.linesPastOneScreen, id: \.self) { Text("Line \($0)") }
                PageActionsAtLargeText { action }
            }
            .actionsAtStandardText(isShown: isShown) { action }
        }

        private var action: some View {
            Button("Approve") {}
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).maxY } action: { onBottom($0) }
        }
    }

    private func findBottomPt(_ textSize: DynamicTypeSize, isShown: Bool = true) async throws -> CGFloat? {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        var bottomPt: CGFloat?
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(origin: .zero, size: Self.window)
        window.rootViewController = UIHostingController(rootView: Probe(isShown: isShown) { bottomPt = $0 }.dynamicTypeSize(textSize))
        window.isHidden = false
        defer { window.isHidden = true }
        for _ in 0..<20 {
            window.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(25))
        }
        return bottomPt
    }

    @Test(arguments: DynamicTypeSize.allCases)
    func buttonsLeaveTheBottomOfTheScreenOnlyAtAccessibilitySizes(textSize: DynamicTypeSize) {
        #expect(ActionPlace.find(textSize) == (textSize >= .accessibility1 ? .pageEnd : .pinned))
    }

    @Test func buttonsStayOnScreenAtStandardText() async throws {
        let bottomPt = try #require(await findBottomPt(.large))
        #expect(bottomPt <= Self.window.height)
    }

    @Test func buttonsFollowTheContentAtTheLargestText() async throws {
        let bottomPt = try #require(await findBottomPt(.accessibility5))
        #expect(bottomPt > Self.window.height)
    }

    @Test func buttonsAreLeftOutWhenThePageHasNone() async throws {
        #expect(try await findBottomPt(.large, isShown: false) == nil)
    }

    @Test func theItemAboveApproveWrapsAtTheLargestText() {
        #expect(measureItemHeightPt("Team lunch, Friday 9 January, 12:30 to 13:30") > measureItemHeightPt("Lunch") * 1.5)
    }

    private func measureItemHeightPt(_ item: String) -> CGFloat {
        UIHostingController(rootView: RequestItemLine(item: item).dynamicTypeSize(.accessibility5))
            .sizeThatFits(in: CGSize(width: Self.window.width, height: .greatestFiniteMagnitude))
            .height
    }

    private static let linkedTitle = SectionTitle(title: "Activity", link: SectionLink(title: "See all", id: ScreenIds.homeActivity) {})

    @Test func aSectionLinkIsTallEnoughToPressAndMovesUnderItsHeadingOnlyAtAccessibilitySizes() {
        #expect(measureHeightPt(Self.linkedTitle, .large) == Dimens.sectionLink)
        #expect(measureLinkHeightPt(.accessibility5) > Dimens.section)
    }

    private func measureLinkHeightPt(_ textSize: DynamicTypeSize) -> CGFloat {
        measureHeightPt(Self.linkedTitle, textSize) - measureHeightPt(SectionTitle(title: "Activity"), textSize)
    }

    private func measureHeightPt(_ title: SectionTitle, _ textSize: DynamicTypeSize) -> CGFloat {
        UIHostingController(rootView: title.dynamicTypeSize(textSize))
            .sizeThatFits(in: CGSize(width: Dimens.readableWidth, height: .greatestFiniteMagnitude))
            .height
    }
}
