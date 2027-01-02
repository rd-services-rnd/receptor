package app.receptor.broker.commands

import app.receptor.broker.apps.AppIntent
import app.receptor.broker.apps.AppLaunch
import app.receptor.broker.apps.AppList
import app.receptor.broker.apps.AppOpen
import app.receptor.broker.apps.AppStop
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.screen.ScreenApp
import app.receptor.broker.screen.ScreenDump
import app.receptor.broker.screen.ScreenFind
import app.receptor.broker.screen.ScreenKey
import app.receptor.broker.screen.ScreenScroll
import app.receptor.broker.screen.ScreenShot
import app.receptor.broker.screen.ScreenSwipe
import app.receptor.broker.screen.ScreenTap
import app.receptor.broker.screen.ScreenType
import app.receptor.broker.screen.ScreenWaitFor
import app.receptor.broker.approval.CallDial
import app.receptor.broker.approval.CallHangup
import app.receptor.broker.approval.CallState
import app.receptor.broker.approval.NotifReply
import app.receptor.broker.approval.SmsAllowed
import app.receptor.broker.approval.TelStatus
import app.receptor.broker.changes.AndroidCalendarReader
import app.receptor.broker.changes.AndroidContactReader
import app.receptor.broker.changes.AndroidContactStore
import app.receptor.broker.changes.AndroidEventStore
import app.receptor.broker.changes.readItemTimeText
import app.receptor.broker.connection.DoctorProbe
import app.receptor.broker.events.EventsList
import app.receptor.broker.events.EventsTypes
import app.receptor.broker.events.EventsWait
import app.receptor.broker.events.TriggerAdd
import app.receptor.broker.events.TriggerList
import app.receptor.broker.events.TriggerRemove
import app.receptor.broker.health.HealthDaily
import app.receptor.broker.health.HealthDelete
import app.receptor.broker.health.HealthRead
import app.receptor.broker.health.HealthTypes
import app.receptor.broker.health.HealthWrite
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.phone.ContentQuery
import app.receptor.broker.phone.ContentUris
import app.receptor.broker.phone.FilesFetch
import app.receptor.broker.phone.FilesLinks
import app.receptor.broker.phone.FilesReceive
import app.receptor.broker.phone.FilesRevoke
import app.receptor.broker.phone.FilesShare
import app.receptor.broker.phone.PhotoLibrary
import app.receptor.broker.phone.findOwnSandbox
import app.receptor.broker.phone.LocFix
import app.receptor.broker.phone.LocGeofenceAdd
import app.receptor.broker.phone.LocGeofenceList
import app.receptor.broker.phone.LocGeofenceRemove
import app.receptor.broker.phone.LocHistory
import app.receptor.broker.phone.LocLast
import app.receptor.broker.phone.LocTrack
import app.receptor.broker.phone.LocalCommand
import app.receptor.broker.phone.NotifDismiss
import app.receptor.broker.phone.NotifList
import app.receptor.broker.phone.NotifOpen
import app.receptor.broker.phone.NotifRead
import app.receptor.broker.phone.NotifSnooze
import app.receptor.broker.phone.SensorList
import app.receptor.broker.phone.SensorRead
import app.receptor.broker.phone.SmsSend
import app.receptor.broker.phone.UpdateCheck
import app.receptor.broker.phone.UpdateInstall
import app.receptor.broker.phone.UpdateStatus
import app.receptor.broker.phone.AndroidUsageRecord
import app.receptor.broker.phone.UsageEvents
import app.receptor.broker.phone.UsageStats
import app.receptor.broker.pin.ScreenPin
import app.receptor.broker.pin.ScreenUnlock
import app.receptor.broker.phone.AndroidPlayback
import app.receptor.broker.risk.markSessionUntrustedAndWarn
import receptor.core.apps.UsageSummary
import receptor.core.changes.CalendarAdd
import receptor.core.changes.CalendarDelete
import receptor.core.changes.CalendarEdit
import receptor.core.changes.ContactsAdd
import receptor.core.changes.ContactsDelete
import receptor.core.changes.ContactsEdit
import receptor.core.items.CalendarEvents
import receptor.core.items.CalendarList
import receptor.core.items.ContactsGet
import receptor.core.items.ContactsSearch
import receptor.core.abilities.PermsRequest
import receptor.core.cli.MediaAction
import receptor.core.cli.MediaCommand
import receptor.core.cli.ShellAnswered
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.features.Features
import receptor.core.doctor.Doctor
import java.time.ZoneId

object BrokerCommands {
    fun registry(app: BrokerApp, getFeatures: () -> Features = { app.features }, gate: Gate) = CommandRegistry({ BrokerLog.recordFailure(it) }, gate, getFeatures).apply {
        group("status", "What you may do now, what will ask, and whether Receptor is running well")
        group("audit", "Read Activity, Receptor's record of what agents did")
        group("perms", "Which abilities are on, and asking the owner for more")
        group("skill", "Print a short guide to using this phone")
        group("doctor", "Check what stops Receptor working on this phone")
        group("files", "Files and folders the owner picked for you, share links, upload links and hashes")
        group(ShellAnswered.JOB_GROUP, "Background jobs started with exec background=true")
        group("content", "Query a content provider that has no command of its own, such as texts")
        group("contacts", "Find, read and change contacts")
        group("calendar", "Calendars and events: read and change them")
        group("notif", "Notifications on the phone")
        group("media", "Playback and media volume")
        group("cam", "Camera")
        group("photos", "Photos the owner picked for you, and saving to Photos")
        group("loc", "Where the phone is")
        group("sensor", "Motion, light, pressure and other sensors")
        group("usage", "Screen time and app use")
        group("health", "Health Connect records")
        group("screen", "Read what's on screen, and tap, type and swipe")
        group("app", "List and open apps, links and intents")
        group("sms", "Send texts to people in People")
        group("call", "Calls: dial people in People, hang up, call state")
        group("tel", "SIM and mobile network")
        group("events", "The event journal: list, and wait for new events")
        group("trigger", "Rules on the phone: run a script or webhook on an event or a schedule")
        group("batch", "Run several commands as one job, with one request")
        group("update", "Receptor's version")
        listEvery(app, getFeatures).forEach(::add)
    }

    private fun listEvery(app: BrokerApp, getFeatures: () -> Features): List<Command> = buildList {
        add(Status(app))
        add(AuditList(app))
        add(AuditVerify(app))
        add(Perms(app))
        add(PermsRequest(app.permissionRequests, { app.ids.short() }) { app.audit })
        add(Skill(app))
        add(Doctor { DoctorProbe.getFacts(app) })
        add(Batch(app) { app.policy })
        add(UpdateStatus(app))
        add(UpdateCheck { app.installSource })
        add(UpdateInstall { app.installSource })
        add(FilesShare(app))
        add(FilesFetch(app))
        add(FilesReceive(app))
        add(FilesLinks(app))
        add(FilesRevoke(app))
        app.sharedFiles.listCommands().forEach(::add)
        add(ContentQuery(app))
        add(ContentUris(getFeatures))
        val contacts = AndroidContactStore(app)
        val contactReader = AndroidContactReader(app, contacts)
        add(ContactsSearch(contactReader))
        add(ContactsGet(contactReader))
        add(ContactsAdd({ app.audit }, contacts))
        add(ContactsEdit({ app.audit }, contacts))
        add(ContactsDelete({ app.audit }, contacts))
        val events = AndroidEventStore(app)
        val calendarReader = AndroidCalendarReader(app, events)
        val markCalendarUntrusted: suspend (Call) -> Unit = { markSessionUntrustedAndWarn(app, it, "the calendar") }
        add(CalendarList(calendarReader, markCalendarUntrusted))
        add(CalendarEvents(calendarReader, ZoneId::systemDefault, markCalendarUntrusted))
        add(CalendarAdd({ app.audit }, events) { readItemTimeText(app) })
        add(CalendarEdit({ app.audit }, events) { readItemTimeText(app) })
        add(CalendarDelete({ app.audit }, events) { readItemTimeText(app) })
        add(NotifList(app))
        add(NotifRead(app))
        val playback = AndroidPlayback(app)
        MediaAction.entries.forEach { add(MediaCommand(it, playback) { app.audit }) }
        add(receptor.core.cli.PhotosSave({ app.audit }, { app.appFolders }, { findOwnSandbox(app, it) }) { PhotoLibrary(app).save(it) })
        add(receptor.core.cli.CamPhoto({ app.audit }, { app.ids.short() }, { call, lens -> app.camera.capture(call, lens) }, { app.camera.checkDelivery(it) }, app.camera.sessions))
        add(LocFix(app))
        add(LocLast(app))
        add(SensorList(app))
        add(SensorRead(app))
        add(UsageStats(app))
        add(UsageSummary({ AndroidUsageRecord(app) }, ZoneId::systemDefault))
        add(UsageEvents(app))
        add(HealthTypes(app))
        add(HealthRead(app))
        add(HealthDaily(app))
        add(HealthWrite(app))
        add(HealthDelete(app))
        add(ScreenDump(app))
        add(ScreenShot(app))
        add(ScreenApp(app))
        add(ScreenUnlock(app))
        add(ScreenPin(app))
        add(ScreenTap(app))
        add(ScreenType(app))
        add(ScreenSwipe(app))
        add(ScreenScroll(app))
        add(ScreenKey(app))
        add(ScreenWaitFor(app))
        add(ScreenFind(app))
        add(AppList(app))
        add(AppLaunch(app))
        add(AppOpen(app))
        add(AppIntent(app))
        add(AppStop(app))
        add(receptor.core.cli.NotifPost({ app.audit }) { sender, text -> BrokerNotifications.postAgentMessage(app, sender, text) })
        add(NotifDismiss(app))
        add(NotifSnooze(app))
        add(NotifOpen(app))
        add(SmsSend(app))
        add(SmsAllowed(app))
        add(CallDial(app))
        add(CallHangup(app))
        add(CallState(app))
        add(TelStatus(app))
        add(NotifReply(app))
        add(EventsList(app))
        add(EventsWait(app))
        add(EventsTypes(app))
        add(TriggerAdd(app))
        add(TriggerList(app))
        add(TriggerRemove(app))
        add(LocGeofenceAdd(app))
        add(LocGeofenceList(app))
        add(LocGeofenceRemove(app))
        add(LocTrack(app))
        add(LocHistory(app))
        add(LocalCommand("files hash", "<path>...", "SHA-256 of files"))
        add(LocalCommand("${ShellAnswered.JOB_GROUP} list", "", "List background jobs"))
        add(LocalCommand("${ShellAnswered.JOB_GROUP} wait", "<id>", "Wait for a job and show how it ended (--timeout S)"))
        add(LocalCommand("${ShellAnswered.JOB_GROUP} log", "<id>", "Show a job's output (--tail N)"))
        add(LocalCommand("${ShellAnswered.JOB_GROUP} kill", "<id>", "Stop a job and everything it started"))
    }
}
