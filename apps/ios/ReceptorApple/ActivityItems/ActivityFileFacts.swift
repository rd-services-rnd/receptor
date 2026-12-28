import Foundation
import ReceptorCore
import UniformTypeIdentifiers

enum ActivityFileFacts {
    static let pictureMaxPx = 1200
    static let changedNote = "Changed since. Opens today’s version."
    private static let separator = " · "

    static func isPicture(path: String) -> Bool {
        findType(path)?.conforms(to: .image) ?? false
    }

    static func build(
        _ url: URL,
        place: ActivityFilePlace,
        recorded: FileVersion?,
        opening: ActivityItemOpening
    ) throws -> ActivityItemFacts {
        let version = try LocalFile.readVersion(url)
        let isPicture = isPicture(path: url.lastPathComponent)
        let size = version.sizeBytes.formatted(.byteCount(style: .file))
        return ActivityItemFacts(
            symbolName: isPicture ? "photo" : "doc",
            title: place.name,
            detail: [buildKind(url.lastPathComponent), size, place.folder].compactMap { $0 }.joined(separator: separator),
            note: recorded.map(version.hasChanged(since:)) == true ? changedNote : nil,
            picture: isPicture ? findPicture(url) : nil,
            opening: opening
        )
    }

    private static func findPicture(_ url: URL) -> Data? {
        do {
            return try ImageRender.render(fileAt: url, crop: nil, maxPx: pictureMaxPx, forceJpeg: true).data
        } catch {
            AppLog.record(.activityPictureUndecodable)
            return nil
        }
    }

    private static func buildKind(_ name: String) -> String {
        findType(name)?.preferredFilenameExtension?.uppercased() ?? LinkedFiles.fallbackKind
    }

    private static func findType(_ path: String) -> UTType? {
        UTType(filenameExtension: (path as NSString).pathExtension)
    }
}
