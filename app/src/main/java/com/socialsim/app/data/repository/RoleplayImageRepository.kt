package com.socialsim.app.data.repository

import android.content.Context
import android.graphics.Bitmap
import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.MediaReferenceEntity
import com.socialsim.app.data.entity.PostEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class RoleplayImageApproval(
    val filePath: String,
    val mediaReferenceId: String,
    val postId: String?
)

class RoleplayImageRepository(
    context: Context,
    private val database: AppDatabase
) {
    private val appContext = context.applicationContext

    suspend fun approveImage(
        characterId: String,
        bitmap: Bitmap,
        caption: String = "",
        postToCharacterProfile: Boolean = false
    ): RoleplayImageApproval = withContext(Dispatchers.IO) {

        require(characterId.isNotBlank()) {
            "A character is required for this image."
        }

        val character = database.characterDao()
            .getById(characterId)
            ?: throw IllegalArgumentException(
                "The character could not be found."
            )

        var linkedAccountId: String? = null

        if (postToCharacterProfile) {
            val link = database.characterAccountLinkDao()
                .getByCharacterId(characterId)
                ?: throw IllegalStateException(
                    "This character does not have a linked AI account."
                )

            val account = database.accountDao()
                .getById(link.accountId)
                ?: throw IllegalStateException(
                    "The character's linked account could not be found."
                )

            require(account.accountType.equals("AI", ignoreCase = true)) {
                "Only the character's AI account can publish this image."
            }

            require(account.isActive) {
                "The character's account is inactive."
            }

            linkedAccountId = account.id
        }

        val imageDirectory = File(
            appContext.filesDir,
            "roleplay_images"
        )

        if (!imageDirectory.exists() && !imageDirectory.mkdirs()) {
            throw IllegalStateException(
                "SocialSim could not create its private image folder."
            )
        }

        val imageId = UUID.randomUUID().toString()
        val imageFile = File(imageDirectory, "$imageId.jpg")

        try {
            val compressed = FileOutputStream(imageFile).use { output ->
                bitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    92,
                    output
                )
            }

            check(compressed) {
                "SocialSim could not save the generated image."
            }

            val mediaReference = MediaReferenceEntity(
                id = imageId,
                ownerCharacterId = characterId,
                localUri = imageFile.absolutePath,
                mimeType = "image/jpeg",
                mediaType = "IMAGE",
                fileSizeBytes = imageFile.length()
            )

            val postId = if (postToCharacterProfile) {
                UUID.randomUUID().toString()
            } else {
                null
            }

            val cleanedCaption = caption.trim()

            val post = if (postId != null) {
                PostEntity(
                    id = postId,
                    authorAccountId = requireNotNull(linkedAccountId),
                    authorCharacterId = characterId,
                    content = cleanedCaption.ifBlank {
                        "A moment from ${character.displayName}'s roleplay."
                    },
                    postType = "IMAGE",
                    mediaReferenceId = mediaReference.id,
                    visibility = "PUBLIC"
                )
            } else {
                null
            }

            database.withTransaction {
                database.mediaReferenceDao().insert(mediaReference)

                if (post != null) {
                    database.postDao().insert(post)
                }
            }

            RoleplayImageApproval(
                filePath = imageFile.absolutePath,
                mediaReferenceId = mediaReference.id,
                postId = postId
            )
        } catch (exception: Exception) {
            imageFile.delete()
            throw exception
        }
    }
}
