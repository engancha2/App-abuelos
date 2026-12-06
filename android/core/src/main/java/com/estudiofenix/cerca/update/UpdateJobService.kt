package com.estudiofenix.cerca.update

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log

/** La comprobación de [SelfUpdate], en segundo plano y con red (Android la lanza cada 3 h, o cuando se le pide). */
class UpdateJobService : JobService() {
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        worker = Thread {
            runCatching { SelfUpdate.run(applicationContext) }.onFailure { Log.w("SelfUpdate", "Comprobar", it) }
            jobFinished(params, false)
        }.also { it.start() }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        return false // la periódica vuelve a tocar igualmente
    }
}
