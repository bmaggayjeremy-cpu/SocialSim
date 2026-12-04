package com.socialsim.app.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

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

    // Each character can have only one linked account.
    @PrimaryKey
    val characterId: String,

    // Each account can belong to only one character.
    val accountId: String,

    val createdAt: Long = System.currentTimeMillis()
)
