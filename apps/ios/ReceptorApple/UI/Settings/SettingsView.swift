import SwiftUI

struct SettingsView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(AddressModel.self) private var address
    @Environment(\.openURL) private var openURL

    var body: some View {
        List {
            Section {
                NavigationLink {
                    SharingConsentView()
                } label: {
                    IconRow(symbolName: "hand.raised", title: SharingConsentView.title)
                }
                NavigationLink(value: HomeRoute.address) {
                    IconRow(symbolName: "globe", title: AddressText.title, detail: address.trouble.map { AddressText.describe($0) } ?? address.progress.readyUrl)
                }
                .accessibilityIdentifier(ScreenIds.settingsAddress)
                if let url = SettingsLinks.deleteAccount {
                    Link(destination: url) {
                        IconRow(symbolName: "trash", title: "Delete account")
                    }
                }
            }
            Section {
                ChevronButton(action: { SystemSettings.open(.app, with: openURL) }) {
                    IconRow(symbolName: "gear", title: "Open iOS Settings")
                }
            } header: {
                SectionTitle(title: "iOS access")
            }
            Section {
                LabeledContent("Version", value: AppVersion.find())
                    .accessibilityIdentifier(ScreenIds.settingsVersion)
                Link("Privacy Policy", destination: SettingsLinks.privacyPolicy)
                Link("Terms", destination: SettingsLinks.terms)
                NavigationLink(DiagnosticsText.title) { DiagnosticsView() }
                DisclosureGroup("Limitations") {
                    Text(SettingsText.limitations)
                        .font(ReceptorType.second)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                .disclosureGroupStyle(.openingRow)
            } header: {
                SectionTitle(title: "About")
            }
        }
        .receptorList()
        .navigationTitle("Settings")
        .toolbarTitleDisplayMode(.inline)
        .task { await address.refresh() }
        .screenId(ScreenIds.settings)
    }
}

enum SettingsLinks {
    static let privacyPolicy = URL(string: "https://receptor.sh/privacy")!
    static let terms = URL(string: "https://receptor.sh/terms")!
    static let deleteAccount = URL(string: "https://receptor.sh/account/delete")

    static func buildSentence(_ text: String, linking pages: [String: URL]) -> AttributedString {
        var sentence = AttributedString(text)
        for (name, page) in pages {
            if let words = sentence.range(of: name) {
                sentence[words].link = page
                sentence[words].underlineStyle = .single
            }
        }
        return sentence
    }
}

enum SettingsText {
    static let limitations = "Agents can’t read other apps, messages or notifications, use the screen or run code."
}
