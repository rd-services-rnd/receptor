import ReceptorCore

@MainActor
protocol StatusPublishing: AnyObject {
    func publish(_ snapshot: StatusSnapshot)
}
