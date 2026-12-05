package com.socialsim.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.MediaReferenceEntity
import com.socialsim.app.data.entity.PostEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

class PostMediaRepository(
    context: Context,
    private val database: AppDatabase
) {
    private val appContext = context.applicationContext

    // Kept inside roleplay_images so the existing backup process
    // includes post attachments without changing its archive format.
    private val mediaDirectory = File(
        appContext.filesDir,
        "roleplay_images/post_media"
    )

    companion object {
        private const val MAX_CAPTION_LENGTH = 2000
        private const val MAX_IMAGE_BYTES = 30L * 1024L * 1024L
        private const val MAX_VIDEO_BYTES = 150L * 1024L * 1024L
        private const val COPY_BUFFER_SIZE = 64 * 1024
    }

    suspend fun createMediaPost(
        accountId: String,
        characterId: String?,
        caption: String,
        selectedMediaUri: Uri
    ): String {
        require(accountId.isNotBlank()) {
            "An active account is required."
        }

        require(caption.length <= MAX_CAPTION_LENGTH) {
            "Post captions cannot exceed 2,000 characters."
        }

        val account = database.accountDao()
            .getById(accountId)
            ?: throw IllegalArgumentException(
                "The selected account no longer exists."
            )

        require(account.isActive) {
            "The selected account is not active."
        }

        val accountType = account.accountType
            .trim()
            .uppercase(Locale.ROOT)

        val validatedCharacterId = when (accountType) {
            "MAIN", "ALT" -> {
                require(characterId == null) {
                    "Main and Alt accounts cannot publish as another character."
                }

                null
            }

            "AI" -> {
                val link = database.characterAccountLinkDao()
                    .getByAccountId(accountId)
                    ?: throw IllegalArgumentException(
                        "This AI account is not linked to a character."
                    )

                require(characterId == link.characterId) {
                    "The selected character does not belong to this AI account."
                }

                val character = database.characterDao()
                    .getById(link.characterId)
                    ?: throw IllegalArgumentException(
                        "The linked character could not be found."
                    )

                require(character.isActive) {
                    "This character is inactive and cannot publish posts."
                }

                require(character.isMajorCharacter) {
                    "NPC accounts cannot publish through the user composer."
                }

                character.id
            }

            else -> {
                throw IllegalArgumentException(
                    "This account type cannot publish posts."
                )
            }
        }

        val mimeType =
            appContext.contentResolver.getType(selectedMediaUri)
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?: throw IllegalArgumentException(
                    "SocialSim could not determine the selected file type."
                )

        val mediaType = when {
            mimeType.startsWith("image/") -> "IMAGE"
            mimeType.startsWith("video/") -> "VIDEO"
            else -> throw IllegalArgumentException(
                "Please select an image or video file."
            )
        }

        val maximumBytes =
            if (mediaType == "IMAGE") {
                MAX_IMAGE_BYTES
            } else {
                MAX_VIDEO_BYTES
            }

        val extension = mimeType
            .substringAfter('/', "")
            .replace(Regex("[^a-z0-9]"), "")
            .ifBlank {
                if (mediaType == "IMAGE") "img" else "vid"
            }

        val mediaId = UUID.randomUUID().toString()
        val postId = UUID.randomUUID().toString()

        val savedFile = withContext(Dispatchers.IO) {
            copySelectedMedia(
                uri = selectedMediaUri,
                mediaId = mediaId,
                extension = extension,
                maximumBytes = maximumBytes
            )
        }

        try {
            val mediaReference = MediaReferenceEntity(
                id = mediaId,
                ownerAccountId = accountId,
                ownerCharacterId = validatedCharacterId,
                localUri = savedFile.absolutePath,
                mimeType = mimeType,
                mediaType = mediaType,
                fileSizeBytes = savedFile.length()
            )

            val post = PostEntity(
                id = postId,
                authorAccountId = accountId,
                authorCharacterId = validatedCharacterId,
                content = caption.trim(),
                postType = mediaType,
                mediaReferenceId = mediaId,
                visibility = "PUBLIC"
            )

            database.withTransaction {
                database.mediaReferenceDao()
                    .insert(mediaReference)

                database.postDao()
                    .insert(post)
            }

            return postId
        } catch (exception: Exception) {
            withContext(Dispatchers.IO) {
                savedFile.delete()
            }
            throw exception
        }
    }

    private fun copySelectedMedia(
        uri: Uri,
        mediaId: String,
        extension: String,
        maximumBytes: Long
    ): File {
        if (
            !mediaDirectory.exists() &&
            !mediaDirectory.mkdirs()
        ) {
            throw IllegalStateException(
                "SocialSim could not create its media folder."
            )
        }

        val destination = File(
            mediaDirectory,
            "$mediaId.$extension"
        )

        val temporary = File(
            mediaDirectory,
            "$mediaId.$extension.tmp"
        )

        try {
            val input =
                appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalArgumentException(
                        "Android could not open the selected gallery file."
                    )

            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    var totalBytes = 0L

                    while (true) {
                        val count = source.read(buffer)

                        if (count == -1) {
                            break
                        }

                        totalBytes += count

                        require(totalBytes <= maximumBytes) {
                            if (maximumBytes == MAX_IMAGE_BYTES) {
                                "Images must be 30 MB or smaller."
                            } else {
                                "Videos must be 150 MB or smaller."
                            }
                        }

                        output.write(buffer, 0, count)
                    }

                    output.flush()
                    output.fd.sync()
                }
            }

            check(
                temporary.exists() &&
                    temporary.isFile &&
                    temporary.length() > 0L
            ) {
                "The selected media file is empty or could not be copied."
            }

            check(temporary.renameTo(destination)) {
                "SocialSim could not finish saving the selected media."
            }

            return destination
        } catch (exception: Exception) {
            temporary.delete()
            destination.delete()
            throw exception
        }
    }
}
