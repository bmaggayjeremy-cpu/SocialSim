
package com.socialsim.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.socialsim.app.data.dao.AccountDao
import com.socialsim.app.data.dao.CharacterAccountLinkDao
import com.socialsim.app.data.dao.CharacterDao
import com.socialsim.app.data.entity.AccountEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.socialSimIdentityDataStore by preferencesDataStore(
    name = "socialsim_active_identity"
)

class ActiveIdentityStore(
    private val context: Context,
    private val accountDao: AccountDao
) {

    private val activeAccountKey =
        stringPreferencesKey("active_identity_account_id")

    /**
     * The currently selected account identity.
     *
     * Supported identities:
     * - Main account
     * - Alt accounts
     * - Active AI accounts linked to active Major Characters
     *
     * NPC accounts are never selectable.
     */
    val activeAccountId: Flow<String?> =
        context.socialSimIdentityDataStore.data.map { preferences ->
            preferences[activeAccountKey]
        }

    /**
     * Saves a Main or Alt account as the active identity.
     *
     * This existing method intentionally remains restricted
     * to human Main and Alt accounts.
     */
    suspend fun setActiveAccount(accountId: String) {
        val account = accountDao.getById(accountId)
            ?: throw IllegalArgumentException("Account not found.")

        if (!account.isActive) {
            throw IllegalArgumentException(
                "This account is inactive and cannot be selected."
            )
        }

        if (!isSelectableIdentity(account)) {
            throw IllegalArgumentException(
                "Only Main and Alt accounts can be selected with this method."
            )
        }

        saveActiveAccount(account.id)
    }

    /**
     * Selects an AI account belonging to an active Major Character.
     *
     * Validation is performed against the actual Room records:
     * 1. The account must exist and be active.
     * 2. The account type must be AI.
     * 3. The account must have a character-account link.
     * 4. The linked character must exist and be active.
     * 5. The linked character must be a Major Character.
     *
     * NPC accounts and unlinked AI accounts are rejected.
     *
     * This uses existing DAOs and does not modify the Room schema.
     */
    suspend fun setActiveMajorCharacterAccount(
        accountId: String,
        characterAccountLinkDao: CharacterAccountLinkDao,
        characterDao: CharacterDao
    ) {
        val account = accountDao.getById(accountId)
            ?: throw IllegalArgumentException("Account not found.")

        if (!account.isActive) {
            throw IllegalArgumentException(
                "This account is inactive and cannot be selected."
            )
        }

        if (account.accountType.trim().uppercase() != "AI") {
            throw IllegalArgumentException(
                "This account is not an AI character account."
            )
        }

        val link = characterAccountLinkDao.getByAccountId(accountId)
            ?: throw IllegalArgumentException(
                "This AI account is not linked to a character."
            )

        val character = characterDao.getById(link.characterId)
            ?: throw IllegalArgumentException(
                "The linked character could not be found."
            )

        if (!character.isActive) {
            throw IllegalArgumentException(
                "This character is inactive and cannot be selected."
            )
        }

        if (!character.isMajorCharacter) {
            throw IllegalArgumentException(
                "NPC accounts cannot be selected as active identities."
            )
        }

        saveActiveAccount(account.id)
    }

    /**
     * Internal shared persistence method.
     */
    private suspend fun saveActiveAccount(accountId: String) {
        context.socialSimIdentityDataStore.edit { preferences ->
            preferences[activeAccountKey] = accountId
        }
    }

    /**
     * Clears the saved identity.
     *
     * The UI can then choose the Main account as its fallback.
     */
    suspend fun clearActiveAccount() {
        context.socialSimIdentityDataStore.edit { preferences ->
            preferences.remove(activeAccountKey)
        }
    }

    /**
     * Checks whether an account is a selectable human identity.
     *
     * Major Character AI accounts are validated separately.
     */
    fun isSelectableIdentity(account: AccountEntity): Boolean {
        val type = account.accountType.trim().uppercase()

        return account.isActive &&
            (type == "MAIN" || type == "ALT")
    }

    /**
     * Checks whether an account is selectable when the caller
     * supplies the IDs of already-validated Major Character accounts.
     *
     * The supplied set must come from verified character-account links,
     * not from an unfiltered list of AI accounts.
     */
    fun isSelectableIdentity(
        account: AccountEntity,
        majorCharacterAccountIds: Set<String>
    ): Boolean {
        if (!account.isActive) return false

        val type = account.accountType.trim().uppercase()

        return when (type) {
            "MAIN", "ALT" -> true
            "AI" -> account.id in majorCharacterAccountIds
            else -> false
        }
    }

    /**
     * Returns active Main and Alt accounts.
     *
     * AI accounts are deliberately excluded from this legacy method.
     */
    fun selectableAccounts(
        accounts: List<AccountEntity>
    ): List<AccountEntity> {
        return accounts.filter { account ->
            isSelectableIdentity(account)
        }
    }

    /**
     * Returns active Main, Alt, and verified Major Character accounts.
     *
     * NPC and unlinked AI accounts remain excluded.
     */
    fun selectableAccounts(
        accounts: List<AccountEntity>,
        majorCharacterAccountIds: Set<String>
    ): List<AccountEntity> {
        return accounts.filter { account ->
            isSelectableIdentity(
                account = account,
                majorCharacterAccountIds = majorCharacterAccountIds
            )
        }
    }
}
