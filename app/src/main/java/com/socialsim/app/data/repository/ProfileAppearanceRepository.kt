package com.socialsim.app.data.repository

import android.content.Context
import android.graphics.Bitmap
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

data class ProfileBanner(
    val localPath: String,
    val mimeType: String,
    val updatedAt: Long = 0L
)

class ProfileAppearanceRepository(
    context: Context,
    private val database: AppDatabase
) {
    private val appContext = context.applicationContext

    private val profileDirectory = File(
        appContext.filesDir,
        "roleplay_images/profile_pictures"
    )

    private val bannerDirectory = File(
        appContext.filesDir,
        "roleplay_images/profile_banners"
    )

    private val appearanceFile = File(
        appContext.filesDir,
        "roleplay_images/profile_appearance.json"
    )

    companion object {
        private const val MAX_PROFILE_IMAGE_BYTES = 20L * 1024L * 1024L
        private const val MAX_BANNER_BYTES = 20L * 1024L * 1024L
        private val fileLock = Any()
    }

    // -----------------------------------------------------
    // EXISTING PROFILE PHOTO AND DESCRIPTION SUPPORT
    // -----------------------------------------------------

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
                copyProfileImage(uri, accountId, null)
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
                copyProfileImage(uri, link.accountId, characterId)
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

    /**
     * Persists a Local Dream-generated character avatar in the same
     * private media store used by manually selected profile pictures.
     */
    suspend fun saveGeneratedCharacterAvatar(
        characterId: String,
        bitmap: Bitmap
    ): CharacterEntity {
        val character = database.characterDao().getById(characterId)
            ?: throw IllegalArgumentException("The character could not be found.")
        val link = database.characterAccountLinkDao().getByCharacterId(characterId)
            ?: throw IllegalStateException("The character has no linked AI account.")
        val media = withContext(Dispatchers.IO) {
            if (!profileDirectory.exists()) {
                check(profileDirectory.mkdirs()) {
                    "SocialSim could not create its profile-picture folder."
                }
            }
            val id = UUID.randomUUID().toString()
            val file = File(profileDirectory, "$id.generated.jpg")
            val saved = FileOutputStream(file).use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)
            }
            check(saved && file.length() > 0L) {
                "SocialSim could not save the generated profile picture."
            }
            MediaReferenceEntity(
                id = id,
                ownerAccountId = link.accountId,
                ownerCharacterId = characterId,
                localUri = file.absolutePath,
                mimeType = "image/jpeg",
                mediaType = "PROFILE_IMAGE",
                fileSizeBytes = file.length()
            )
        }

        try {
            return database.withTransaction {
                val latest = database.characterDao().getById(characterId)
                    ?: throw IllegalArgumentException("The character could not be found.")
                val existingPath = latest.profileMediaId
                    ?.let { database.mediaReferenceDao().getById(it)?.localUri }
                if (!existingPath.isNullOrBlank() && File(existingPath).isFile) {
                    File(media.localUri).delete()
                    return@withTransaction latest
                }
                val account = database.accountDao().getById(link.accountId)
                    ?: throw IllegalStateException("The linked AI account could not be found.")
                database.mediaReferenceDao().insert(media)
                val updated = latest.copy(
                    profileMediaId = media.id,
                    updatedAt = System.currentTimeMillis()
                )
                database.characterDao().update(updated)
                database.accountDao().update(
                    account.copy(
                        profileMediaId = media.id,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                updated
            }
        } catch (exception: Exception) {
            File(media.localUri).delete()
            throw exception
        }
    }

    /**
     * Saves a generated character banner in private app storage.
     * Banner metadata remains in the existing JSON appearance file.
     */
    suspend fun saveGeneratedCharacterBanner(
        characterId: String,
        bitmap: Bitmap
    ): ProfileBanner {
        database.characterDao().getById(characterId)
            ?: throw IllegalArgumentException("The character could not be found.")
        getCharacterBanner(characterId)?.let { return it }

        val banner = withContext(Dispatchers.IO) {
            if (!bannerDirectory.exists()) {
                check(bannerDirectory.mkdirs()) {
                    "SocialSim could not create its private banner folder."
                }
            }
            val id = UUID.randomUUID().toString()
            val file = File(bannerDirectory, "$id.generated.jpg")
            val saved = FileOutputStream(file).use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)
            }
            check(saved && file.length() > 0L) {
                "SocialSim could not save the generated profile banner."
            }
            ProfileBanner(file.absolutePath, "image/jpeg", System.currentTimeMillis())
        }

        try {
            writeAppearanceEntry("characters", characterId) { entry ->
                if (entry.optString("bannerPath").isBlank()) {
                    entry.put("bannerPath", banner.localPath)
                    entry.put("bannerMimeType", banner.mimeType)
                    entry.put("bannerUpdatedAt", banner.updatedAt)
                }
            }
            database.characterDao().getById(characterId)?.let { character ->
                database.characterDao().update(
                    character.copy(updatedAt = System.currentTimeMillis())
                )
            }
            return getCharacterBanner(characterId) ?: banner
        } catch (exception: Exception) {
            File(banner.localPath).delete()
            throw exception
        }
    }

    suspend fun getAccountProfileImagePath(accountId: String): String? {
        val account = database.accountDao().getById(accountId)
            ?: return null

        val mediaId = account.profileMediaId ?: return null
        val media = database.mediaReferenceDao().getById(mediaId)
            ?: return null

        return withContext(Dispatchers.IO) {
            existingLocalPath(media.localUri)
        }
    }

    suspend fun getCharacterProfileImagePath(characterId: String): String? {
        val character = database.characterDao().getById(characterId)
            ?: return null

        val mediaId = character.profileMediaId ?: return null
        val media = database.mediaReferenceDao().getById(mediaId)
            ?: return null

        return withContext(Dispatchers.IO) {
            existingLocalPath(media.localUri)
        }
    }

    suspend fun getAccountAppearanceDescription(accountId: String): String {
        return readAppearanceDescription("accounts", accountId)
    }

    suspend fun getCharacterAppearanceDescription(characterId: String): String {
        return readAppearanceDescription("characters", characterId)
    }

    // -----------------------------------------------------
    // PRIVATE LOCAL PROFILE BANNERS
    // -----------------------------------------------------

    /**
     * Saves a custom image or GIF banner for a human account.
     *
     * Banner bytes are copied into private app storage. The JSON
     * appearance file stores only the private local path and MIME
     * type. No Room entity, DAO, or migration is changed.
     */
    suspend fun saveAccountBanner(
        accountId: String,
        bannerUri: Uri
    ): ProfileBanner {
        val account = database.accountDao().getById(accountId)
            ?: throw IllegalArgumentException("The account could not be found.")

        require(
            account.accountType.equals("MAIN", true) ||
                account.accountType.equals("ALT", true)
        ) {
            "Only Main and Alt profiles can use a custom banner."
        }

        val savedBanner = withContext(Dispatchers.IO) {
            copyBanner(bannerUri)
        }

        try {
            writeAppearanceEntry("accounts", accountId) { entry ->
                entry.put("bannerPath", savedBanner.localPath)
                entry.put("bannerMimeType", savedBanner.mimeType)
                entry.put("bannerUpdatedAt", savedBanner.updatedAt)
            }
        } catch (exception: Exception) {
            File(savedBanner.localPath).delete()
            throw exception
        }

        return savedBanner
    }

    /**
     * Returns a saved human-account banner only when its private
     * local file still exists.
     */
    suspend fun getAccountBanner(accountId: String): ProfileBanner? {
        return readBanner("accounts", accountId)
    }

    /**
     * AI character banners are generated decoratively by the UI.
     * This method remains available for reading any future locally
     * saved character banner without changing the database schema.
     */
    suspend fun getCharacterBanner(characterId: String): ProfileBanner? {
        return readBanner("characters", characterId)
    }

    /**
     * Removes a human profile's custom banner while leaving its
     * profile photo and appearance description untouched.
     */
    suspend fun removeAccountBanner(accountId: String) {
        val oldBanner = readBanner("accounts", accountId)

        writeAppearanceEntry("accounts", accountId) { entry ->
            entry.remove("bannerPath")
            entry.remove("bannerMimeType")
            entry.remove("bannerUpdatedAt")
        }

        oldBanner?.let {
            withContext(Dispatchers.IO) {
                File(it.localPath).delete()
            }
        }
    }

    private suspend fun copyBanner(uri: Uri): ProfileBanner {
        return withContext(Dispatchers.IO) {
            val mimeType = appContext.contentResolver.getType(uri)
                ?: "image/jpeg"

            require(mimeType.startsWith("image/")) {
                "Please choose an image or GIF for the banner."
            }

            if (!bannerDirectory.exists()) {
                check(bannerDirectory.mkdirs()) {
                    "SocialSim could not create its private banner folder."
                }
            }

            val id = UUID.randomUUID().toString()
            val extension = when (mimeType.lowercase()) {
                "image/gif" -> "gif"
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/jpeg", "image/jpg" -> "jpg"
                else -> "image"
            }

            val destination = File(bannerDirectory, "$id.$extension")
            val temporary = File(bannerDirectory, "$id.$extension.tmp")

            try {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalArgumentException(
                        "SocialSim could not read the selected banner."
                    )

                input.use { source ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var totalBytes = 0L

                        while (true) {
                            val count = source.read(buffer)
                            if (count == -1) break

                            totalBytes += count

                            require(totalBytes <= MAX_BANNER_BYTES) {
                                "Profile banners must be 20 MB or smaller."
                            }

                            output.write(buffer, 0, count)
                        }

                        output.flush()
                    }
                }

                check(temporary.exists() && temporary.length() > 0L) {
                    "The selected banner is empty or could not be copied."
                }

                check(temporary.renameTo(destination)) {
                    "SocialSim could not save the selected banner."
                }

                ProfileBanner(
                    localPath = destination.absolutePath,
                    mimeType = mimeType,
                    updatedAt = System.currentTimeMillis()
                )
            } catch (exception: Exception) {
                temporary.delete()
                destination.delete()
                throw exception
            }
        }
    }

    private suspend fun readBanner(
        collection: String,
        ownerId: String
    ): ProfileBanner? {
        require(collection == "accounts" || collection == "characters")

        return withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                try {
                    if (!appearanceFile.exists()) {
                        return@synchronized null
                    }

                    val root = JSONObject(
                        appearanceFile.readText(Charsets.UTF_8)
                    )

                    val entry = root.optJSONObject(collection)
                        ?.optJSONObject(ownerId)
                        ?: return@synchronized null

                    val path = entry.optString("bannerPath")
                        .takeIf { it.isNotBlank() }
                        ?: return@synchronized null

                    val existingPath = existingLocalPath(path)
                        ?: return@synchronized null

                    ProfileBanner(
                        localPath = existingPath,
                        mimeType = entry.optString(
                            "bannerMimeType",
                            "image/jpeg"
                        ),
                        updatedAt = entry.optLong("bannerUpdatedAt", 0L)
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    // -----------------------------------------------------
    // PRIVATE PROFILE IMAGE STORAGE
    // -----------------------------------------------------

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

    private fun existingLocalPath(storedLocation: String): String? {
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

    // -----------------------------------------------------
    // APPEARANCE JSON STORAGE
    // -----------------------------------------------------

    /**
     * Updates only the requested JSON entry fields. Existing
     * description, banner path, MIME type, and timestamps survive.
     */
    private suspend fun writeAppearanceEntry(
        collection: String,
        ownerId: String,
        update: (JSONObject) -> Unit
    ) {
        require(collection == "accounts" || collection == "characters")

        withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                val root = readAppearanceRoot()
                val entries = root.optJSONObject(collection) ?: JSONObject()
                val entry = entries.optJSONObject(ownerId) ?: JSONObject()

                update(entry)

                if (entry.length() == 0) {
                    entries.remove(ownerId)
                } else {
                    entries.put(ownerId, entry)
                }

                root.put(collection, entries)
                writeAppearanceRoot(root)
            }
        }
    }

    private suspend fun writeAppearanceDescription(
        collection: String,
        ownerId: String,
        description: String
    ) {
        require(collection == "accounts" || collection == "characters")

        writeAppearanceEntry(collection, ownerId) { entry ->
            if (description.trim().isBlank()) {
                entry.remove("description")
                entry.remove("descriptionUpdatedAt")
            } else {
                entry.put("description", description.trim())
                entry.put(
                    "descriptionUpdatedAt",
                    System.currentTimeMillis()
                )
            }
        }
    }

    private suspend fun readAppearanceDescription(
        collection: String,
        ownerId: String
    ): String {
        return withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                try {
                    if (!appearanceFile.exists()) {
                        return@synchronized ""
                    }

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

    private fun readAppearanceRoot(): JSONObject {
        val parent = appearanceFile.parentFile
            ?: throw IllegalStateException(
                "The profile appearance folder is unavailable."
            )

        if (!parent.exists()) {
            check(parent.mkdirs()) {
                "SocialSim could not create its appearance folder."
            }
        }

        if (!appearanceFile.exists()) {
            return JSONObject()
        }

        return try {
            JSONObject(appearanceFile.readText(Charsets.UTF_8))
        } catch (exception: Exception) {
            throw IllegalStateException(
                "The saved profile appearance file could not be read safely.",
                exception
            )
        }
    }

    private fun writeAppearanceRoot(root: JSONObject) {
        val parent = appearanceFile.parentFile
            ?: throw IllegalStateException(
                "The profile appearance folder is unavailable."
            )

        val temporary = File(parent, "${appearanceFile.name}.tmp")
        val backup = File(parent, "${appearanceFile.name}.previous")

        FileOutputStream(temporary).use { output ->
            output.write(root.toString(2).toByteArray(Charsets.UTF_8))
            output.flush()
        }

        if (backup.exists()) {
            check(backup.delete()) {
                "SocialSim could not prepare the appearance update."
            }
        }

        if (appearanceFile.exists()) {
            check(appearanceFile.renameTo(backup)) {
                temporary.delete()
                "SocialSim could not preserve the previous appearance file."
            }
        }

        if (!temporary.renameTo(appearanceFile)) {
            if (backup.exists()) {
                backup.renameTo(appearanceFile)
            }

            temporary.delete()

            throw IllegalStateException(
                "SocialSim could not save the profile appearance."
            )
        }

        backup.delete()
    }
}
