import SwiftUI

@MainActor
enum FirstRunConsentCopy {
    static let title = "Before you start"
    static let access = "Receptor lets AI agents you connect see and use parts of this \(DeviceWord.noun)."
    static let sharing = "What they read goes to the AI service you connect."
    static let agreement = LocalizedStringKey("By continuing you agree to the [Terms](\(SettingsLinks.terms.absoluteString)) and [Privacy Policy](\(SettingsLinks.privacyPolicy.absoluteString)).")
    static let accept = "Continue"
    static let saveFailure = "Couldn’t save your choice."
}

struct FirstRunConsentView: View {
    @Environment(SharingConsent.self) private var consent

    var body: some View {
        GeometryReader { screen in
            ScrollView {
                VStack(alignment: .leading, spacing: Dimens.section) {
                    FirstRunMark()
                    statements
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(Dimens.inset)
                .frame(maxWidth: Dimens.readableWidth, minHeight: screen.size.height, alignment: .leading)
                .frame(maxWidth: .infinity)
            }
            .scrollBounceBehavior(.basedOnSize)
            .moreBelow()
        }
        .background(ReceptorPalette.bg)
        .overlay(alignment: .bottom) { homeIndicatorCover }
    }

    private var homeIndicatorCover: some View {
        Color.clear
            .frame(height: 0)
            .background(ReceptorPalette.bg, ignoresSafeAreaEdges: .bottom)
    }

    private var statements: some View {
        VStack(alignment: .leading, spacing: Dimens.section) {
            ScreenHeading(title: FirstRunConsentCopy.title)
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                IconRow(symbolName: "eye", title: FirstRunConsentCopy.access, iconAlignment: .firstTextBaseline)
                IconRow(symbolName: "arrow.up.right", title: FirstRunConsentCopy.sharing, iconAlignment: .firstTextBaseline)
            }
            Text(FirstRunConsentCopy.agreement)
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text2)
            if consent.saveFailed {
                Text(FirstRunConsentCopy.saveFailure)
            }
            Button(FirstRunConsentCopy.accept) { consent.save(.allow) }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .accessibilityIdentifier("consent.continue")
        }
    }
}

struct FirstRunMark: View {
    var body: some View {
        GeometryReader { space in
            ReceptorMark(size: Self.fitSidePt(in: space.size))
                .frame(width: space.size.width, height: space.size.height)
        }
    }

    static func fitSidePt(in space: CGSize) -> CGFloat {
        let sidePt = min(Dimens.consentMark, space.width, space.height)
        return sidePt < Dimens.consentMarkSmallest ? 0 : sidePt
    }
}
