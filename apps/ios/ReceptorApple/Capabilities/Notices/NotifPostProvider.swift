import ReceptorCore
import UserNotifications

struct NotifPostProvider: PreparingProvider {
    static let threadId = "agent-notices"
    static let postedKey = "posted"

    let centre: any NoticeCentre
    let quota: AgentNoticeQuota
    let ids: Ids
    let environment: CommandEnvironment
    let commands: Set<IosCommand> = [.notifPost]

    func prepare(_ call: IosCommandCall, caller: CommandCaller) async -> PreparedCommand {
        var ready: PreparedCommand?
        let outcome = await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let notice = try AgentNotice.parse(call, agentName: caller.agentName)
            if let failure = await IosAccessCheck.requireRead(.agentNotifications, source: NoticeAccessSource(centre: centre)) {
                throw failure
            }
            try quota.requireRoom(connectionId: caller.connectionId)
            ready = .ready(.message(notice.text)) {
                await post(notice, call: call, caller: caller, printer: printer)
            }
            return .ok("")
        }
        return ready ?? .refused(outcome)
    }

    private func post(_ notice: AgentNotice, call: IosCommandCall, caller: CommandCaller, printer: CommandPrinter) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { _ in
            try quota.claim(connectionId: caller.connectionId)
            do {
                try await centre.add(UNNotificationRequest(
                    identifier: "\(Self.threadId).\(ids.short())",
                    content: UNMutableNotificationContent.buildQuiet(title: notice.title, body: notice.text, threadId: Self.threadId),
                    trigger: nil
                ))
            } catch {
                quota.giveBack(connectionId: caller.connectionId)
                AppLog.record(.agentNoticeNotPosted)
                throw Reasons.fail(.failed, "iOS didn't post the notification.")
            }
            return printer.isJson ? printer.emit(CommandRecord([Self.postedKey: .bool(true)])) : .ok(Self.postedKey + "\n")
        }
    }
}
