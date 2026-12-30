import SwiftUI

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

    var body: some View {
        switch launcher.startup {
        case .started(let assembly):
            Group {
                if assembly.consent.choice == nil, assembly.model.state.isSetUp {
                    SharingConsentView()
                } else {
                    RootTabs(
                        notifier: assembly.requestNotifier,
                        openAccess: assembly.openAccess,
                        isWelcomeDeferred: assembly.model.setupProgress.isStarted
                    )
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
            .environment(assembly.addPhone)
            .environment(assembly.problems)
            .environment(\.aiAppExit, AiAppExit {
                await assembly.requestNotifier.askPermissionIfUndecided()
                assembly.problems.checkSoon()
            })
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
            line: "It couldn’t open its storage on this \(DeviceWord.noun). Restart the \(DeviceWord.noun) and try again."
        )
    }
}
