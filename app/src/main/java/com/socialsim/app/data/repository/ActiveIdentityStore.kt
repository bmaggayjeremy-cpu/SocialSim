package com.socialsim.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.socialsim.app.data.dao.AccountDao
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
     * The currently selected Main or Alt account ID.
     * Null means no valid identity has been selected yet.
     */
    val activeAccountId: Flow<String?> =
        context.socialSimIdentityDataStore.data.map { preferences ->
            preferences[activeAccountKey]
        }

    /**
     * Saves a Main or Alt account as the active identity.
     *
     * AI accounts and inactive accounts are deliberately rejected.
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
                "Only Main and Alt accounts can be active identities."
            )
        }

        context.socialSimIdentityDataStore.edit { preferences ->
            preferences[activeAccountKey] = account.id
        }
    }

    /**
     * Clears the saved identity.
     * The UI can then choose the Main account as its fallback.
     */
    suspend fun clearActiveAccount() {
        context.socialSimIdentityDataStore.edit { preferences ->
            preferences.remove(activeAccountKey)
        }
    }

    /**
     * Checks whether an account is allowed to be selected.
     */
    fun isSelectableIdentity(account: AccountEntity): Boolean {
        val type = account.accountType.trim().uppercase()

        return account.isActive &&
            (type == "MAIN" || type == "ALT")
    }

    /**
     * Returns only active Main and Alt accounts.
     * AI accounts are never included.
     */
    fun selectableAccounts(
        accounts: List<AccountEntity>
    ): List<AccountEntity> {
        return accounts.filter { account ->
            isSelectableIdentity(account)
        }
    }
}
