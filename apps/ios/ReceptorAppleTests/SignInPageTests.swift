import Foundation
import ReceptorCore
import SwiftUI
import Testing
import UIKit
@testable import Receptor

@MainActor
final class SignInPageTests {
    private static let smallestPhone = CGSize(width: 375, height: 667)
    private static let smallestPhoneStatusBarPt: CGFloat = 20
    private static let layoutPasses = 10
    nonisolated private static let standardSizes = DynamicTypeSize.allCases.filter { ActionPlace.find($0) == .pinned }
    private static let problems = [
        AddressText.signInRefused(.tookTooLong), AddressText.signInRefused(.unusable), AddressText.declined,
        HostedFailureText.dns, HostedFailureText.tls, HostedFailureText.timeout, HostedFailureText.unreachable,
        HostedEnrolmentReply.notAcceptedText, HostedEnrolmentReply.notSetUpText, HostedLink.closedByServersText,
    ]

    private struct Shown {
        let rowCount: Int
        let sparePt: CGFloat
    }

    private let temporary: TemporaryFolder
    private let keychain = KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)")
    private let owner: OwnerModel
    private let address: AddressModel

    init() throws {
        temporary = try TemporaryFolder()
        owner = OwnerModelAskTests.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        address = SharingAgreementTests.buildAddress(
            owner: owner, consent: SharingConsent(folder: temporary.folder), keychain: keychain, folder: temporary.folder
        )
    }

    deinit {
        for key in [KeychainKey.gatewaySignIn, .addressContext] {
            try? keychain.delete(key)
        }
        temporary.delete()
    }

    @Test(arguments: [SignInRefusal.tookTooLong, .unusable], [ConnectApp.claude, nil])
    func aProblemTakesNothingOffThePage(refusal: SignInRefusal, app: ConnectApp?) async throws {
        let sizes = [DynamicTypeSize.large, .accessibility5]
        var before: [Int] = []
        for size in sizes { before.append(try await show(app, size).rowCount) }

        try await refuse(refusal)

        #expect(address.progress == .signedOut(refusal: refusal))
        for (size, count) in zip(sizes, before) {
            #expect(try await show(app, size).rowCount == count)
        }
    }

    @Test(arguments: standardSizes, [ConnectApp.claudeCode, nil])
    func everyProblemLeavesRoomForThePageOnTheSmallestPhone(size: DynamicTypeSize, app: ConnectApp?) async throws {
        try await refuse(.unusable)
        let shown = try await show(app, size)
        let shownPt = measureActionPt(AddressText.signInRefused(.unusable), size)
        for problem in Self.problems {
            let sparePt = shown.sparePt - (measureActionPt(problem, size) - shownPt)
            #expect(sparePt >= -Dimens.inset, "\(problem)")
        }
    }

    private func refuse(_ refusal: SignInRefusal) async throws {
        switch refusal {
        case .unusable:
            address.finishSignIn(try #require(URL(string: "https://example.org")))
        case .tookTooLong:
            KeychainSignInStore(keychain: keychain).save(.confirming(GatewaySignIn.Confirming(
                grant: try #require(GatewayGrant.find("g1." + String(repeating: "0", count: 64))),
                verifier: SystemIds.shared.token(bytes: GatewaySignIn.verifierBytes),
                account: try #require(GatewayAccount.find("owner@example.com")),
                receivedAtMs: 0
            )))
            await address.refresh()
        }
    }

    private func show(_ app: ConnectApp?, _ size: DynamicTypeSize) async throws -> Shown {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(origin: .zero, size: Self.smallestPhone)
        let host = UIHostingController(rootView: NavigationStack {
            AddressView(isConnecting: true, selected: app).titledByHeading(SetupPageView.title)
        }.environment(owner).environment(address).dynamicTypeSize(size))
        window.rootViewController = host
        window.isHidden = false
        defer { window.isHidden = true }
        host.additionalSafeAreaInsets = UIEdgeInsets(
            top: Self.smallestPhoneStatusBarPt - window.safeAreaInsets.top, left: 0, bottom: -window.safeAreaInsets.bottom, right: 0
        )
        for _ in 0..<Self.layoutPasses {
            window.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(20))
        }
        #expect(host.view.safeAreaInsets.top == Self.smallestPhoneStatusBarPt)
        #expect(host.view.safeAreaInsets.bottom == 0)
        let list = try #require(Self.findList(in: window))
        let insets = list.adjustedContentInset
        return Shown(
            rowCount: (0..<list.numberOfSections).map(list.numberOfItems).reduce(0, +),
            sparePt: list.bounds.height - insets.top - insets.bottom - list.contentSize.height
        )
    }

    private static func findList(in view: UIView) -> UICollectionView? {
        (view as? UICollectionView) ?? view.subviews.lazy.compactMap(findList).first
    }

    private func measureActionPt(_ problem: String, _ size: DynamicTypeSize) -> CGFloat {
        let actions = BottomActions {
            ConnectSignInAction(problem: problem, hasComeBack: false, isDisabled: false, onContinue: {})
        }
        return UIHostingController(rootView: actions.dynamicTypeSize(size))
            .sizeThatFits(in: CGSize(width: Self.smallestPhone.width, height: .greatestFiniteMagnitude)).height
    }
}
