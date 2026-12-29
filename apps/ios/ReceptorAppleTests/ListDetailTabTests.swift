import SwiftUI
import Testing
import UIKit
@testable import Receptor

@MainActor
struct ListDetailTabTests {
    private static let beforeTurnPt = CGSize(width: 600, height: 900)
    private static let afterTurnPt = CGSize(width: 669, height: 900)

    private func withSplit<Result>(
        entry: Int?,
        textSize: DynamicTypeSize = .large,
        read: (UIViewController, UISplitViewController) async throws -> Result
    ) async throws -> Result {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let page = UIHostingController(rootView: ListDetailTab(selection: entry) { List {} } detail: { Color.clear }.dynamicTypeSize(textSize))
        page.traitOverrides.horizontalSizeClass = .regular
        let holder = UIViewController()
        holder.addChild(page)
        holder.view.addSubview(page.view)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = holder
        window.isHidden = false
        defer { window.isHidden = true }
        try await settle(page, sizePt: Self.beforeTurnPt)
        return try await read(page, try #require(Self.findSplit(in: page)))
    }

    private func isListShownAfterTurning(entry: Int?, systemChange: (UISplitViewController) -> Void) async throws -> Bool {
        try await withSplit(entry: entry) { page, split in
            systemChange(split)
            try await settle(page, sizePt: Self.beforeTurnPt)
            try await settle(page, sizePt: Self.afterTurnPt)
            return split.displayMode != .secondaryOnly
        }
    }

    private func settle(_ page: UIViewController, sizePt: CGSize) async throws {
        page.view.frame.size = sizePt
        for _ in 0..<30 {
            page.view.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(25))
        }
    }

    private static func findSplit(in page: UIViewController) -> UISplitViewController? {
        (page as? UISplitViewController) ?? page.children.lazy.compactMap(findSplit).first
    }

    @Test func aListTheSystemHidComesBackWhileNothingIsChosen() async throws {
        #expect(try await isListShownAfterTurning(entry: nil) { $0.hide(.primary) })
    }

    @Test func aListTheSystemOpenedLeavesAChosenEntryUncovered() async throws {
        #expect(try await !isListShownAfterTurning(entry: 1) { $0.show(.primary) })
    }

    @Test func theBackButtonIsDrawnAgainWhenTheLayoutTurnsCompact() async throws {
        let hidden = try await withSplit(entry: 1) { page, split in
            let shown = try #require(split.viewController(for: .secondary))
            let item = ((shown as? UINavigationController)?.topViewController ?? shown).navigationItem
            var states: [Bool] = []
            let watch = item.observe(\.hidesBackButton, options: .new) { _, change in states.append(change.newValue ?? false) }
            defer { watch.invalidate() }
            page.traitOverrides.horizontalSizeClass = .compact
            try await settle(page, sizePt: Self.beforeTurnPt)
            return states
        }
        #expect(hidden.contains(true))
        #expect(hidden.last == false)
    }

    @Test func theListIsWiderAtTheLargestText() async throws {
        let standardPt = try await withSplit(entry: nil) { $1.primaryColumnWidth }
        let largestPt = try await withSplit(entry: nil, textSize: .accessibility5) { $1.primaryColumnWidth }
        #expect(standardPt < Dimens.sidebarAtLargeText)
        #expect(largestPt == Dimens.sidebarAtLargeText)
    }
}
