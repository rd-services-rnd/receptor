import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private struct PlatformGroups: Decodable {
    let groupsByPlatform: [String: [String]]
}

@Suite("IosCommand registry") struct IosCommandRegistryTests {
    @Test("The registry holds exactly the iOS commands")
    func names() {
        #expect(IosCommand.allCases.map(\.name) == [
            "status", "skill", "perms", "perms request", "doctor", "audit list", "audit verify",
            "contacts search", "contacts get", "contacts add", "contacts edit", "contacts delete",
            "calendar list", "calendar events", "calendar add", "calendar edit", "calendar delete",
            "reminders lists", "reminders list", "reminders add", "reminders edit", "reminders complete", "reminders delete",
            "loc fix", "loc last",
            "photos albums", "photos subjects", "photos search", "photos sheet", "photos get", "photos save", "cam photo", "notif post",
            "files list", "files read", "files hash", "files fetch",
            "files share", "files receive", "files links", "files revoke", "files request",
            "sensor list", "sensor read",
            "health types", "health read", "health daily", "health summary", "health chart", "health write", "health delete",
            "shortcuts list", "shortcuts run", "batch",
        ])
    }

    @Test("Tier, ability and asking are declared per command", arguments: [
        (IosCommand.status, CommandTier.metadata, IosAbility?.none, false),
        (.skill, .metadata, nil, false),
        (.perms, .metadata, nil, false),
        (.permsRequest, .metadata, nil, false),
        (.doctor, .metadata, nil, false),
        (.auditList, .metadata, nil, false),
        (.auditVerify, .metadata, nil, false),
        (.contactsSearch, .read, .contacts, false),
        (.contactsGet, .read, .contacts, false),
        (.contactsAdd, .outbound, .contacts, true),
        (.contactsEdit, .outbound, .contacts, true),
        (.contactsDelete, .outbound, .contacts, true),
        (.calendarList, .read, .calendar, false),
        (.calendarAdd, .outbound, .calendar, true),
        (.calendarEdit, .outbound, .calendar, true),
        (.calendarDelete, .outbound, .calendar, true),
        (.remindersAdd, .outbound, .reminders, true),
        (.remindersEdit, .outbound, .reminders, true),
        (.remindersComplete, .outbound, .reminders, true),
        (.remindersDelete, .outbound, .reminders, true),
        (.calendarEvents, .read, .calendar, false),
        (.remindersLists, .read, .reminders, false),
        (.remindersList, .read, .reminders, false),
        (.locFix, .read, .location, false),
        (.locLast, .read, .location, false),
        (.photosAlbums, .read, .photos, false),
        (.photosSubjects, .metadata, nil, false),
        (.photosSearch, .read, .photos, false),
        (.photosSheet, .read, .photos, false),
        (.photosGet, .read, .photos, false),
        (.photosSave, .outbound, .photos, true),
        (.camPhoto, .outbound, .camera, true),
        (.notifPost, .act, .agentNotifications, false),
        (.filesList, .read, .files, false),
        (.filesRead, .read, .files, false),
        (.filesHash, .metadata, .files, false),
        (.filesFetch, .read, .files, false),
        (.filesShare, .read, .files, true),
        (.filesReceive, .read, .files, false),
        (.filesLinks, .metadata, nil, false),
        (.filesRevoke, .metadata, nil, false),
        (.filesRequest, .metadata, .files, false),
        (.sensorList, .metadata, nil, false),
        (.sensorRead, .read, .motion, false),
        (.healthTypes, .metadata, .health, false),
        (.healthRead, .read, .health, false),
        (.healthDaily, .read, .health, false),
        (.healthSummary, .read, .health, false),
        (.healthChart, .read, .health, false),
        (.healthWrite, .act, .health, false),
        (.healthDelete, .act, .health, false),
        (.shortcutsList, .read, .shortcuts, false),
        (.shortcutsRun, .outbound, .shortcuts, true),
        (.batch, .metadata, nil, true),
    ])
    func declarations(command: IosCommand, tier: CommandTier, ability: IosAbility?, asks: Bool) {
        #expect(command.tier == tier)
        #expect(command.ability == ability)
        #expect(command.asks == asks)
    }

    @Test("Every change has its own audit action, and only changes do")
    func changeAuditActions() {
        let changes = IosCommand.allCases.filter { $0.changeKind != nil }
        #expect(changes.count == 12)
        for command in changes {
            #expect(command.auditAction.key == command.name.replacingOccurrences(of: " ", with: "."))
            #expect(IosCommand.find(changeAction: command.auditAction) == command)
        }
        #expect(IosCommand.find(changeAction: .cmd) == nil)
        #expect(IosCommand.find(changeAction: .photosSave) == nil)
    }

    @Test("Commands shared with Android keep Android's tier and flags")
    func matchesAndroidContract() throws {
        let document = try JSONDecoder().decode(
            CommandsDocument.self,
            from: Data(contentsOf: IosCommandRegistryTests.commandsJson)
        )
        let android = Dictionary(uniqueKeysWithValues: document.commands
            .filter { $0.platforms.contains(.android) }
            .map { ($0.name, $0) })
        for name in [
            "status", "skill", "perms", "doctor", "audit list", "audit verify", "loc fix", "loc last", "photos subjects", "photos sheet", "photos save",
            "sensor list", "notif post",
            "files fetch", "files share", "files receive", "files links", "files revoke",
            "health types", "health read", "health daily", "health write", "health delete", "batch",
        ] {
            let command = try #require(IosCommand(rawValue: name))
            let contract = try #require(android[name])
            #expect(command.tier == contract.tier, "\(name)")
            #expect(command.asks == contract.asks, "\(name)")
            #expect(command.flags == contract.flags, "\(name)")
        }
    }

    @Test("The registry is exactly the iOS commands in the protocol file, with their tier, asking and flags")
    func matchesIosContract() throws {
        let document = try JSONDecoder().decode(CommandsDocument.self, from: Data(contentsOf: Self.commandsJson))
        let ios = Dictionary(uniqueKeysWithValues: document.commands
            .filter { $0.platforms.contains(.ios) }
            .map { ($0.name, $0) })
        #expect(Set(ios.keys) == Set(IosCommand.allCases.map(\.name)))
        for command in IosCommand.allCases {
            let contract = try #require(ios[command.name])
            #expect(command.tier == contract.tier, "\(command.name)")
            #expect(command.asks == contract.asks, "\(command.name)")
            #expect(command.flags == contract.flags, "\(command.name)")
        }
    }

    @Test("The groups iOS help accepts are the iOS groups in the protocol file")
    func groupsMatchProtocolFile() throws {
        let file = try JSONDecoder().decode(PlatformGroups.self, from: Data(contentsOf: Self.commandsJson))
        #expect(IosCommand.groups == file.groupsByPlatform[CommandPlatform.ios.rawValue])
    }

    @Test("Every command's flags include fields, json and help, and asking commands take --why")
    func commonFlags() {
        for command in IosCommand.allCases {
            #expect(command.flags["fields"] == true)
            #expect(command.flags["json"] == false)
            #expect(command.flags["help"] == false)
            #expect((command.flags["why"] != nil) == (command.asks || command == .permsRequest))
        }
    }

    @Test("Help lists the usage, summary and options")
    func help() {
        #expect(IosCommandHelp.build(.shortcutsRun) == """
        receptor shortcuts run <name> [options]

        Run one of those shortcuts (asks)

        Options:
          --input TEXT          text passed to the shortcut
          --why TEXT            one line shown to the owner as your reason, if they're asked
          --fields a,b          only these fields
          --json                JSON Lines output
          --help                show this help

        """)
        #expect(IosCommandHelp.build(.locFix).contains("  --power high|balanced|low\n                        accuracy against battery (default high)\n"))
    }

    @Test("Group help lists the group's commands")
    func groupHelp() {
        #expect(IosCommandHelp.buildGroupHelp("contacts") == """
        receptor contacts

          contacts add                Add a contact (asks)
          contacts delete <id>        Delete a contact (asks)
          contacts edit <id>          Change a contact (asks)
          contacts get <id>           One contact in full
          contacts search [text]      Find contacts by name, number or email; every contact without a text

        Add --help to any command for its options.

        """)
    }

    static var commandsJson: URL {
        URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .appendingPathComponent("protocol/commands.json")
    }
}
