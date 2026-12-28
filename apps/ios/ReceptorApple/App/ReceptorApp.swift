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
                if assembly.consent.choice == nil {
                    FirstRunConsentView()
                } else {
                    RootTabs(notifier: assembly.requestNotifier, openAccess: assembly.openAccess)
                }
            }
            .environment(assembly.consent)
            .environment(assembly.model)
            .environment(assembly.photoSearchModel)
            .environment(assembly.sharedFiles)
            .environment(assembly.activityItems)
            .environment(assembly.healthTrends)
            .environment(assembly.address)
            .environment(assembly.problems)
        case .failed:
            StartFailureView()
        case .waitingForFirstUnlock:
            ProgressView()
        }
    }
}

struct StartFailureView: View {
    var body: some View {
        ContentUnavailableView(
            "Receptor couldn’t start",
            systemImage: "exclamationmark.triangle",
            description: Text("It couldn’t open its storage on this \(DeviceWord.noun). Restart the \(DeviceWord.noun) and try again.")
        )
    }
}
