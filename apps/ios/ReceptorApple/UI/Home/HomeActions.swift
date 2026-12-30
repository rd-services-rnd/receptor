struct HomeActions {
    let showRequest: () -> Void
    let showFileRequest: (String) -> Void
    let showPermissionRequest: (String) -> Void
    let showAbilities: () -> Void
    let showActivity: () -> Void
    let showWelcome: () -> Void
    let continueSetup: () -> Void
}
