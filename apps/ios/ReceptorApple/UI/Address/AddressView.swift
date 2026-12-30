import AuthenticationServices
import ReceptorCore
import SwiftUI

struct AddressView: View {
    @Environment(OwnerModel.self) private var owner
    @Environment(AddressModel.self) private var address
    @Environment(SharingConsent.self) private var consent
    @Environment(\.webAuthenticationSession) private var webAuthenticationSession
    @Environment(\.dismiss) private var dismiss
    var isConnecting = false
    var selected: ConnectApp?
    @State private var message: String?
    @State private var isAsking = false
    @State private var hasComeBack = false
    @State private var isAskingToGiveUp = false

    var body: some View {
        List {
            content
            if isStartingConnect {
                ListActionsAtLargeText { signInActions }
            } else {
                problems
            }
        }
        .receptorList(startsWith: start)
        .navigationTitle(isConnecting ? ConnectView.title : AddressText.title)
        .listActionsAtStandardText(isShown: isStartingConnect) { signInActions }
        .toolbarTitleDisplayMode(.inline)
        .task { await address.refresh() }
        .screenId(ScreenIds.address)
    }

    private var isStartingConnect: Bool {
        guard isConnecting else {
            return false
        }
        return switch address.progress {
        case .signedOut, .failed: true
        case .confirming, .gettingAddress, .ready: false
        }
    }

    private var startingProblem: String? {
        if consent.saveFailed {
            return SharingConsentCopy.saveFailure
        }
        if address.isPaused {
            return AddressText.paused
        }
        return switch address.progress {
        case .signedOut(let refusal?): AddressText.signInRefused(refusal)
        case .failed(let failure): failure
        default: message
        }
    }

    @ViewBuilder
    private var problems: some View {
        if let message {
            Section {
                ProofErrorRow(message: message)
            }
        }
        if address.isPaused {
            Section {
                Text(AddressText.paused)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        }
    }

    @ViewBuilder
    private var signInActions: some View {
        ConnectSignInAction(
            problem: startingProblem,
            hasComeBack: hasComeBack,
            isDisabled: isAsking || address.isPaused,
            onContinue: signIn
        )
        Button("Not now") { dismiss() }
            .buttonStyle(QuietButtonStyle())
    }

    @ViewBuilder
    private var content: some View {
        switch address.progress {
        case .signedOut(let refusal):
            signInSection(refusal: refusal)
        case .confirming(let confirming):
            confirmSection(confirming)
        case .gettingAddress:
            progressSection(AddressText.gettingAddress)
        case .failed(let failure):
            signInSection(refusal: nil)
            if !isConnecting {
                Section {
                    ProofErrorRow(message: failure)
                }
            }
        case .ready(let url, let isLinked, let problem):
            if !isConnecting {
                AddressReadySection(url: url, isLinked: isLinked, problem: problem)
                LinkedAccountSection()
            } else if !isLinked {
                notLinkedSection
            }
            linkCodeSection(isLinked: isLinked)
            if !isConnecting { giveUpSection }
        }
    }

    private var start: ListStart {
        switch address.progress {
        case .signedOut, .failed: .bareRow
        case .confirming, .gettingAddress, .ready: .card
        }
    }

    @ViewBuilder
    private func signInSection(refusal: SignInRefusal?) -> some View {
        if isConnecting {
            ConnectSignInSections(app: selected, hasProblem: startingProblem != nil)
        } else {
            getAddressSection(refusal: refusal)
        }
    }

    private func getAddressSection(refusal: SignInRefusal?) -> some View {
        Section {
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                Text("Get a Receptor address")
                    .font(ReceptorType.title)
                Text(AddressText.about)
                AddressDisclosure()
                if let refusal {
                    ProofErrorRow(message: AddressText.signInRefused(refusal))
                }
                Button(AddressText.signIn, action: signIn)
                    .buttonStyle(CapsuleButtonStyle(kind: .ink))
                    .disabled(isAsking || address.isPaused)
                    .accessibilityIdentifier(ScreenIds.addressSignIn)
            }
            .bareRow()
        }
    }

    private func confirmSection(_ confirming: GatewaySignIn.Confirming) -> some View {
        Section {
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                Text(AddressText.confirm(confirming.account.value))
                    .font(ReceptorType.bannerTitle)
                    .foregroundStyle(ReceptorPalette.text)
                    .accessibilityIdentifier(ScreenIds.addressAccount)
                Text(AddressText.confirmAbout)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text2)
                Button { confirm(confirming) } label: {
                    ProofLabel(verb: AddressText.link, biometry: owner.biometry)
                }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .disabled(isAsking || address.isPaused)
                .accessibilityIdentifier(ScreenIds.addressLink)
                Button(AddressText.decline) { decline(confirming) }
                    .buttonStyle(CapsuleButtonStyle(kind: .outline))
                    .disabled(isAsking)
                    .accessibilityIdentifier(ScreenIds.addressDecline)
            }
            .padding(.vertical, Dimens.labelGap)
        } footer: {
            if !isConnecting { passesThrough }
        }
    }

    private func progressSection(_ line: String) -> some View {
        Section {
            HStack(spacing: Dimens.itemGap) {
                ProgressView()
                Text(line)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier(ScreenIds.addressProgress)
        } footer: {
            if !isConnecting { passesThrough }
        }
    }

    @ViewBuilder
    private func linkCodeSection(isLinked: Bool) -> some View {
        let linkCode = AddressLinkCode(
            state: address.linkCode,
            linkPage: buildLinkPage(),
            isDisabled: address.isPaused,
            onAsk: { Task { await address.askLinkCode() } }
        )
        Section {
            if isLinked {
                NavigationLink(AddressText.linkOtherAccount) {
                    SwitchAccountView(code: linkCode)
                }
                .accessibilityIdentifier(ScreenIds.addressOtherAccount)
            } else {
                linkCode
            }
        } header: {
            if !isLinked {
                SectionTitle(title: AddressText.linkAgain)
            }
        }
    }

    private var notLinkedSection: some View {
        Section {
            ProofErrorRow(message: AddressText.notLinked)
            NavigationLink(value: HomeRoute.address) {
                IconRow(symbolName: "globe", title: AddressText.title)
            }
            .accessibilityIdentifier(ScreenIds.connectShowAddress)
        }
    }

    private var giveUpSection: some View {
        Section {
            Button(address.isGivingUp ? AddressText.givingUp : AddressText.giveUp, role: .destructive) {
                isAskingToGiveUp = true
            }
            .disabled(address.isGivingUp || address.isPaused)
            .accessibilityIdentifier(ScreenIds.addressGiveUp)
            .confirmationDialog(AddressText.giveUpTitle, isPresented: $isAskingToGiveUp, titleVisibility: .visible) {
                Button(AddressText.giveUp, role: .destructive) {
                    Task { await address.giveUp() }
                }
                .accessibilityIdentifier(ScreenIds.addressGiveUpConfirm)
            } message: {
                Text(AddressText.giveUpLine)
            }
            .onHomeOpening { isAskingToGiveUp = false }
            if address.hasGiveUpFailed {
                ProofErrorRow(message: AddressText.giveUpFailed)
            }
        }
    }

    private var passesThrough: some View {
        Text(AddressText.passesThrough)
            .font(ReceptorType.second)
            .foregroundStyle(ReceptorPalette.text2)
    }

    private func buildLinkPage() -> String {
        let base = address.endpoint.gatewayBase
        let shown = base.hasPrefix("https://") ? String(base.dropFirst("https://".count)) : base
        return shown + GatewayLinkCode.linkPagePath
    }

    private func signIn() {
        message = nil
        guard let url = address.startSignIn(destination: isConnecting ? .connect(selected) : .settings) else {
            message = AddressText.signInRefused(.unusable)
            return
        }
        isAsking = true
        Task {
            defer { isAsking = false }
            let callback: URL
            do {
                callback = try await webAuthenticationSession.authenticate(
                    using: url,
                    callback: .customScheme(GatewaySignIn.appScheme),
                    additionalHeaderFields: [:]
                )
            } catch {
                address.cancelSignIn()
                hasComeBack = true
                AppLog.record(.signInSessionFailed)
                return
            }
            address.finishSignIn(callback)
        }
    }

    private func decline(_ confirming: GatewaySignIn.Confirming) {
        address.decline(confirming)
        message = AddressText.declined
    }

    private func confirm(_ confirming: GatewaySignIn.Confirming) {
        message = nil
        isAsking = true
        Task {
            let proof = await address.confirm(confirming)
            isAsking = false
            if proof != .proven, address.signInRefusal == nil {
                message = ProofMessage.find(proof, biometry: owner.biometry)
            }
        }
    }
}
