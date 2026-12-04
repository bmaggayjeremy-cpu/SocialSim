package com.socialsim.app.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "post_likes",
    indices = [
        Index(
            value = ["postId", "accountId"],
            unique = true
        ),
        Index(value = ["accountId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = PostEntity::class,
            parentColumns = ["id"],
            childColumns = ["postId"],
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
data class PostLikeEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val postId: String,
    val accountId: String,

    val createdAt: Long = System.currentTimeMillis()
)
