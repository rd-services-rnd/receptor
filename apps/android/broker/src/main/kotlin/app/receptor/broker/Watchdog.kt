package app.receptor.broker

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

private const val WATCHDOG_INTERVAL_MS = 15 * 60_000L

class Watchdog : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        BrokerApp.of(this).connectionHistory.prune()
        BrokerLog.runOrLetRecorderHandleFailure("Broker watchdog restart failed") { BrokerService.start(this) }
        return false
    }

    override fun onStopJob(params: JobParameters?) = false

    companion object {
        fun schedule(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(JOB_ID) != null) return
            js.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, Watchdog::class.java))
                .setPeriodic(WATCHDOG_INTERVAL_MS)
                .setPersisted(true)
                .build())
        }

        private const val JOB_ID = 1
    }
}
