import Testing
@testable import ReceptorCore

@Suite("files receive input") struct FilesReceiveInputTests {
    private static func parse(_ argv: [String]) throws -> FilesReceiveInput {
        try FilesReceiveInput.parse(try IosCommandCall.parse(argv: ["files", "receive"] + argv))
    }

    @Test("A link goes to the inbox for an hour, and takes as much as the Receptor address carries")
    func defaults() throws {
        #expect(try Self.parse([]) == FilesReceiveInput(folder: "out/inbox", ttlMs: 3_600_000, maxBytes: 4_194_304))
        #expect(UploadLimit.note == "Uploads through the Receptor address can be up to 4 MB.")
    }

    @Test("The size limit is kept between 1 MB and what the address carries", arguments: [
        ("0", 1_000_000), ("-5", 1_000_000), ("2", 2_000_000), ("4", 4_000_000), ("5", 4_194_304), ("9000", 4_194_304),
    ])
    func maxBytes(text: String, bytes: Int64) throws {
        #expect(try Self.parse(["--max-mb", text]).maxBytes == bytes)
    }

    @Test("A folder is always inside the agent's own out folder", arguments: [
        ("trip", "out/trip"), ("out/trip/day 1", "out/trip/day 1"), ("~/inbox", "out/inbox"), ("files/a", "out/files/a"), ("out", "out"),
    ])
    func folders(text: String, folder: String) throws {
        #expect(try Self.parse(["--to", text]).folder == folder)
    }

    @Test("A folder outside it is refused", arguments: ["/etc", "../c2", "out/../../c2"])
    func outside(text: String) {
        #expect(throws: Reasons.fail(.failed, "Choose a folder in this agent's home.")) { try Self.parse(["--to", text]) }
    }

    @Test("A link lasts at most 7 days")
    func lifetime() throws {
        #expect(try Self.parse(["--ttl", "7d"]).ttlMs == FilesShareInput.maxTtlMs)
        #expect(throws: UsageError("--ttl can be at most 7d")) { try Self.parse(["--ttl", "8d"]) }
        #expect(throws: UsageError("--max-mb needs a whole number, got 'big'")) { try Self.parse(["--max-mb", "big"]) }
    }
}
