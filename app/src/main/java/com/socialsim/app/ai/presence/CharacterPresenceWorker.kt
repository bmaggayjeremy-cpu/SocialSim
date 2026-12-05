
package com.socialsim.app.ai.presence

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.repository.CharacterPresenceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Periodically recalculates fictional AI account presence.
 *
 * Only characters linked to accounts with accountType == "AI"
 * are processed. MAIN and ALT accounts are never assigned
 * fictional character presence.
 *
 * This worker does not generate AI messages or load GGUF models.
 */
class CharacterPresenceWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val database = AppDatabase.getDatabase(applicationContext)
            val presenceStore =
                CharacterPresenceStore(applicationContext)

            val links = database.characterAccountLinkDao()
                .observeAll()
                .first()

            var checked = 0
            var activeAiAccounts = 0
            var skippedInvalidLinks = 0

            for (link in links) {
                if (isStopped) {
                    throw CancellationException(
                        "Presence refresh was stopped."
                    )
                }

                val account = database.accountDao()
                    .getById(link.accountId)

                // Strictly exclude MAIN, ALT, and unknown account types.
                if (account == null ||
                    !account.accountType.equals("AI", ignoreCase = true)
                ) {
                    skippedInvalidLinks++
                    continue
                }

                val character = database.characterDao()
                    .getById(link.characterId)

                if (character == null || !character.isActive) {
                    skippedInvalidLinks++
                    continue
                }

                presenceStore.refreshPresence(character.id)
                checked++
                activeAiAccounts++
            }

            Result.success(
                workDataOf(
                    "characters_checked" to checked,
                    "ai_accounts_checked" to activeAiAccounts,
                    "invalid_links_skipped" to skippedInvalidLinks
                )
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
