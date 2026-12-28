import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct HealthTrendsTests {
    private final class Switch {
        var isOn = true
    }

    private let phone = Switch()

    private func build(_ source: HealthFake) -> HealthTrends {
        HealthTrends(
            source: source,
            isOn: { phone.isOn },
            buildTimes: { HealthTimes(nowMs: CapabilityFixture.nowMs, zone: .gmt) }
        )
    }

    @Test func readingShowsEveryTypeWithDataInOrder() async {
        let trends = build(HealthFake(totals: [.steps: HealthFake.listDays(8000), .weight: HealthFake.listDays(80)]))

        #expect(trends.stage == .unread)
        await trends.readAll()

        #expect(trends.stage == .read)
        #expect(trends.summaries.map(\.type) == [.steps, .weight])
        #expect(trends.findSummary(.steps)?.average == 8000)
    }

    @Test func anotherPeriodDropsTheFiguresOfTheLastOne() async {
        let trends = build(HealthFake(totals: [.steps: HealthFake.listDays(8000)]))
        await trends.readAll()

        trends.select(.month)
        #expect(trends.summaries.isEmpty)
        #expect(trends.stage == .unread)

        await trends.readAll()
        #expect(trends.findSummary(.steps)?.period == .month)
    }

    @Test func nothingIsReadWhileAppleHealthIsOff() async {
        let source = HealthFake(totals: [.steps: HealthFake.listDays(8000)])
        let trends = build(source)
        phone.isOn = false

        await trends.readAll()
        await trends.readWeek()

        #expect(source.readCount == 0)
        #expect(trends.summaries.isEmpty)
        #expect(trends.week.isEmpty)
    }

    @Test func turningAppleHealthOffClearsEveryFigure() async {
        let trends = build(HealthFake(totals: [.steps: HealthFake.listDays(8000)]))
        await trends.readAll()
        await trends.readWeek()
        #expect(!trends.summaries.isEmpty && !trends.week.isEmpty)

        trends.clearIfOff(OwnerFixture.buildState())
        #expect(!trends.summaries.isEmpty && !trends.week.isEmpty)

        trends.clearIfOff(OwnerFixture.buildState(healthConsent: nil))
        #expect(trends.summaries.isEmpty)
        #expect(trends.week.isEmpty)
        #expect(trends.stage == .unread)
    }

    @Test func turningItOffDuringAReadShowsNothing() async {
        let phone = phone
        let trends = HealthTrends(
            source: HealthFake(totals: [.steps: HealthFake.listDays(8000)]),
            isOn: { phone.isOn },
            buildTimes: {
                phone.isOn = false
                return HealthTimes(nowMs: CapabilityFixture.nowMs, zone: .gmt)
            }
        )

        await trends.readAll()

        #expect(trends.summaries.isEmpty)
        #expect(trends.stage == .unread)
    }

    @Test func itWorksWithEveryAgentOff() async {
        let state = OwnerFixture.buildState(agent: [], agentPause: .paused(atMs: 1))
        #expect(!state.canUseHealth(connectionId: "c1"))
        let trends = HealthTrends(
            source: HealthFake(totals: [.steps: HealthFake.listDays(8000)]),
            isOn: { state.usableDeviceAbilities.contains(.health) },
            buildTimes: { HealthTimes(nowMs: CapabilityFixture.nowMs, zone: .gmt) }
        )

        await trends.readAll()

        #expect(trends.summaries.map(\.type) == [.steps])
    }

    @Test func homeReadsOnlyStepsAndSleepAndNeverOpensApplesSheet() async {
        let source = HealthFake(access: .notAsked, totals: [.steps: HealthFake.listDays(8000)])
        let trends = build(source)

        await trends.readWeek()

        #expect(source.askCount == 0)
        #expect(source.readCount == 0)
        #expect(trends.weekStage == .read)
        #expect(trends.week.isEmpty)

        let asked = build(HealthFake(totals: [.steps: HealthFake.listDays(8000), .weight: HealthFake.listDays(80)]))
        await asked.readWeek()
        #expect(asked.week.map(\.type) == [.steps])
    }

    @Test func aFailedReadSaysSoAndIsNotAnEmptyResult() async {
        let trends = build(HealthFake(failure: .failed))

        await trends.readAll()
        await trends.readWeek()

        #expect(trends.stage == .failed)
        #expect(trends.weekStage == .failed)
    }
}
