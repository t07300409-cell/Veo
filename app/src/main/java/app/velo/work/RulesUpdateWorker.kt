package app.velo.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.velo.bg.VpnController
import app.velo.core.RulesRepository
import java.util.concurrent.TimeUnit

/** Ежедневное фоновое обновление баз маршрутизации (списки доменов). */
class RulesUpdateWorker(
    context: Context,
    params: androidx.work.WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val refreshed = runCatching { RulesRepository.refresh(applicationContext) }
            .getOrDefault(false)
        if (refreshed && VpnController.status.value == VpnController.Status.Started) {
            // Применяем свежие правила без остановки защиты
            VpnController.reload(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "velo_rules_update"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<RulesUpdateWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
