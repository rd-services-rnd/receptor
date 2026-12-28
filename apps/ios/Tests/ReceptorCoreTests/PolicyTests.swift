import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

private struct PolicyVectorFile: Decodable {
    let presets: [PresetVector]
    let transitions: [TransitionVector]
    let sendGate: [SendGateVector]
    let taintWarnings: [TaintWarningVector]
}

private struct PresetVector: Decodable {
    let key: String
    let label: String
    let subtitle: String
    let settings: AgentSettings
    let sendsUnasked: [Outbound]
}

private struct TransitionVector: Decodable {
    let name: String
    let kind: String
    let beforeChoice: AgentModeChoice
    let beforeSettings: AgentSettings
    let targetMode: AgentMode?
    let outbound: Outbound?
    let boolValue: Bool?
    let internetValue: InternetAccess?
    let afterChoice: AgentModeChoice
    let afterSettings: AgentSettings
    let viewKind: String
    let viewSameAs: AgentMode?
    let needsFingerprint: Bool
    let isChange: Bool
    let stopsCode: Bool
}

private struct SendGateVector: Decodable {
    let asksForKind: Bool
    let asksAfterReading: Bool
    let isTainted: Bool
    let shouldAsk: Bool
}

private struct TaintWarningVector: Decodable {
    let kind: String
    let what: String
    let atMs: Int64
    let clientName: String
    let warning: String
}

@Suite struct PolicyTests {
    @Test func presetsTransitionsSendGateAndTaintMatchJvmGoldenVectors() throws {
        let fixture = try VectorFiles.decode(PolicyVectorFile.self, from: "policy-modes-and-changes.json")
        #expect(fixture.presets.count == AgentMode.allCases.count)

        for (index, preset) in fixture.presets.enumerated() {
            let mode = AgentMode.allCases[index]
            #expect(mode.key == preset.key)
            #expect(mode.label == preset.label)
            #expect(mode.subtitle == preset.subtitle)
            #expect(mode.settings == preset.settings)
            #expect(mode.settings.sendsUnasked == Set(preset.sendsUnasked))
            #expect(AgentMode.findMatch(preset.settings) == mode)
        }

        for item in fixture.transitions {
            let before = AgentRecord(choice: item.beforeChoice, settings: item.beforeSettings)
            let change = try buildChange(from: item)
            let plan = change.plan(before: before)
            #expect(plan.after.choice == item.afterChoice, "\(item.name)")
            #expect(plan.after.settings == item.afterSettings, "\(item.name)")
            #expect(plan.needsFingerprint == item.needsFingerprint, "\(item.name)")
            #expect(plan.isChange == item.isChange, "\(item.name)")
            #expect(plan.stopsCode == item.stopsCode, "\(item.name)")
            switch plan.after.view {
            case .named(let mode):
                #expect(item.viewKind == "named", "\(item.name)")
                #expect(item.viewSameAs == mode, "\(item.name)")
                #expect(plan.after.view.key == mode.key, "\(item.name)")
            case .custom(let sameAs):
                #expect(item.viewKind == "custom", "\(item.name)")
                #expect(item.viewSameAs == sameAs, "\(item.name)")
                #expect(plan.after.view.key == AgentModeChoice.customKey, "\(item.name)")
            }
        }

        #expect(fixture.sendGate.count == 8)
        for row in fixture.sendGate {
            let actual = SendGate.shouldAsk(
                asksForKind: row.asksForKind,
                asksAfterReading: row.asksAfterReading,
                isTainted: row.isTainted
            )
            #expect(actual == row.shouldAsk)
        }

        for item in fixture.taintWarnings {
            let taint = try buildTaint(from: item)
            #expect(taint.buildWarning(clientName: item.clientName) == item.warning)
        }
    }

    @Test func outboundMetadataAndSettingsValidationEnforceContract() throws {
        #expect(Outbound.allCases.map(\.key) == ["texts", "calls", "answers", "shares", "webhooks"])
        #expect(Outbound.texts.noun == "texts")
        #expect(Outbound.texts.label == "Texts to People")
        #expect(Outbound.texts.unaskedAction == "sends texts")
        #expect(Outbound.webhooks.noun == "trigger events")
        #expect(Outbound.webhooks.label == "Triggers that send events out")
        #expect(Outbound.webhooks.unaskedAction == "sends events out by trigger")
        #expect(Outbound.find("shares") == .shares)
        #expect(Outbound.find("unknown") == nil)

        #expect(AgentMode.shownFirst == [.readOnly, .careful])
        #expect(AgentMode.more == [.askMeFirst, .trusted, .autopilot, .fullAccess])
        #expect(AgentMode.atSignIn == .readOnly)
        #expect(AgentMode.brake == .careful)
        #expect(Set(AgentMode.shownFirst + AgentMode.more) == Set(AgentMode.allCases))
        #expect(AgentMode.allCases.filter(\.settings.usesRiskyAbilities) == [.fullAccess])

        let invalidPairs: [(CodeAccess, InternetAccess)] = [
            (.none, .allowedSites),
            (.none, .anySite),
            (.offline, .anySite),
            (.online, .off),
            (.online, .allowedSites),
        ]
        for (code, internet) in invalidPairs {
            #expect(!AgentSettings.matchesCodeAndInternet(code, internet))
            #expect(throws: PolicyError.codeInternetMismatch(code: code, internet: internet)) {
                try AgentMode.careful.settings.with(code: code, internet: internet)
            }
        }

        let badJson = """
        {"asksEveryStep":false,"canAct":true,"canUseAnyApp":false,"asking":["texts"],"asksAfterReading":true,"messagingApps":"always","code":"none","internet":"any_site","usesRiskyAbilities":false}
        """
        #expect(throws: PolicyError.codeInternetMismatch(code: .none, internet: .anySite)) {
            try JSONDecoder().decode(AgentSettings.self, from: Data(badJson.utf8))
        }
    }

    @Test func modeFingerprintListAndSingleChangeInvariantsMatchKotlin() throws {
        #expect(
            AgentChange.listModesNeedingFingerprint(before: AgentRecord.build(.readOnly))
                == [.askMeFirst, .careful, .trusted, .autopilot, .fullAccess]
        )
        #expect(
            AgentChange.listModesNeedingFingerprint(before: AgentRecord.build(.askMeFirst))
                == [.readOnly, .careful, .trusted, .autopilot, .fullAccess]
        )
        #expect(AgentChange.listModesNeedingFingerprint(before: AgentRecord.build(.fullAccess)).isEmpty)

        let changes: [AgentChange] =
            Outbound.allCases.flatMap { [.setAsking($0, isOn: true), .setAsking($0, isOn: false)] }
            + [true, false].flatMap { [.setAsksAfterReading($0), .setAnyApp($0)] }
            + InternetAccess.allCases.map { .setInternet($0) }

        for mode in AgentMode.allCases {
            let record = AgentRecord.build(mode)
            for change in changes {
                let after = change.plan(before: record).after
                if after.settings.usesRiskyAbilities {
                    #expect(after.view == .named(.fullAccess))
                }
            }
        }

        let careful = AgentRecord.build(.careful)
        let custom = AgentChange.setAnyApp(true).plan(before: careful).after
        let back = AgentChange.setAnyApp(false).plan(before: AgentRecord(choice: .custom, settings: custom.settings)).after
        #expect(back.view == .custom(sameAs: .careful))
        #expect(AgentMode.careful.settings.asks(.texts))
        #expect(!AgentMode.trusted.settings.asks(.texts))
        #expect(AgentMode.trusted.settings.sendsUnasked == Set(Outbound.allCases))
        #expect(AgentMode.askMeFirst.settings.sendsUnasked.isEmpty)
        #expect(AgentMode.readOnly.settings.sendsUnasked.isEmpty)
    }

    @Test func messagingGateCoversAllCombinationsAndAsksEveryStepGuard() throws {
        var actual: [String] = []
        for asking in MessagingAsking.allCases {
            let settings = try AgentMode.careful.settings.with(messagingApps: asking)
            for isTainted in [false, true] {
                for isMessagingApp in [false, true] {
                    let result = MessagingGate.shouldAsk(
                        isMessagingAct: true,
                        agent: settings,
                        isTainted: isTainted,
                        isMessagingApp: isMessagingApp
                    )
                    actual.append("\(asking.rawValue) tainted=\(isTainted) messaging=\(isMessagingApp) \(result)")
                }
            }
        }
        let expected = [
            "always tainted=false messaging=false false",
            "always tainted=false messaging=true true",
            "always tainted=true messaging=false false",
            "always tainted=true messaging=true true",
            "after_reading tainted=false messaging=false false",
            "after_reading tainted=false messaging=true false",
            "after_reading tainted=true messaging=false false",
            "after_reading tainted=true messaging=true true",
            "never tainted=false messaging=false false",
            "never tainted=false messaging=true false",
            "never tainted=true messaging=false false",
            "never tainted=true messaging=true false",
        ]
        #expect(actual == expected)
        #expect(
            !MessagingGate.shouldAsk(
                isMessagingAct: false,
                agent: AgentMode.careful.settings,
                isTainted: true,
                isMessagingApp: true
            )
        )
        #expect(
            !MessagingGate.shouldAsk(
                isMessagingAct: true,
                agent: AgentMode.askMeFirst.settings,
                isTainted: true,
                isMessagingApp: true
            )
        )
    }

    private func buildChange(from item: TransitionVector) throws -> AgentChange {
        switch item.kind {
        case "useMode":
            return .useMode(try #require(item.targetMode))
        case "narrowTo":
            return .narrowTo(try #require(item.targetMode))
        case "setAsking":
            return .setAsking(try #require(item.outbound), isOn: try #require(item.boolValue as Bool?))
        case "setAsksAfterReading":
            return .setAsksAfterReading(try #require(item.boolValue as Bool?))
        case "setAnyApp":
            return .setAnyApp(try #require(item.boolValue as Bool?))
        case "setInternet":
            return .setInternet(try #require(item.internetValue))
        default:
            Issue.record("Unknown transition kind: \(item.kind)")
            return .useMode(.readOnly)
        }
    }

    private func buildTaint(from item: TaintWarningVector) throws -> Taint {
        switch item.kind {
        case "read":
            return .read(what: item.what, atMs: item.atMs)
        case "viewedFile":
            return .viewedFile
        case "ownProgram":
            return .ownProgram
        case "runningJob":
            return .runningJob
        case "beforeRestart":
            return .beforeRestart
        default:
            Issue.record("Unknown taint kind: \(item.kind)")
            return .beforeRestart
        }
    }
}
