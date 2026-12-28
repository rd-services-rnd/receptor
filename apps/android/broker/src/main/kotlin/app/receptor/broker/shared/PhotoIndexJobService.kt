package app.receptor.broker.shared

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class PhotoIndexJobService : JobService() {
    private class Run {
        val stopped = AtomicBoolean(false)
        lateinit var job: Job
    }

    private val running = ConcurrentHashMap<Int, Run>()

    private fun BrokerApp.needsPhotoJob() = prefs.getPhotoSearchSettings().isAnyOn || sharedFiles.hasPendingPhotoDeletion()

    override fun onStartJob(params: JobParameters): Boolean {
        val app = BrokerApp.of(this)
        if (!app.needsPhotoJob()) return false
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val run = Run()
        running[params.jobId] = run
        run.job = app.scope.launch(Dispatchers.IO) {
            var needsReschedule = true
            try {
                BrokerLog.catchAndRecordFailureRethrowingCancellation("Photo background indexing failed") {
                    val wasPending = app.sharedFiles.hasPendingPhotoDeletion()
                    needsReschedule = app.sharedFiles.indexInBackground({ !run.stopped.get() }) {
                        connectivity?.isActiveNetworkMetered != true
                    }
                    if (wasPending && !app.sharedFiles.hasPendingPhotoDeletion()) {
                        app.sharedFiles.syncBackgroundIndexing(startSoon = needsReschedule)
                        needsReschedule = false
                    } else {
                        app.sharedFiles.syncBackgroundIndexing()
                    }
                }
            } finally {
                running.remove(params.jobId, run)
                jobFinished(params, needsReschedule && !run.stopped.get())
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.let {
            it.stopped.set(true)
            it.job.cancel()
        }
        return BrokerApp.of(this).needsPhotoJob()
    }

    companion object {
        private const val JOB_ID_CHARGING = 2
        private const val JOB_ID_PERIODIC = 3
        private const val PERIOD_MS = 6 * 60 * 60_000L

        internal fun requiredNetworkType(isIndexing: Boolean, hasPendingDeletion: Boolean): Int =
            if (isIndexing && !hasPendingDeletion) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_NONE

        fun syncSchedule(context: Context, isAnyOn: Boolean, hasPendingDeletion: Boolean = false) {
            updateJobs(context, isAnyOn, hasPendingDeletion, startSoon = false)
        }

        fun scheduleSoon(context: Context, isAnyOn: Boolean, hasPendingDeletion: Boolean = false) {
            updateJobs(context, isAnyOn, hasPendingDeletion, startSoon = true)
        }

        private fun updateJobs(context: Context, isAnyOn: Boolean, hasPendingDeletion: Boolean, startSoon: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!isAnyOn) {
                scheduler.cancel(JOB_ID_PERIODIC)
                if (!hasPendingDeletion) {
                    scheduler.cancel(JOB_ID_CHARGING)
                    return
                }
            } else if (scheduler.getPendingJob(JOB_ID_PERIODIC)?.requiresUnmeteredNetwork() != true) {
                scheduler.scheduleIndex(buildJob(context, JOB_ID_PERIODIC, JobInfo.NETWORK_TYPE_UNMETERED).setPeriodic(PERIOD_MS))
            }

            val charging = scheduler.getPendingJob(JOB_ID_CHARGING)
            val networkType = requiredNetworkType(isAnyOn, hasPendingDeletion)
            if (!startSoon) {
                if (charging == null && !hasPendingDeletion) return
                if (charging != null && charging.matchesNetworkType(networkType)) return
            }
            scheduler.scheduleIndex(buildJob(context, JOB_ID_CHARGING, networkType))
        }

        private fun JobInfo.requiresUnmeteredNetwork() =
            requiredNetwork?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true

        private fun JobInfo.matchesNetworkType(networkType: Int) =
            if (networkType == JobInfo.NETWORK_TYPE_NONE) requiredNetwork == null else requiresUnmeteredNetwork()

        private fun buildJob(context: Context, id: Int, networkType: Int) =
            JobInfo.Builder(id, ComponentName(context, PhotoIndexJobService::class.java))
                .setRequiredNetworkType(networkType)
                .setRequiresCharging(true)
                .setPersisted(true)

        private fun JobScheduler.scheduleIndex(builder: JobInfo.Builder) {
            if (schedule(builder.build()) == JobScheduler.RESULT_FAILURE) BrokerLog.recordFailure("Photo index job could not be scheduled")
        }
    }
}
