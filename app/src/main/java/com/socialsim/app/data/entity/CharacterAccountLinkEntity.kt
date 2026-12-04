package com.socialsim.app.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import java.util.UUID

@Entity(
    tableName = "character_account_links",
    indices = [
        Index(
            value = ["accountId"],
            unique = true
        )
    ],
    foreignKeys = [
        ForeignKey(
            entity = CharacterEntity::class,
            parentColumns = ["id"],
            childColumns = ["characterId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class CharacterAccountLinkEntity(

    // One link per character.
    val characterId: String,

    // One character per AI account.
    val accountId: String,

    val createdAt: Long = System.currentTimeMillis()
)
