package app.receptor.broker

import app.receptor.uikit.check.DeviceCheckRun
import android.app.Instrumentation
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import app.receptor.broker.storage.Db
import kotlinx.coroutines.runBlocking
import java.io.File

class StoredBoundaryInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        val app = targetContext.applicationContext as BrokerApp
        val run = DeviceCheckRun(this)
        val path = File(targetContext.cacheDir, "boundary-stored.db")
        SQLiteDatabase.deleteDatabase(path)
        val context = object : ContextWrapper(targetContext) {
            override fun getDatabasePath(name: String) = path
        }
        Db(context).use { db ->
            run.check("Registered runners") { InstrumentationChecks.verify(this) }
            run.check("Stored preferences") { StoredPreferencesChecks.verify(db) }
            run.check("Set-up picks up where it was left") { SetupResumeChecks.verify(db) }
            run.check("Stored rows") { StoredRowsChecks.verify(db, targetContext) }
            run.check("Photo search index database") { PhotoIndexDbChecks.verify(targetContext) }
            run.check("Stored feature rows") { StoredFeatureRowsChecks.verify(db, app) }
            run.check("Owner permissions") { OwnerPermissionsChecks.verify(app) }
            run.check("Remote narrowing with ${RemoteNarrowChecks.describeVerifyingProviders()}") { runBlocking { RemoteNarrowChecks.verify(app) } }
        }
        run.check("Test database removed") { check(SQLiteDatabase.deleteDatabase(path) && !path.exists()) }
        run.finish()
    }
}
