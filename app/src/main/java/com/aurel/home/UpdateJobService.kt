package com.aurel.home

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Every few hours, on the network the user chose (Settings > App updates), downloads a newer Aurel in the
 * background and tells the user it is ready; see [Updater.autoDownload]. Android keeps the job across reboots.
 */
class UpdateJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val ctx = applicationContext
        Thread({
            runCatching { Updater.autoDownload(ctx) }
            jobFinished(params, false)
        }, "update-job").apply { isDaemon = true; start() }
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        private const val ID = 4201
        private const val EVERY_MS = 6 * 3_600_000L

        /** Makes the schedule match the setting; harmless to call often. */
        fun schedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            val mode = Config(ctx).autoUpdate
            if (mode == "off") { js.cancel(ID); return }
            val network = if (mode == "any") JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED
            if (js.getPendingJob(ID)?.networkType == network) return
            js.schedule(JobInfo.Builder(ID, ComponentName(ctx, UpdateJobService::class.java))
                .setRequiredNetworkType(network).setRequiresBatteryNotLow(true).setPeriodic(EVERY_MS).setPersisted(true).build())
        }
    }
}
