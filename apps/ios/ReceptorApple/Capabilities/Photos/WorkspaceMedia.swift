import AVFoundation
import Darwin
import Foundation
import ImageIO
import ReceptorCore
import ReceptorProtocol
import UIKit
import UniformTypeIdentifiers

struct WorkspaceMedia: Sendable {
    static let maxBytes = 100_000_000
    static let pictureMaxPx = 800

    let snapshot: MediaSnapshot
    let name: String
    let sizeBytes: Int
    let type: UTType
    let mimeType: String
    let picture: Data

    var isVideo: Bool {
        type.conforms(to: .movie)
    }

    static func read(_ path: String, roots: AppFileRoots) async throws -> WorkspaceMedia {
        let missing = Reasons.fail(.notFound, "Choose a file in your out/ folder.")
        guard !path.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("/"),
              !path.contains("\0"), let location = roots.findLocation(path),
              location.root == .out, !location.isRoot else { throw missing }
        let descriptor = open(location.url.path(percentEncoded: false), O_RDONLY | O_NOFOLLOW_ANY | O_NONBLOCK | O_CLOEXEC)
        guard descriptor >= 0 else { throw missing }
        let file = FileHandle(fileDescriptor: descriptor, closeOnDealloc: true)
        var info = stat()
        guard fstat(file.fileDescriptor, &info) == 0, info.st_mode & S_IFMT == S_IFREG else { throw missing }
        try roots.healthFiles?.requireNoHealth(at: location.url)
        try roots.healthFiles?.requireNoHealth(in: file)
        guard info.st_size > 0, info.st_size <= maxBytes,
              let data = try file.read(upToCount: maxBytes + 1), data.count == info.st_size else {
            throw Reasons.fail(.failed, "Choose a non-empty file up to 100 MB.")
        }
        guard let type = findType(data), let mime = type.preferredMIMEType else { throw unsupported }
        let snapshot = try MediaSnapshot(data: data, type: type)
        return WorkspaceMedia(
            snapshot: snapshot,
            name: location.url.lastPathComponent,
            sizeBytes: data.count,
            type: type,
            mimeType: mime,
            picture: try await buildPicture(snapshot.url, type: type)
        )
    }

    private static var unsupported: CommandFailure {
        Reasons.fail(.failed, "Choose an image or video.")
    }

    private static func findType(_ data: Data) -> UTType? {
        if let source = CGImageSourceCreateWithData(data as CFData, nil),
           let identifier = CGImageSourceGetType(source), let type = UTType(identifier as String),
           type.conforms(to: .image), CGImageSourceGetCount(source) > 0,
           CGImageSourceGetStatus(source) == .statusComplete,
           CGImageSourceCopyPropertiesAtIndex(source, 0, nil) != nil {
            return type
        }
        guard data.count >= 12, data[4..<8].elementsEqual("ftyp".utf8) else {
            return nil
        }
        return data[8..<12].elementsEqual("qt  ".utf8) ? .quickTimeMovie : .mpeg4Movie
    }

    private static func buildPicture(_ url: URL, type: UTType) async throws -> Data {
        do {
            guard type.conforms(to: .movie) else {
                return try ImageRender.render(fileAt: url, crop: nil, maxPx: pictureMaxPx, forceJpeg: true).data
            }
            guard UIVideoAtPathIsCompatibleWithSavedPhotosAlbum(url.path(percentEncoded: false)) else {
                throw unsupported
            }
            let generator = AVAssetImageGenerator(asset: AVURLAsset(url: url))
            generator.appliesPreferredTrackTransform = true
            generator.maximumSize = CGSize(width: pictureMaxPx, height: pictureMaxPx)
            return try ImageRender.encode(try await generator.image(at: .zero).image, type: .jpeg)
        } catch {
            AppLog.record(.photosSaveUnsupported)
            throw unsupported
        }
    }
}

final class MediaSnapshot: Sendable {
    let url: URL

    init(data: Data, type: UTType) throws {
        let destination = URL.temporaryDirectory.appending(path: UUID().uuidString).appendingPathExtension(for: type)
        try data.write(to: destination, options: .withoutOverwriting)
        url = destination
    }

    deinit {
        do { try FileManager.default.removeItem(at: url) }
        catch { AppLog.record(.capabilityFailed) }
    }
}
