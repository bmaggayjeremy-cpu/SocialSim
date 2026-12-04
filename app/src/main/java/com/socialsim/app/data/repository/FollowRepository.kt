package com.socialsim.app.data.repository

import com.socialsim.app.data.dao.AccountDao
import com.socialsim.app.data.dao.FollowDao
import com.socialsim.app.data.entity.AccountEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class FollowRepository(
    private val accountDao: AccountDao,
    private val followDao: FollowDao
) {

    val activeAccounts: Flow<List<AccountEntity>> =
        accountDao.getActiveAccounts()

    val allAccounts: Flow<List<AccountEntity>> =
        accountDao.getAll()

    // -----------------------------
    // FOLLOWING AND FOLLOWER LISTS
    // -----------------------------

    fun followingIds(accountId: String): Flow<Set<String>> {
        return followDao.getFollowingIds(accountId).map { ids ->
            ids.toSet()
        }
    }

    fun followerIds(accountId: String): Flow<List<String>> {
        return followDao.getFollowerIds(accountId)
    }

    // -----------------------------
    // COUNTS
    // -----------------------------

    fun followerCount(accountId: String): Flow<Int> {
        return followDao.getFollowerCount(accountId)
    }

    fun followingCount(accountId: String): Flow<Int> {
        return followDao.getFollowingCount(accountId)
    }

    // -----------------------------
    // FOLLOW / UNFOLLOW
    // -----------------------------

    suspend fun toggleFollow(
        followerAccountId: String,
        followedAccountId: String
    ): Boolean {

        require(followerAccountId != followedAccountId) {
            "An account cannot follow itself."
        }

        val follower = accountDao.getById(followerAccountId)
            ?: throw IllegalArgumentException(
                "The selected account no longer exists."
            )

        val followed = accountDao.getById(followedAccountId)
            ?: throw IllegalArgumentException(
                "The account you want to follow no longer exists."
            )

        require(follower.isActive) {
            "The selected account is inactive."
        }

        require(followed.isActive) {
            "You cannot follow an inactive account."
        }

        return followDao.toggleFollow(
            followerAccountId = followerAccountId,
            followedAccountId = followedAccountId
        )
    }
}
