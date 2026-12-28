import Foundation
import ReceptorCore

struct FileSharingAssembly: Sendable {
    static let heldDownloadsRecordedPerMinute = 10
    static let minuteMs: Int64 = 60_000

    let shared: SharedFiles
    let roots: AppFileRoots
    let links: FileLinks
    let references: ActivityReferences
    let downloads = RunningDownloads()
    let files: LinkedFiles

    init(folder: StorageFolder, ownerStore: FileOwnerStore, oauthStore: any OAuthStore, clock: any Clock, ids: Ids) {
        let shared = SharedFiles(
            store: VersionedFileStore(folder: folder, name: .sharedFiles, unreadableName: .sharedFilesUnreadable),
            bookmarks: SystemFileBookmarks()
        )
        let roots = AppFileRoots.buildDefault(shared: shared)
        self.shared = shared
        self.roots = roots
        let references = ActivityReferences(
            store: FileActivityReferenceStore(folder: folder),
            recordFailure: AppLog.failureRecorder
        )
        self.references = references
        links = FileLinks(
            store: FileLinkFileStore(folder: folder),
            clock: clock,
            ids: ids,
            findRefusal: { ownerStore.find().findLinkRefusal(connectionId: $0) },
            isSignedIn: { oauthStore.hasCodeOrUnusedRefreshToken(connectionId: $0, nowMs: clock.nowMs()) },
            onEnd: { references.endLinks($0) },
            recordFailure: AppLog.failureRecorder
        )
        files = LinkedFiles(roots: roots, originals: SystemPhotoOriginals(copies: .buildDefault()))
    }

    func removeUnusedCopies() {
        files.originals.removeCopies(keeping: links.listLive())
    }

    @MainActor
    func buildUploadAnswers(
        ownerStore: FileOwnerStore,
        consent: SharingConsent,
        audit: AuditLog,
        clock: any Clock,
        model: OwnerModel
    ) -> UploadAnswers {
        let uploaded = UploadedFiles(roots: roots)
        let references = self.references
        return UploadAnswers(links: links, clock: clock, ports: UploadPorts(
            canReceive: { link in consent.refusal() == nil && ownerStore.find().canReceiveUpload(link) },
            save: { files, link in try uploaded.save(files, link: link) },
            discard: { saved, link in uploaded.discard(saved, link: link) },
            recordUpload: { saved, link in
                let entry = audit.record(actor: link.connectionId, action: OwnerAuditAction.filesUpload.key, detail: saved.name)
                let item = uploaded.findActivityItem(saved, link: link)
                references.add(ActivitySubject(item: item, link: .build(link)), to: entry)
                Task { @MainActor in model.refresh() }
            }
        ))
    }

    @MainActor
    func buildAnswers(
        ownerStore: FileOwnerStore,
        consent: SharingConsent,
        audit: AuditLog,
        clock: any Clock,
        model: OwnerModel,
        notifier: RequestNotifier
    ) -> FileLinkAnswers {
        let files = self.files
        let references = self.references
        let heldDownloads = OAuthAuditRateLimit(
            maxPerWindow: Self.heldDownloadsRecordedPerMinute,
            windowMs: Self.minuteMs,
            clock: clock
        )
        let notices = SendNotices { await notifier.post($0) }
        return FileLinkAnswers(links: links, downloads: downloads, ports: FileLinkPorts(
            isHeld: { link in ownerStore.find().isDownloadHeld(link) },
            canServe: { link in consent.refusal() == nil && ownerStore.find().canServeDownload(link) },
            open: { link in files.open(link) },
            recordDownload: { link, outcome in
                let entry = audit.record(
                    actor: link.connectionId,
                    action: OwnerAuditAction.filesDownload.key,
                    detail: link.name,
                    outcome: outcome
                )
                references.add(.build(link), to: entry)
                Task { @MainActor in model.refresh() }
            },
            recordHeldDownload: { link in
                guard heldDownloads.admit() else {
                    return
                }
                Task { @MainActor in
                    audit.record(
                        actor: OwnerAuditAction.systemActor,
                        action: OwnerAuditAction.filesDownloadHeld.key,
                        detail: model.findAgentName(actor: link.connectionId) ?? ActivityLine.goneAgentName
                    )
                    model.refresh()
                }
            },
            askToKeepOpen: { link in await notices.askToKeepOpen(link) }
        ))
    }
}
