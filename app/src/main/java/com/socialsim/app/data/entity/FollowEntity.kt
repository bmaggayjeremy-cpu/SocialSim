package com.socialsim.app.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "account_follows",
    indices = [
        Index(
            value = ["followerAccountId", "followedAccountId"],
            unique = true
        ),
        Index(value = ["followedAccountId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["followerAccountId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["followedAccountId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class FollowEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val followerAccountId: String,

    val followedAccountId: String,

    val createdAt: Long = System.currentTimeMillis()
)
