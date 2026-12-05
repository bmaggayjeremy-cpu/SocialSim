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

    private val mediaDirectory = File(
        appContext.filesDir,
        "post_media"
    )

    companion object {
        private const val MAX_CAPTION_LENGTH = 2000

        private const val MAX_IMAGE_BYTES =
            30L * 1024L * 1024L

        private const val MAX_VIDEO_BYTES =
            150L * 1024L * 1024L

        private const val COPY_BUFFER_SIZE = 64 * 1024
    }

    /**
     * Copies a gallery image or video into SocialSim's private
     * storage and creates the media reference and post together.
     *
     * The caption is stored in PostEntity.content.
     *
     * Returns the newly created post ID.
     */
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

        require(
            account.accountType.equals("MAIN", true) ||
                account.accountType.equals("ALT", true)
        ) {
            "Only Main and Alt accounts can publish media posts."
        }

        if (characterId != null) {
            database.characterDao()
                .getById(characterId)
                ?: throw IllegalArgumentException(
                    "The selected character no longer exists."
                )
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
            .replace(
                Regex("[^a-z0-9]"),
                ""
            )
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

            val mediaReference =
                MediaReferenceEntity(
                    id = mediaId,
                    ownerAccountId = accountId,
                    ownerCharacterId = characterId,
                    localUri = savedFile.absolutePath,
                    mimeType = mimeType,
                    mediaType = mediaType,
                    fileSizeBytes = savedFile.length()
                )

            val post =
                PostEntity(
                    id = postId,
                    authorAccountId = accountId,
                    authorCharacterId = characterId,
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

                    val buffer =
                        ByteArray(COPY_BUFFER_SIZE)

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
