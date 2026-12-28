public struct FileLinksFile: VersionedFileContent {
    private enum CodingKeys: String, CodingKey {
        case links
        case uploads
    }

    public static let currentVersion = 1
    public static let empty = FileLinksFile(links: [])

    public let links: [FileLink]
    public let uploads: [UploadLink]

    public init(links: [FileLink], uploads: [UploadLink] = []) {
        self.links = links
        self.uploads = uploads
    }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        links = try values.decode([FileLink].self, forKey: .links)
        uploads = try values.decodeIfPresent([UploadLink].self, forKey: .uploads) ?? []
    }

    public func encode(to encoder: any Encoder) throws {
        var values = encoder.container(keyedBy: CodingKeys.self)
        try values.encode(links, forKey: .links)
        if !uploads.isEmpty {
            try values.encode(uploads, forKey: .uploads)
        }
    }

    var count: Int {
        links.count + uploads.count
    }

    func listAll() -> [any AgentLink] {
        links + uploads
    }

    func filter(_ isKept: (any AgentLink) -> Bool) -> FileLinksFile {
        FileLinksFile(links: links.filter(isKept), uploads: uploads.filter(isKept))
    }
}
