import Foundation
import ReceptorCore
import ReceptorProtocol
import UIKit

struct HealthChartProvider: CapabilityProvider {
    static let fileExtension = "png"
    static let blankRefusal = Reasons.fail(
        .unavailable,
        "iOS couldn't draw the chart just now, so no picture was made.",
        hint: "Use health summary or health daily for the figures, or try again while Receptor is open on the phone."
    )
    static let note = "Open it with the view tool. Today is left out because it isn't finished. "
        + "Receptor deletes it the next time it runs after a day."

    let source: any HealthReading
    let environment: CommandEnvironment
    var drawing: any HealthChartDrawing = SystemHealthChartDrawing()
    var locale: Locale = .autoupdatingCurrent
    var isUnlocked: @MainActor @Sendable () -> Bool = { UIApplication.shared.isProtectedDataAvailable }

    var commands: Set<IosCommand> {
        [.healthChart]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let reads = HealthReads(
                source: source,
                time: environment.buildHealthTimes(),
                ownerName: AppCommandRunner.ownerName
            )
            let summary = try await reads.getSummary(call)
            guard let image = await drawing.draw(summary, zone: environment.timeZone, locale: locale) else {
                throw Self.blankRefusal
            }
            guard await isUnlocked() else {
                throw HealthAccessCheck.toFailure(HealthSourceFailure.locked, ownerName: AppCommandRunner.ownerName)
            }
            let path = try printer.files.writeHealth(image.png, named: buildName(summary))
            return printer.emit(CommandRecord([
                "path": .string(path),
                "type": .string(summary.type.key),
                "days": .int(Int64(summary.period.days)),
                "width": .int(Int64(image.widthPx)),
                "height": .int(Int64(image.heightPx)),
                "note": .string(Self.note),
            ]))
        }
    }

    private func buildName(_ summary: HealthSummary) -> String {
        OutputFileName.build(
            command: .healthChart,
            detail: "\(summary.type.key)-\(summary.period.days)",
            nowMs: environment.clock.nowMs(),
            fileExtension: Self.fileExtension
        )
    }
}
