import AppIntents

struct ReceptorShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: PauseReceptorIntent(),
            phrases: ["Pause \(.applicationName)"],
            shortTitle: "Pause Receptor",
            systemImageName: "pause.circle"
        )
    }
}
