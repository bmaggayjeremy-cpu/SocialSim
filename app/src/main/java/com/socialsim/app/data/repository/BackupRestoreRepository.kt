package com.socialsim.app.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupRestoreResult(
    val message: String,
    val fileName: String = ""
)

class BackupRestoreRepository(
    context: Context,
    private val database: AppDatabase
) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    companion object {
        private const val FORMAT_VERSION = 1
        private const val DATABASE_VERSION = 4

        private const val DATABASE_ENTRY =
            "database/socialsim_database"

        private const val MEDIA_PREFIX =
            "media/roleplay_images/"

        private const val MANIFEST_ENTRY =
            "backup_manifest.json"

        private const val MAX_ARCHIVE_BYTES =
            4L * 1024L * 1024L * 1024L

        private val TABLES_TO_CLEAR = listOf(
            "post_likes",
            "poll_votes",
            "poll_options",
            "polls",
            "direct_messages",
            "conversation_participants",
            "stories",
            "posts",
            "account_follows",
            "character_account_links",
            "character_snapshots",
            "memories",
            "relationships",
            "media_references",
            "activity_logs",
            "conversations",
            "characters",
            "accounts"
        )

        private val TABLES_TO_RESTORE = listOf(
            "accounts",
            "characters",
            "character_snapshots",
            "memories",
            "relationships",
            "conversations",
            "posts",
            "post_likes",
            "account_follows",
            "polls",
            "poll_options",
            "poll_votes",
            "conversation_participants",
            "direct_messages",
            "stories",
            "media_references",
            "activity_logs",
            "character_account_links"
        )
    }

    /**
     * Exports a complete database snapshot and local roleplay media.
     *
     * The supplied URI is the directory selected through the Android
     * Storage Access Framework. The backup folder is created inside it.
     *
     * Large GGUF model files are deliberately not included.
     */
    suspend fun createBackup(
        selectedParentFolder: Uri
    ): BackupRestoreResult = withContext(Dispatchers.IO) {

        val temporaryDirectory = File(
            appContext.cacheDir,
            "socialsim_backup_work"
        )

        if (temporaryDirectory.exists()) {
            temporaryDirectory.deleteRecursively()
        }

        check(temporaryDirectory.mkdirs()) {
            "Could not create the temporary backup folder."
        }

        val databaseSnapshot = File(
            temporaryDirectory,
            "socialsim_database"
        )

        val archiveFile = File(
            temporaryDirectory,
            "socialsim_backup.zip"
        )

        try {
            createDatabaseSnapshot(databaseSnapshot)

            val filesToArchive = mutableListOf<Pair<String, File>>()
            filesToArchive += DATABASE_ENTRY to databaseSnapshot

            val mediaDirectory = File(
                appContext.filesDir,
                "roleplay_images"
            )

            if (mediaDirectory.exists()) {
                mediaDirectory.walkTopDown()
                    .filter { it.isFile }
                    .filter { !it.name.endsWith(".gguf", true) }
                    .forEach { file ->
                        val relativePath = file.relativeTo(mediaDirectory)
                            .invariantSeparatorsPath

                        filesToArchive +=
                            (MEDIA_PREFIX + relativePath) to file
                    }
            }

            val manifest = buildManifest(filesToArchive)

            ZipOutputStream(
                FileOutputStream(archiveFile)
            ).use { zip ->

                filesToArchive.forEach { (entryName, file) ->
                    zip.putNextEntry(ZipEntry(entryName))

                    FileInputStream(file).use { input ->
                        input.copyTo(zip)
                    }

                    zip.closeEntry()
                }

                zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val backupFolder = findOrCreateBackupFolder(
                selectedParentFolder
            )

            val timestamp = SimpleDateFormat(
                "yyyyMMdd_HHmmss",
                Locale.US
            ).format(Date())

            val backupName =
                "SocialSim_$timestamp.zip"

            val backupUri = DocumentsContract.createDocument(
                resolver,
                backupFolder,
                "application/zip",
                backupName
            ) ?: throw IllegalStateException(
                "Android could not create the backup file."
            )

            resolver.openOutputStream(backupUri, "w").use { output ->
                checkNotNull(output) {
                    "Could not open the backup destination."
                }

                FileInputStream(archiveFile).use { input ->
                    input.copyTo(output)
                }
            }

            BackupRestoreResult(
                message = "Backup created successfully. Your database and local roleplay media were included. GGUF model files were kept separate.",
                fileName = backupName
            )

        } finally {
            temporaryDirectory.deleteRecursively()
        }
    }

    /**
     * Restores a previously exported SocialSim archive.
     *
     * This is a full replacement of SocialSim's saved data, not an
     * append operation. Restoring the same archive again therefore
     * does not create duplicate characters, messages, or relationships.
     *
     * The caller must show an overwrite confirmation before invoking
     * this method.
     */
    suspend fun restoreBackup(
        backupUri: Uri
    ): BackupRestoreResult = withContext(Dispatchers.IO) {

        val temporaryDirectory = File(
            appContext.cacheDir,
            "socialsim_restore_work"
        )

        if (temporaryDirectory.exists()) {
            temporaryDirectory.deleteRecursively()
        }

        check(temporaryDirectory.mkdirs()) {
            "Could not create the temporary restore folder."
        }

        val archiveFile = File(
            temporaryDirectory,
            "incoming_backup.zip"
        )

        val extractedDatabase = File(
            temporaryDirectory,
            "socialsim_database"
        )

        val extractedMedia = File(
            temporaryDirectory,
            "roleplay_images"
        )

        val installedMedia = File(
            appContext.filesDir,
            "roleplay_images"
        )

        val oldMedia = File(
            appContext.filesDir,
            "roleplay_images_before_restore"
        )

        try {
            resolver.openInputStream(backupUri).use { input ->
                checkNotNull(input) {
                    "Could not read the selected backup."
                }

                FileOutputStream(archiveFile).use { output ->
                    input.copyTo(output)
                }
            }

            check(archiveFile.length() in 1..MAX_ARCHIVE_BYTES) {
                "The selected backup is empty or too large."
            }

            val extractedEntries = extractAndValidateArchive(
                archiveFile,
                temporaryDirectory
            )

            val manifest = extractedEntries.manifest

            validateManifest(
                manifest,
                extractedEntries.files
            )

            check(extractedDatabase.exists()) {
                "The backup does not contain the SocialSim database."
            }

            validateDatabase(extractedDatabase)

            if (extractedMedia.exists()) {
                check(extractedMedia.isDirectory) {
                    "The media section of this backup is invalid."
                }
            }

            // Keep the current media folder available for rollback.
            if (oldMedia.exists()) {
                oldMedia.deleteRecursively()
            }

            if (installedMedia.exists()) {
                check(installedMedia.renameTo(oldMedia)) {
                    "Could not preserve the current media folder."
                }
            }

            if (extractedMedia.exists()) {
                check(extractedMedia.renameTo(installedMedia)) {
                    if (oldMedia.exists()) {
                        oldMedia.renameTo(installedMedia)
                    }

                    "Could not install the restored media folder."
                }
            }

            try {
                restoreDatabaseContents(extractedDatabase)

                oldMedia.deleteRecursively()

            } catch (exception: Exception) {
                installedMedia.deleteRecursively()

                if (oldMedia.exists()) {
                    oldMedia.renameTo(installedMedia)
                }

                throw exception
            }

            BackupRestoreResult(
                message = "Restore completed. SocialSim's saved database and local roleplay media have been replaced by the selected backup.",
                fileName = queryDisplayName(backupUri)
            )

        } finally {
            temporaryDirectory.deleteRecursively()
        }
    }

    private fun createDatabaseSnapshot(
        destination: File
    ) {
        if (destination.exists()) {
            destination.delete()
        }

        val escapedPath = destination.absolutePath
            .replace("'", "''")

        // VACUUM INTO creates a consistent standalone SQLite snapshot,
        // including committed data that may otherwise be in the WAL.
        database.openHelper.writableDatabase.execSQL(
            "VACUUM INTO '$escapedPath'"
        )

        check(destination.exists() && destination.length() > 0L) {
            "SocialSim could not create a valid database snapshot."
        }
    }

    private fun buildManifest(
        files: List<Pair<String, File>>
    ): JSONObject {
        val fileArray = JSONArray()

        files.forEach { (entryName, file) ->
            fileArray.put(
                JSONObject()
                    .put("path", entryName)
                    .put("sizeBytes", file.length())
                    .put("sha256", sha256(file))
            )
        }

        val versionName = try {
            appContext.packageManager
                .getPackageInfo(appContext.packageName, 0)
                .versionName ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }

        return JSONObject()
            .put("formatVersion", FORMAT_VERSION)
            .put("databaseVersion", DATABASE_VERSION)
            .put("appVersion", versionName)
            .put("createdAt", System.currentTimeMillis())
            .put("files", fileArray)
    }

    private data class ExtractedArchive(
        val manifest: JSONObject,
        val files: Map<String, File>
    )

    private fun extractAndValidateArchive(
        archive: File,
        destination: File
    ): ExtractedArchive {
        val extractedFiles = linkedMapOf<String, File>()
        var manifest: JSONObject? = null
        var totalBytes = 0L

        ZipInputStream(FileInputStream(archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break

                val name = entry.name

                check(
                    name.isNotBlank() &&
                        !name.startsWith("/") &&
                        !name.contains("\\") &&
                        !name.split("/").contains("..")
                ) {
                    "The backup contains an unsafe file path."
                }

                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }

                check(!name.endsWith(".gguf", true)) {
                    "GGUF model files are not allowed in SocialSim backups."
                }

                check(
                    name == MANIFEST_ENTRY ||
                        name == DATABASE_ENTRY ||
                        name.startsWith(MEDIA_PREFIX)
                ) {
                    "The backup contains an unexpected file."
                }

                check(!extractedFiles.containsKey(name)) {
                    "The backup contains duplicate file entries."
                }

                if (name == MANIFEST_ENTRY) {
                    val bytes = zip.readBytes()

                    totalBytes += bytes.size

                    check(totalBytes <= MAX_ARCHIVE_BYTES) {
                        "The backup exceeds the allowed size."
                    }

                    manifest = JSONObject(
                        String(bytes, Charsets.UTF_8)
                    )
                } else {
                    val outputFile = File(
                        destination,
                        name
                    )

                    val canonicalDestination =
                        destination.canonicalPath + File.separator

                    check(
                        outputFile.canonicalPath.startsWith(
                            canonicalDestination
                        )
                    ) {
                        "The backup contains an invalid file location."
                    }

                    outputFile.parentFile?.mkdirs()

                    FileOutputStream(outputFile).use { output ->
                        val buffer = ByteArray(16 * 1024)

                        while (true) {
                            val count = zip.read(buffer)

                            if (count == -1) break

                            totalBytes += count

                            check(totalBytes <= MAX_ARCHIVE_BYTES) {
                                "The backup exceeds the allowed size."
                            }

                            output.write(buffer, 0, count)
                        }
                    }

                    extractedFiles[name] = outputFile
                }

                zip.closeEntry()
            }
        }

        return ExtractedArchive(
            manifest = manifest
                ?: throw IllegalArgumentException(
                    "This file is not a valid SocialSim backup."
                ),
            files = extractedFiles
        )
    }

    private fun validateManifest(
        manifest: JSONObject,
        extractedFiles: Map<String, File>
    ) {
        require(
            manifest.optInt("formatVersion", -1) == FORMAT_VERSION
        ) {
            "This backup format is not supported."
        }

        require(
            manifest.optInt("databaseVersion", -1) == DATABASE_VERSION
        ) {
            "This backup uses a different database version. It cannot be restored by this build."
        }

        val entries = manifest.optJSONArray("files")
            ?: throw IllegalArgumentException(
                "The backup manifest is missing its file list."
            )

        val declaredPaths = mutableSetOf<String>()

        for (index in 0 until entries.length()) {
            val item = entries.getJSONObject(index)

            val path = item.getString("path")
            val expectedSize = item.getLong("sizeBytes")
            val expectedHash = item.getString("sha256")

            require(declaredPaths.add(path)) {
                "The backup manifest contains duplicate paths."
            }

            val file = extractedFiles[path]
                ?: throw IllegalArgumentException(
                    "A required backup file is missing: $path"
                )

            require(file.length() == expectedSize) {
                "A backup file has an unexpected size: $path"
            }

            require(
                sha256(file).equals(
                    expectedHash,
                    ignoreCase = true
                )
            ) {
                "Backup integrity check failed for: $path"
            }
        }

        require(declaredPaths == extractedFiles.keys) {
            "The backup contains files that are not listed in its manifest."
        }

        require(extractedFiles.containsKey(DATABASE_ENTRY)) {
            "The backup database is missing."
        }
    }

    private fun validateDatabase(
        file: File
    ) {
        val sqlite = SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )

        try {
            sqlite.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                check(cursor.moveToFirst()) {
                    "The backup database could not be checked."
                }

                check(cursor.getString(0).equals("ok", true)) {
                    "The backup database failed its integrity check."
                }
            }

            check(sqlite.version == DATABASE_VERSION) {
                "The backup database version is not supported."
            }

            sqlite.rawQuery(
                "PRAGMA foreign_key_check",
                null
            ).use { cursor ->
                check(!cursor.moveToFirst()) {
                    "The backup database contains invalid linked records."
                }
            }
        } finally {
            sqlite.close()
        }
    }

    private suspend fun restoreDatabaseContents(
        backupDatabase: File
    ) {
        val supportDatabase =
            database.openHelper.writableDatabase

        val escapedPath = backupDatabase.absolutePath
            .replace("'", "''")

        supportDatabase.execSQL(
            "ATTACH DATABASE '$escapedPath' AS socialsim_restore"
        )

        try {
            // Remove the character auto-link trigger while restoring.
            // Otherwise it could generate extra AI accounts as character
            // rows are inserted from the backup.
            supportDatabase.execSQL(
                """
                DROP TRIGGER IF EXISTS
                social_sim_character_ai_account_after_insert
                """.trimIndent()
            )

            try {
                database.withTransaction {
                    supportDatabase.execSQL(
                        "PRAGMA defer_foreign_keys = ON"
                    )

                    TABLES_TO_CLEAR.forEach { table ->
                        supportDatabase.execSQL(
                            "DELETE FROM $table"
                        )
                    }

                    TABLES_TO_RESTORE.forEach { table ->
                        supportDatabase.execSQL(
                            """
                            INSERT INTO $table
                            SELECT * FROM socialsim_restore.$table
                            """.trimIndent()
                        )
                    }

                    supportDatabase.query(
                        "PRAGMA foreign_key_check"
                    ).use { cursor ->
                        check(!cursor.moveToFirst()) {
                            "The restored records contain invalid relationships."
                        }
                    }
                }
            } finally {
                recreateCharacterLinkTrigger(supportDatabase)
            }
        } finally {
            supportDatabase.execSQL(
                "DETACH DATABASE socialsim_restore"
            )
        }
    }

    private fun recreateCharacterLinkTrigger(
        db: androidx.sqlite.db.SupportSQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS
            social_sim_character_ai_account_after_insert
            AFTER INSERT ON characters
            BEGIN

                INSERT OR IGNORE INTO accounts (
                    id,
                    username,
                    displayName,
                    bio,
                    accountType,
                    profileMediaId,
                    isMain,
                    isActive,
                    createdAt,
                    updatedAt
                )
                SELECT
                    'ai_' || NEW.id,
                    'ai_' || NEW.username || '_' || substr(NEW.id, 1, 6),
                    NEW.displayName,
                    NEW.bio,
                    'AI',
                    NULL,
                    0,
                    1,
                    NEW.createdAt,
                    NEW.updatedAt
                WHERE NOT EXISTS (
                    SELECT 1
                    FROM accounts a
                    WHERE UPPER(a.accountType) = 'AI'
                    AND a.username = NEW.username
                )
                AND NOT EXISTS (
                    SELECT 1
                    FROM accounts a
                    WHERE a.id = 'ai_' || NEW.id
                );

                INSERT OR IGNORE INTO character_account_links (
                    characterId,
                    accountId,
                    createdAt
                )
                SELECT
                    NEW.id,
                    COALESCE(
                        (
                            SELECT a.id
                            FROM accounts a
                            WHERE UPPER(a.accountType) = 'AI'
                            AND a.username = NEW.username
                            LIMIT 1
                        ),
                        'ai_' || NEW.id
                    ),
                    NEW.createdAt;

            END
            """.trimIndent()
        )
    }

    private fun findOrCreateBackupFolder(
        selectedParent: Uri
    ): Uri {
        val flags =
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        try {
            resolver.takePersistableUriPermission(
                selectedParent,
                flags
            )
        } catch (_: SecurityException) {
            // Some document providers do not offer persistable grants.
        }

        val treeDocumentId =
            DocumentsContract.getTreeDocumentId(selectedParent)

        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(
                selectedParent,
                treeDocumentId
            )

        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null,
            null,
            null
        )?.use { cursor ->
            val nameColumn = cursor.getColumnIndex(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            )

            val idColumn = cursor.getColumnIndex(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID
            )

            val mimeColumn = cursor.getColumnIndex(
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )

            while (cursor.moveToNext()) {
                val name = cursor.getString(nameColumn)
                val mime = cursor.getString(mimeColumn)

                if (
                    name == "SocialSimBackups" &&
                    mime == DocumentsContract.Document.MIME_TYPE_DIR
                ) {
                    val id = cursor.getString(idColumn)

                    return DocumentsContract.buildDocumentUriUsingTree(
                        selectedParent,
                        id
                    )
                }
            }
        }

        return DocumentsContract.createDocument(
            resolver,
            DocumentsContract.buildDocumentUriUsingTree(
                selectedParent,
                treeDocumentId
            ),
            DocumentsContract.Document.MIME_TYPE_DIR,
            "SocialSimBackups"
        ) ?: throw IllegalStateException(
            "Could not create Documents/SocialSimBackups."
        )
    }

    private fun queryDisplayName(uri: Uri): String {
        return try {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0) ?: "SocialSim backup"
                } else {
                    "SocialSim backup"
                }
            } ?: "SocialSim backup"
        } catch (_: Exception) {
            "SocialSim backup"
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")

        FileInputStream(file).use { input ->
            val buffer = ByteArray(16 * 1024)

            while (true) {
                val count = input.read(buffer)

                if (count == -1) break

                digest.update(buffer, 0, count)
            }
        }

        return digest.digest().joinToString("") {
            "%02x".format(it)
        }
    }
}
