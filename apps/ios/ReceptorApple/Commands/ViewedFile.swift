import Foundation
import ReceptorCore

struct ViewedFile: Sendable, Equatable {
    let agentPath: String
    let place: FilePlace
    let version: FileVersion

    static func read(_ url: URL, of location: AppFileLocation, roots: AppFileRoots) throws -> ViewedFile {
        ViewedFile(
            agentPath: location.agentPath,
            place: try roots.getPlace(url, of: location),
            version: try LocalFile.readVersion(url.resolvingSymlinksInPath())
        )
    }
}

enum ViewedFileAnswer: Sendable, Equatable {
    case ready(ViewedFile)
    case refused(ShownFile)
}
