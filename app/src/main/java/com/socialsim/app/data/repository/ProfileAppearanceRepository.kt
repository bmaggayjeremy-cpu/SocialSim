package com.socialsim.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.MediaReferenceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class ProfileAppearanceRepository(
    context: Context,
    private val database: AppDatabase
) {
    private val appContext = context.applicationContext
    private val profileDirectory = File(
        appContext.filesDir,
        "roleplay_images/profile_pictures"
    )
    private val appearanceFile = File(
        appContext.filesDir,
        "roleplay_images/profile_appearance.json"
    )

    companion object {
        private const val MAX_PROFILE_IMAGE_BYTES = 20L * 1024L * 1024L
        private val fileLock = Any()
    }

    suspend fun saveAccountProfile(
        accountId: String,
        photoUri: Uri?,
        appearanceDescription: String
    ): AccountEntity {
        val currentAccount = database.accountDao().getById(accountId)
            ?: throw IllegalArgumentException("The account could not be found.")

        require(
            currentAccount.accountType.equals("MAIN", true) ||
                currentAccount.accountType.equals("ALT", true)
        ) {
            "Only Main and Alt accounts can edit a personal profile here."
        }

        val newMedia = photoUri?.let { uri ->
            withContext(Dispatchers.IO) {
                copyProfileImage(
                    uri = uri,
                    ownerAccountId = accountId,
                    ownerCharacterId = null
                )
            }
        }

        val updatedAccount = database.withTransaction {
            val account = database.accountDao().getById(accountId)
                ?: throw IllegalArgumentException("The account could not be found.")

            if (newMedia != null) {
                database.mediaReferenceDao().insert(newMedia)
            }

            account.copy(
                profileMediaId = newMedia?.id ?: account.profileMediaId,
                updatedAt = System.currentTimeMillis()
            ).also {
                database.accountDao().update(it)
            }
        }

        writeAppearanceDescription(
            collection = "accounts",
            ownerId = accountId,
            description = appearanceDescription
        )

        return updatedAccount
    }

    suspend fun saveCharacterProfile(
        characterId: String,
        photoUri: Uri?,
        appearanceDescription: String
    ): CharacterEntity {
        database.characterDao().getById(characterId)
            ?: throw IllegalArgumentException("The character could not be found.")

        val link = database.characterAccountLinkDao()
            .getByCharacterId(characterId)
            ?: throw IllegalStateException(
                "This character does not have its required linked AI account."
            )

        val newMedia = photoUri?.let { uri ->
            withContext(Dispatchers.IO) {
                copyProfileImage(
                    uri = uri,
                    ownerAccountId = link.accountId,
                    ownerCharacterId = characterId
                )
            }
        }

        val updatedCharacter = database.withTransaction {
            val character = database.characterDao().getById(characterId)
                ?: throw IllegalArgumentException("The character could not be found.")

            val account = database.accountDao().getById(link.accountId)
                ?: throw IllegalStateException(
                    "The character's linked AI account could not be found."
                )

            require(account.accountType.equals("AI", true)) {
                "The character link does not point to an AI account."
            }

            if (newMedia != null) {
                database.mediaReferenceDao().insert(newMedia)
            }

            val mediaId = newMedia?.id ?: character.profileMediaId

            val savedCharacter = character.copy(
                profileMediaId = mediaId,
                updatedAt = System.currentTimeMillis()
            )

            database.characterDao().update(savedCharacter)

            database.accountDao().update(
                account.copy(
                    profileMediaId = mediaId,
                    updatedAt = System.currentTimeMillis()
                )
            )

            savedCharacter
        }

        writeAppearanceDescription(
            collection = "characters",
            ownerId = characterId,
            description = appearanceDescription
        )

        return updatedCharacter
    }

    suspend fun getAccountProfileImagePath(
        accountId: String
    ): String? {
        val account = database.accountDao().getById(accountId)
            ?: return null

        val mediaId = account.profileMediaId ?: return null
        val media = database.mediaReferenceDao().getById(mediaId)
            ?: return null

        return withContext(Dispatchers.IO) {
            existingLocalPath(media.localUri)
        }
    }

    suspend fun getCharacterProfileImagePath(
        characterId: String
    ): String? {
        val character = database.characterDao().getById(characterId)
            ?: return null

        val mediaId = character.profileMediaId ?: return null
        val media = database.mediaReferenceDao().getById(mediaId)
            ?: return null

        return withContext(Dispatchers.IO) {
            existingLocalPath(media.localUri)
        }
    }

    suspend fun getAccountAppearanceDescription(
        accountId: String
    ): String {
        return readAppearanceDescription("accounts", accountId)
    }

    suspend fun getCharacterAppearanceDescription(
        characterId: String
    ): String {
        return readAppearanceDescription("characters", characterId)
    }

    private fun copyProfileImage(
        uri: Uri,
        ownerAccountId: String?,
        ownerCharacterId: String?
    ): MediaReferenceEntity {
        val mimeType = appContext.contentResolver.getType(uri)
            ?: "image/jpeg"

        require(mimeType.startsWith("image/")) {
            "Please choose an image file."
        }

        if (!profileDirectory.exists()) {
            check(profileDirectory.mkdirs()) {
                "SocialSim could not create its profile-picture folder."
            }
        }

        val id = UUID.randomUUID().toString()
        val destination = File(profileDirectory, "$id.profile")
        val temporary = File(profileDirectory, "$id.profile.tmp")

        try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException(
                    "SocialSim could not read the selected picture."
                )

            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var totalBytes = 0L

                    while (true) {
                        val count = source.read(buffer)
                        if (count == -1) break

                        totalBytes += count

                        require(totalBytes <= MAX_PROFILE_IMAGE_BYTES) {
                            "Profile pictures must be 20 MB or smaller."
                        }

                        output.write(buffer, 0, count)
                    }

                    output.flush()
                }
            }

            check(temporary.exists() && temporary.length() > 0L) {
                "The selected picture is empty or could not be copied."
            }

            check(temporary.renameTo(destination)) {
                "SocialSim could not save the selected profile picture."
            }

            return MediaReferenceEntity(
                id = id,
                ownerAccountId = ownerAccountId,
                ownerCharacterId = ownerCharacterId,
                localUri = destination.absolutePath,
                mimeType = mimeType,
                mediaType = "PROFILE_IMAGE",
                fileSizeBytes = destination.length()
            )
        } catch (exception: Exception) {
            temporary.delete()
            destination.delete()
            throw exception
        }
    }

    private fun existingLocalPath(
        storedLocation: String
    ): String? {
        return try {
            val file = File(storedLocation)
            if (file.isFile && file.exists()) {
                file.absolutePath
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun writeAppearanceDescription(
        collection: String,
        ownerId: String,
        description: String
    ) {
        require(collection == "accounts" || collection == "characters")

        withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                val parent = appearanceFile.parentFile
                    ?: throw IllegalStateException(
                        "The appearance-description folder is unavailable."
                    )

                if (!parent.exists()) {
                    check(parent.mkdirs()) {
                        "SocialSim could not create the appearance-description folder."
                    }
                }

                val root = if (appearanceFile.exists()) {
                    try {
                        JSONObject(appearanceFile.readText(Charsets.UTF_8))
                    } catch (exception: Exception) {
                        throw IllegalStateException(
                            "The saved appearance-description file could not be read safely.",
                            exception
                        )
                    }
                } else {
                    JSONObject()
                }

                val entries = root.optJSONObject(collection) ?: JSONObject()

                if (description.trim().isBlank()) {
                    entries.remove(ownerId)
                } else {
                    entries.put(
                        ownerId,
                        JSONObject()
                            .put("description", description.trim())
                            .put("updatedAt", System.currentTimeMillis())
                    )
                }

                root.put(collection, entries)

                val temporary = File(
                    parent,
                    "${appearanceFile.name}.tmp"
                )

                FileOutputStream(temporary).use { output ->
                    output.write(
                        root.toString(2).toByteArray(Charsets.UTF_8)
                    )
                    output.flush()
                }

                val backup = File(
                    parent,
                    "${appearanceFile.name}.previous"
                )

                if (backup.exists()) {
                    check(backup.delete()) {
                        "SocialSim could not prepare the appearance-description update."
                    }
                }

                if (appearanceFile.exists()) {
                    check(appearanceFile.renameTo(backup)) {
                        temporary.delete()
                        "SocialSim could not preserve the previous appearance descriptions."
                    }
                }

                if (!temporary.renameTo(appearanceFile)) {
                    if (backup.exists()) {
                        backup.renameTo(appearanceFile)
                    }
                    temporary.delete()
                    throw IllegalStateException(
                        "SocialSim could not save the appearance description."
                    )
                }

                backup.delete()
            }
        }
    }

    private suspend fun readAppearanceDescription(
        collection: String,
        ownerId: String
    ): String {
        return withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                if (!appearanceFile.exists()) {
                    return@synchronized ""
                }

                try {
                    val root = JSONObject(
                        appearanceFile.readText(Charsets.UTF_8)
                    )

                    root.optJSONObject(collection)
                        ?.optJSONObject(ownerId)
                        ?.optString("description")
                        .orEmpty()
                } catch (_: Exception) {
                    ""
                }
            }
        }
    }
}
