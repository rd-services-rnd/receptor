import Foundation
import Photos
import ReceptorCore

enum PhotoOriginal: Sendable, Equatable {
    case ready(URL)
    case downloading(percent: Int?)
    case missing
    case failed
}

protocol PhotoOriginals: IosAccessSource {
    func prepare(id: String) async -> PhotoOriginal
    func findCopy(id: String, version: FileVersion) -> URL?
    func removeCopies(keeping links: [FileLink])
}

actor PhotoDownloads {
    private var percents: [String: Int] = [:]

    func begin(_ id: String) -> Bool {
        guard percents[id] == nil else {
            return false
        }
        percents[id] = 0
        return true
    }

    func update(_ id: String, percent: Int) {
        if percents[id] != nil {
            percents[id] = percent
        }
    }

    func end(_ id: String) {
        percents[id] = nil
    }

    func findPercent(_ id: String) -> Int? {
        percents[id]
    }
}

struct SystemPhotoOriginals: PhotoOriginals {
    private static let photoTypes: [PHAssetResourceType] = [.fullSizePhoto, .photo]
    private static let videoTypes: [PHAssetResourceType] = [.fullSizeVideo, .video]

    let copies: PhotoCopies
    private let access = SystemPhotosSource()
    private let downloads = PhotoDownloads()

    func findAccess() -> IosAccess {
        access.findAccess()
    }

    func askAccess() async -> IosAccess {
        await access.askAccess()
    }

    func findCopy(id: String, version: FileVersion) -> URL? {
        copies.find(id: id, version: version)
    }

    func removeCopies(keeping links: [FileLink]) {
        copies.removeUnused(keeping: links)
    }

    func prepare(id: String) async -> PhotoOriginal {
        guard let asset = PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject,
              let resource = Self.findResource(asset) else {
            return .missing
        }
        let target = copies.buildTarget(
            id: id,
            editedMs: asset.modificationDate.map(CommandTime.toMs) ?? 0,
            name: Self.buildName(asset, resource: resource)
        )
        if copies.isFinished(target) {
            return .ready(target.url)
        }
        if let percent = await downloads.findPercent(id) {
            return .downloading(percent: percent)
        }
        switch await write(resource, to: target, isNetworkAllowed: false) {
        case .written:
            return .ready(target.url)
        case .needsNetwork:
            await startDownload(id: id, resource: resource, target: target)
            return .downloading(percent: nil)
        case .failed:
            return .failed
        }
    }

    private enum WriteResult {
        case written
        case needsNetwork
        case failed
    }

    private func startDownload(id: String, resource: PHAssetResource, target: PhotoCopies.Target) async {
        guard await downloads.begin(id) else {
            return
        }
        nonisolated(unsafe) let resource = resource
        Task {
            _ = await write(resource, to: target, isNetworkAllowed: true) { fraction in
                Task { await downloads.update(id, percent: Int(fraction * 100)) }
            }
            await downloads.end(id)
        }
    }

    private func write(
        _ resource: PHAssetResource,
        to target: PhotoCopies.Target,
        isNetworkAllowed: Bool,
        onProgress: (@Sendable (Double) -> Void)? = nil
    ) async -> WriteResult {
        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = isNetworkAllowed
        options.progressHandler = onProgress
        do {
            let part = try copies.createPart(target)
            try await PHAssetResourceManager.default().writeData(for: resource, toFile: part, options: options)
            try copies.finish(target, part: part)
            return .written
        } catch let error as PHPhotosError where error.code == .networkAccessRequired && !isNetworkAllowed {
            return .needsNetwork
        } catch {
            AppLog.record(.photoOriginalFailed)
            return .failed
        }
    }

    private static func findResource(_ asset: PHAsset) -> PHAssetResource? {
        let resources = PHAssetResource.assetResources(for: asset)
        let types = asset.mediaType == .video ? videoTypes : photoTypes
        return types.lazy.compactMap { type in resources.first { $0.type == type } }.first
    }

    private static func buildName(_ asset: PHAsset, resource: PHAssetResource) -> String {
        let original = PHAssetResource.assetResources(for: asset).first { $0.type == .photo || $0.type == .video } ?? resource
        let stem = (original.originalFilename as NSString).deletingPathExtension
        let suffix = (resource.originalFilename as NSString).pathExtension
        return suffix.isEmpty ? stem : stem + "." + suffix
    }
}
