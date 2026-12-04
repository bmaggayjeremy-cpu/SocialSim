package com.socialsim.app.data.repository

import com.socialsim.app.data.dao.AccountDao
import com.socialsim.app.data.entity.AccountEntity
import kotlinx.coroutines.flow.Flow

class AccountRepository(
    private val accountDao: AccountDao
) {
    val allAccounts: Flow<List<AccountEntity>> =
        accountDao.getAll()

    val activeAccounts: Flow<List<AccountEntity>> =
        accountDao.getActiveAccounts()

    suspend fun getAccount(id: String): AccountEntity? {
        return accountDao.getById(id)
    }

    suspend fun getMainAccount(): AccountEntity? {
        return accountDao.getMainAccount()
    }

    suspend fun createAccount(account: AccountEntity) {
        accountDao.insert(account)
    }

    suspend fun updateAccount(account: AccountEntity) {
        accountDao.update(
            account.copy(updatedAt = System.currentTimeMillis())
        )
    }

    suspend fun deleteAccount(account: AccountEntity) {
        accountDao.delete(account)
    }
}
