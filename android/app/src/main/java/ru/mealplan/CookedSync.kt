package ru.mealplan

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

internal class CookedSync(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val accountId = inputData.getString(ACCOUNT_ID) ?: return@withContext Result.failure()
        val sessions = AccountSessionStore(applicationContext)
        if (sessions.load()?.profile?.id != accountId) return@withContext Result.success()
        val store = LocalMenuStore(applicationContext, accountId)
        try {
            sendPending(store, MealApi(), sessions, accountId)
            Result.success()
        } catch (error: ApiException) {
            if (error.status == 401) Result.success() else Result.retry()
        } catch (_: IOException) {
            Result.retry()
        } finally { store.close() }
    }

    companion object {
        private const val ACCOUNT_ID = "accountId"
        private const val RECIPE_NOT_FOUND = "urn:mealplan:recipe-not-found"

        fun enqueue(context: Context, accountId: String) {
            val request = OneTimeWorkRequestBuilder<CookedSync>()
                .setInputData(workDataOf(ACCOUNT_ID to accountId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("cooked-$accountId", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        suspend fun sendPending(store: LocalMenuStore, api: MealApi, sessions: AccountSessionStore, accountId: String) =
            withContext(Dispatchers.IO) {
                val pending = store.pendingCooked()
                if (pending.isNotEmpty()) {
                    val token = sessions.token(api, accountId)
                    for (event in pending) {
                        try {
                            api.sendCooked(token, event)
                        } catch (error: ApiException) {
                            if (error.status != 404 || error.problemType != RECIPE_NOT_FOUND) throw error
                        }
                        store.acknowledgeCooked(event.eventId)
                    }
                }
            }
    }
}
