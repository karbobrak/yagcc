package cz.kalendar.data

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Hlídání synchronizace kalendářů: pravidelně kontroluje, že hlídané kalendáře mají v systémové
 * databázi zapnuté stahování (SYNC_EVENTS) a viditelnost, a případně je znovu zapne.
 */
object SyncGuard {

    private const val TAG = "SyncGuard"
    private const val WORK_NAME = "calendar-sync-guard"

    /** Naplánuje kontrolu každou hodinu (WorkManager drží plán i po restartu telefonu). */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncGuardWorker>(1, TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /**
     * Provede jednu kontrolu. Při prvním spuštění převezme jako hlídané všechny serverové kalendáře,
     * které se právě synchronizují. Vrací seznam opravených kalendářů.
     */
    suspend fun run(context: Context): List<String> {
        val repo = CalendarRepository(context)
        if (!repo.hasPermissions()) return emptyList()
        val settingsRepo = SettingsRepository(context)
        val settings = settingsRepo.settings.first()
        val keys = settings.guardedCalendarKeys ?: repo.loadCalendars()
            .filter { it.canBeGuarded && it.syncEvents }
            .map { it.syncKey }
            .toSet()
            .also { settingsRepo.setGuardedCalendars(it) }
        val fixed = repo.enforceCalendarSync(keys)
        if (fixed.isNotEmpty()) {
            Log.i(TAG, "Znovu zapnuta synchronizace: $fixed")
            settingsRepo.recordGuardFix(System.currentTimeMillis(), fixed.joinToString(", "))
        }
        return fixed
    }
}

class SyncGuardWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        SyncGuard.run(applicationContext)
        Result.success()
    } catch (e: SecurityException) {
        // Bez oprávnění ke kalendáři není co hlídat; zkusí se to při dalším běhu.
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}
