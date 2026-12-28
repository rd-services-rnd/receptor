import EventKit
import Foundation
import ReceptorCore
import UserNotifications

enum CapabilityProviders {
    static func buildAll() -> [any CapabilityProvider] {
        let environment = buildEnvironment()
        return [
            ContactsProvider(source: SystemContactsSource(), environment: environment),
            PerRunProvider {
                CalendarProvider(source: SystemCalendarSource(store: EKEventStore()), environment: environment)
            },
            PerRunProvider {
                RemindersProvider(source: SystemRemindersSource(store: EKEventStore()), environment: environment)
            },
            LocationProvider(source: SystemLocationSource(), environment: environment),
            PhotosSaveProvider(environment: environment),
            MotionProvider(source: SystemMotionSource(), environment: environment),
            HealthProvider(source: SystemHealthReading(), environment: environment),
            HealthChartProvider(source: SystemHealthReading(), environment: environment),
            SkillProvider(),
        ]
    }

    static func buildChangeProvider(healthOwners: any HealthOwnerStoring) -> any ChangeProviding {
        let health = HealthChangeProvider(
            source: SystemHealthReading(),
            store: SystemHealthEntryStore(),
            owners: healthOwners
        )
        return PerRunChangeProvider {
            let events = EKEventStore()
            return ItemChangeProvider(
                contacts: SystemContactsSource(),
                calendar: SystemCalendarSource(store: events),
                reminders: SystemRemindersSource(store: events),
                health: health,
                environment: buildEnvironment(),
                locale: .autoupdatingCurrent
            )
        }
    }

    @MainActor
    static func buildOwnerProviders(
        photoSearch: PhotoSearchAssembly,
        ownerStore: FileOwnerStore,
        oauthStore: any OAuthStore,
        audit: AuditLog,
        references: ActivityReferences,
        shortcuts: any ShortcutList,
        sessions: AgentSessions,
        roots: AppFileRoots,
        ids: Ids,
        readDoctorFacts: @escaping @Sendable () async -> DoctorFacts,
        findOrigin: @escaping @Sendable () async -> String?
    ) -> [any CapabilityProvider] {
        let environment = buildEnvironment()
        return [
            PhotosProvider(
                source: SystemPhotosSource(), environment: environment,
                photoSearch: photoSearch.search, photoSheet: photoSearch.sheet
            ),
            StatusProvider(
                readOwnerState: { ownerStore.find() },
                listConnections: { oauthStore.listConnections() },
                accessSources: buildAccessSources(),
                version: AppVersion.find(),
                environment: environment,
                readPhotoSearch: { photoSearch.settingsStore.read() }
            ),
            DoctorProvider(readFacts: readDoctorFacts, environment: environment),
            AuditProvider(audit: audit, environment: environment),
            CameraProvider(
                source: SystemCameraSource(),
                stage: CameraPreview(camera: SystemPhotoCamera()),
                readOwnerState: { ownerStore.find() },
                ids: ids,
                environment: environment
            ),
            NotifPostProvider(
                centre: UNUserNotificationCenter.current(),
                quota: AgentNoticeQuota(audit: audit, clock: environment.clock),
                ids: ids,
                environment: environment
            ),
            ShortcutsProvider(shortcuts: shortcuts, opener: SystemShortcutOpener(), environment: environment),
            FilesFetchProvider(
                roots: roots,
                fetch: FilesFetchRun(
                    sessions: sessions,
                    client: URLSessionDeviceTransferClient(),
                    recordInputFailure: AppLog.failureRecorder
                ),
                findOrigin: findOrigin,
                audit: audit,
                references: references,
                environment: environment
            ),
        ]
    }

    static func buildFileProviders(
        sharing: FileSharingAssembly,
        sessions: AgentSessions,
        audit: AuditLog,
        ids: Ids,
        findAddress: @escaping @Sendable () async -> FileLinkAddress?,
        onAsked: @escaping @Sendable (FileRequest, _ agentName: String) async -> Void
    ) -> [any CapabilityProvider] {
        let environment = buildEnvironment()
        let maker = FileLinkMaker(
            links: sharing.links,
            sessions: sessions,
            client: URLSessionDeviceTransferClient(),
            recordInputFailure: AppLog.failureRecorder
        )
        return [
            FilesProvider(roots: sharing.roots, environment: environment),
            FilesLinksProvider(links: sharing.links, environment: environment),
            FilesShareProvider(
                files: sharing.files,
                links: sharing.links,
                maker: maker,
                findAddress: findAddress,
                environment: environment
            ),
            FilesReceiveProvider(
                files: UploadedFiles(roots: sharing.roots),
                maker: maker,
                findAddress: findAddress,
                environment: environment
            ),
            FilesRequestProvider(
                shared: sharing.shared,
                ids: ids,
                audit: audit,
                onAsked: onAsked,
                environment: environment
            ),
        ]
    }

    static func buildEnvironment() -> CommandEnvironment {
        CommandEnvironment(files: AppFileRoots.buildOutput(), clock: SystemClock(), timeZone: .autoupdatingCurrent)
    }

    static func buildAccessSources() -> [IosAbility: any IosAccessSource] {
        [
            .contacts: SystemContactsSource(),
            .calendar: PerAskAccessSource(readAccess: SystemCalendarSource.readAccess) {
                SystemCalendarSource(store: EKEventStore())
            },
            .reminders: PerAskAccessSource(readAccess: SystemRemindersSource.readAccess) {
                SystemRemindersSource(store: EKEventStore())
            },
            .location: SystemLocationSource(),
            .photos: SystemPhotosSource(),
            .files: NoIosPermission(),
            .agentNotifications: NoticeAccessSource(),
            .camera: SystemCameraSource(),
            .motion: SystemMotionSource(),
            .health: HealthAccessSource(),
            .shortcuts: NoIosPermission(),
        ]
    }
}
