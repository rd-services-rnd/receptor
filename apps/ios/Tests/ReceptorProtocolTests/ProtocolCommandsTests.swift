import Foundation
import Testing
@testable import ReceptorProtocol

private struct PinnedRefusal: Decodable {
    let exit: String
}

@Suite("Protocol commands")
struct ProtocolCommandsTests {
    @Test("Command constants and schema match commands.json")
    func commandsDocumentAndConstantsMatchProtocolFile() throws {
        let document = try ProtocolFiles.decode(CommandsDocument.self, from: "commands.json")
        let refusals = try ProtocolFiles.decode([String: PinnedRefusal].self, from: "refusals.json")

        #expect(CommandConstants.groups == document.groups)
        #expect(CommandConstants.shellLocalGrantCheck == document.shellLocalGrantCheck)
        #expect(CommandConstants.healthWriteForeignIdReason.rawValue == document.connectionRecords.healthWriteForeignIdReason)
        #expect(refusals.keys.contains(CommandConstants.healthWriteForeignIdReason.rawValue))
        #expect(document.groups.contains(CommandConstants.jobGroup))
        #expect(document.commands.contains { $0.name.hasPrefix(CommandConstants.jobGroup + " ") })

        let statusEntry = try #require(document.commands.first {
            $0.name == CommandConstants.statusCommand && $0.platforms.contains(.android)
        })
        #expect(statusEntry.pausedOutputFields?[CommandConstants.statusPausedField] == true)

        for platform in CommandPlatform.allCases {
            let names = document.commands.filter { $0.platforms.contains(platform) }.map(\.name)
            #expect(Set(names).count == names.count, "\(platform.rawValue)")
        }

        let commandNames = document.commands.map(\.name)

        let own = Set(document.connectionRecords.own)
        let sharedAndOwn = Set(document.connectionRecords.sharedAndOwn)
        #expect(own.isDisjoint(with: sharedAndOwn))
        #expect(own.isSubset(of: Set(commandNames)))
        #expect(sharedAndOwn.isSubset(of: Set(commandNames)))
    }

    @Test("A name repeats only on entries for different platforms")
    func repeatedNamesCoverDifferentPlatforms() throws {
        let document = try ProtocolFiles.decode(CommandsDocument.self, from: "commands.json")
        let repeated = Dictionary(grouping: document.commands, by: \.name).filter { $0.value.count > 1 }
        #expect(Set(repeated.keys) == ["calendar add", "calendar edit", "cam photo", "files hash", "photos search", "sensor read"])
        for (name, entries) in repeated {
            let platforms = entries.flatMap(\.platforms)
            #expect(Set(platforms).count == platforms.count, "\(name)")
        }
    }

    @Test("Command tiers, platforms and run locations cover decoded commands")
    func commandEnumsCoverAllProtocolValues() throws {
        let document = try ProtocolFiles.decode(CommandsDocument.self, from: "commands.json")
        #expect(CommandTier.allCases.map(\.level) == Array(0..<CommandTier.allCases.count))
        for tier in CommandTier.allCases {
            #expect(CommandTier.find(wireName: tier.wireName) == tier)
            #expect(!tier.label.isEmpty)
        }
        for platform in CommandPlatform.allCases {
            #expect(CommandPlatform.find(platform.rawValue) == platform)
        }
        for location in CommandRunLocation.allCases {
            #expect(CommandRunLocation.find(location.rawValue) == location)
        }
        for command in document.commands {
            #expect(CommandTier.allCases.contains(command.tier))
            #expect(!command.platforms.isEmpty)
            for platform in command.platforms {
                #expect(CommandPlatform.allCases.contains(platform))
            }
            if let runsIn = command.runsIn {
                #expect(CommandRunLocation.allCases.contains(runsIn))
            }
        }
    }
}
