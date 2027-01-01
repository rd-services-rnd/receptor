import DeclaredAgeRange
import SwiftUI
import UIKit

@main
struct ReceptorApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate

    var body: some Scene {
        WindowGroup {
            LaunchView(launcher: delegate.launcher)
        }
    }
}

struct LaunchView: View {
    let launcher: AppLauncher
    @Environment(\.scenePhase) private var phase
    @Environment(\.requestAgeRange) private var requestAgeRange

    var body: some View {
        switch launcher.startup {
        case .started(let assembly):
            Group {
                if assembly.age.isBlocked {
                    AdultsPage()
                } else if assembly.consent.choice == nil, assembly.model.state.isSetUp {
                    SharingConsentView()
                } else {
                    RootTabs(notifier: assembly.requestNotifier, openAccess: assembly.openAccess)
                }
            }
            .environment(assembly.consent)
            .environment(assembly.model)
            .environment(assembly.photoSearchModel)
            .environment(assembly.sharedFiles)
            .environment(assembly.permissionRequests)
            .environment(assembly.activityItems)
            .environment(assembly.healthTrends)
            .environment(assembly.address)
            .environment(assembly.setup)
            .environment(assembly.addPhone)
            .environment(assembly.problems)
            .onChange(of: phase, initial: true) {
                if phase == .background { assembly.age.enterBackground() }
                guard phase == .active else { return }
                Task {
                    await assembly.age.check(canPresent: {
                        UIApplication.shared.applicationState == .active && !assembly.openAccess.isBusy
                    }) { gate in
                        nonisolated(unsafe) let ask = requestAgeRange
                        switch try await ask(ageGates: gate) {
                        case .sharing(let range):
                            return .from(lower: range.lowerBound, upper: range.upperBound)
                        case .declinedSharing: return .unknown
                        @unknown default: return .unknown
                        }
                    }
                }
            }
        case .failed:
            StartFailureView()
        case .waitingForFirstUnlock:
            ProgressView()
        }
    }
}

struct StartFailureView: View {
    var body: some View {
        NoticePage(
            symbolName: "exclamationmark.triangle",
            title: "Receptor couldn’t start",
            line: "Receptor couldn’t open your data. Restart your \(DeviceWord.noun) and try again."
        )
    }
}

struct AdultsPage: View {
    var body: some View {
        NoticePage(
            symbolName: "lock.fill",
            title: "Receptor is for adults",
            line: "You need to be 18 or over to use Receptor."
        )
    }
}
