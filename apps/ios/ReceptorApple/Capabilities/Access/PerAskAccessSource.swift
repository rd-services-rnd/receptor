import ReceptorCore

struct PerAskAccessSource: IosAccessSource {
    let readAccess: @Sendable () -> IosAccess
    let build: @Sendable () -> any IosAccessSource

    func findAccess() -> IosAccess {
        readAccess()
    }

    func askAccess() async -> IosAccess {
        await build().askAccess()
    }
}
