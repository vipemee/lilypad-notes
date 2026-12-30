package io.github.vipemee.lilypad

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import io.github.vipemee.pond.pond

/** The periodic background sync, as in FrogTick (platform scheduler: no push service, no Google). */
class SyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (pond.account == null) return false
        app.syncAll(library.fullDue) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        const val ID = 1

        /** Replacing a job that is running cancels it, so an existing one is kept unless asked. */
        fun schedule(context: Context, replace: Boolean = false) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!replace && scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, SyncJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(Setting.SYNC_BACKGROUND_MIN.get(context) * 60_000L)
                    .setPersisted(true)
                    .build(),
            )
        }

        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(ID)
    }
}
