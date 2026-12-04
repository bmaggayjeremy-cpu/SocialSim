package com.socialsim.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.socialsim.app.data.entity.CharacterAccountLinkEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CharacterAccountLinkDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(link: CharacterAccountLinkEntity)

    @Update
    suspend fun update(link: CharacterAccountLinkEntity)

    @Query(
        """
        SELECT * FROM character_account_links
        WHERE characterId = :characterId
        LIMIT 1
        """
    )
    suspend fun getByCharacterId(
        characterId: String
    ): CharacterAccountLinkEntity?

    @Query(
        """
        SELECT * FROM character_account_links
        WHERE accountId = :accountId
        LIMIT 1
        """
    )
    suspend fun getByAccountId(
        accountId: String
    ): CharacterAccountLinkEntity?

    @Query(
        """
        SELECT * FROM character_account_links
        ORDER BY createdAt ASC
        """
    )
    fun observeAll(): Flow<List<CharacterAccountLinkEntity>>

    @Query(
        """
        UPDATE character_account_links
        SET accountId = :accountId
        WHERE characterId = :characterId
        """
    )
    suspend fun changeAccountForCharacter(
        characterId: String,
        accountId: String
    )

    @Query(
        """
        DELETE FROM character_account_links
        WHERE characterId = :characterId
        """
    )
    suspend fun deleteForCharacter(
        characterId: String
    )
}
