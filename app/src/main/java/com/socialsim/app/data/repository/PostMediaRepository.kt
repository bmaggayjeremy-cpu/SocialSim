
package com.socialsim.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.socialsim.app.ai.autonomy.LiveAutonomyRuntime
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
    private val mediaDirectory = File(appContext.filesDir, "roleplay_images/post_media")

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
        require(accountId.isNotBlank()) { "An active account is required." }
        require(caption.length <= MAX_CAPTION_LENGTH) {
            "Post captions cannot exceed 2,000 characters."
        }
        val account = database.accountDao().getById(accountId)
            ?: throw IllegalArgumentException("The selected account no longer exists.")
        require(account.isActive) { "The selected account is not active." }
        val validatedCharacterId = validatePublishingIdentity(accountId, account.accountType, characterId)

        val mimeType = resolveMimeType(selectedMediaUri)
        val mediaType = when {
            mimeType.startsWith("image/") -> "IMAGE"
            mimeType.startsWith("video/") -> "VIDEO"
            else -> throw IllegalArgumentException("Please select an image or video file.")
        }
        val maximumBytes = if (mediaType == "IMAGE") MAX_IMAGE_BYTES else MAX_VIDEO_BYTES
        val extension = extensionForMime(mimeType)
        val mediaId = UUID.randomUUID().toString()
        val postId = UUID.randomUUID().toString()
        val savedFile = withContext(Dispatchers.IO) {
            copySelectedMedia(selectedMediaUri, mediaId, extension, maximumBytes)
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
                database.mediaReferenceDao().insert(mediaReference)
                database.postDao().insert(post)
            }
        } catch (exception: Exception) {
            withContext(Dispatchers.IO) { savedFile.delete() }
            throw exception
        }

        // Both the media reference and post are committed before autonomy is woken.
        LiveAutonomyRuntime.requestImmediateCycle(
            mediaPostPublished = true
        )

        return postId
    }

    /**
     * Copies an image/GIF selected for a reply into the same private media
     * directory used by ordinary media posts, then registers its existing
     * MediaReferenceEntity row. No Room schema changes are required.
     */
    suspend fun createReplyMediaReference(
        accountId: String,
        characterId: String?,
        selectedMediaUri: Uri
    ): String {
        require(accountId.isNotBlank()) { "An active account is required." }
        val account = database.accountDao().getById(accountId)
            ?: throw IllegalArgumentException("The selected account no longer exists.")
        require(account.isActive) { "The selected account is not active." }
        val validatedCharacterId =
            validatePublishingIdentity(accountId, account.accountType, characterId)
        val mimeType = resolveMimeType(selectedMediaUri)
        require(mimeType.startsWith("image/")) {
            "Replies can only include an image or GIF."
        }

        val mediaId = UUID.randomUUID().toString()
        val savedFile = withContext(Dispatchers.IO) {
            copySelectedMedia(
                uri = selectedMediaUri,
                mediaId = mediaId,
                extension = extensionForMime(mimeType),
                maximumBytes = MAX_IMAGE_BYTES
            )
        }
        try {
            database.mediaReferenceDao().insert(
                MediaReferenceEntity(
                    id = mediaId,
                    ownerAccountId = accountId,
                    ownerCharacterId = validatedCharacterId,
                    localUri = savedFile.absolutePath,
                    mimeType = mimeType,
                    mediaType = "IMAGE",
                    fileSizeBytes = savedFile.length()
                )
            )
            return mediaId
        } catch (exception: Exception) {
            withContext(Dispatchers.IO) { savedFile.delete() }
            throw exception
        }
    }

    private suspend fun validatePublishingIdentity(
        accountId: String,
        accountTypeValue: String,
        characterId: String?
    ): String? {
        return when (accountTypeValue.trim().uppercase(Locale.ROOT)) {
            "MAIN", "ALT" -> {
                require(characterId == null) {
                    "Main and Alt accounts cannot publish as another character."
                }
                null
            }
            "AI" -> {
                val link = database.characterAccountLinkDao().getByAccountId(accountId)
                    ?: throw IllegalArgumentException("This AI account is not linked to a character.")
                require(characterId == link.characterId) {
                    "The selected character does not belong to this AI account."
                }
                val character = database.characterDao().getById(link.characterId)
                    ?: throw IllegalArgumentException("The linked character could not be found.")
                require(character.isActive) { "This character is inactive and cannot publish posts." }
                require(character.isMajorCharacter) {
                    "NPC accounts cannot publish through the user composer."
                }
                character.id
            }
            else -> throw IllegalArgumentException("This account type cannot publish posts.")
        }
    }

    private fun resolveMimeType(uri: Uri): String =
        appContext.contentResolver.getType(uri)
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?: throw IllegalArgumentException("SocialSim could not determine the selected file type.")

    private fun extensionForMime(mimeType: String): String {
        // Keep the actual GIF extension so Android can decode it as animation.
        return when (mimeType.lowercase(Locale.ROOT)) {
            "image/gif" -> "gif"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            else -> mimeType.substringAfter('/', "")
                .replace(Regex("[^a-z0-9]"), "")
                .ifBlank { "img" }
        }
    }

    private fun copySelectedMedia(
        uri: Uri,
        mediaId: String,
        extension: String,
        maximumBytes: Long
    ): File {
        if (!mediaDirectory.exists() && !mediaDirectory.mkdirs()) {
            throw IllegalStateException("SocialSim could not create its media folder.")
        }
        val destination = File(mediaDirectory, "$mediaId.$extension")
        val temporary = File(mediaDirectory, "$mediaId.$extension.tmp")
        try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Android could not open the selected gallery file.")
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    var totalBytes = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count == -1) break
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
            check(temporary.exists() && temporary.isFile && temporary.length() > 0L) {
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
