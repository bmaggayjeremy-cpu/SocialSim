package com.socialsim.app.data.repository

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.socialsim.app.ai.model.ModelAssignment
import com.socialsim.app.ai.model.ModelRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.HashSet

data class ModelStorageUsage(
    val roleName: String,
    val assignedFileName: String?,
    val assignedSourceBytes: Long,
    val localCopyBytes: Long,
    val localGgufFileCount: Int
)

data class StorageOverview(
    val modelBytes: Long,
    val modelGgufFileCount: Int,
    val modelAssignments: List<ModelStorageUsage>,
    val roleplayImageBytes: Long,
    val roleplayImageCount: Int,
    val databaseBytes: Long,
    val cacheBytes: Long,
    val otherPrivateFilesBytes: Long,
    val totalPrivateBytes: Long,
    val backupFolderFound: Boolean,
    val backupBytes: Long,
    val backupFileCount: Int
)

class StorageUsageRepository(context: Context) {

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    suspend fun scan(
        assignments: Map<ModelRole, ModelAssignment>,
        backupTreeUri: Uri?
    ): StorageOverview = withContext(Dispatchers.IO) {

        val modelsDirectory = File(
            appContext.filesDir,
            "models"
        )

        val imagesDirectory = File(
            appContext.filesDir,
            "roleplay_images"
        )

        val modelBytes = directorySize(modelsDirectory)

        val modelFiles = modelsDirectory
            .walkTopDown()
            .filter { it.isFile && it.extension.equals("gguf", true) }
            .toList()

        val imageFiles = imagesDirectory
            .walkTopDown()
            .filter { it.isFile }
            .toList()

        val imageBytes = imageFiles.sumOf { it.length() }

        val modelUsage = ModelRole.entries
            .filter { it.usesGguf }
            .map { role ->

                val assignment = assignments[role]
                val roleDirectory = File(
                    modelsDirectory,
                    role.name
                )

                val localModel = File(
                    roleDirectory,
                    "model.gguf"
                )

                ModelStorageUsage(
                    roleName = role.name,
                    assignedFileName = assignment?.displayName,
                    assignedSourceBytes = assignment?.fileSizeBytes ?: 0L,
                    localCopyBytes = if (localModel.isFile) {
                        localModel.length()
                    } else {
                        0L
                    },
                    localGgufFileCount = if (
                        localModel.isFile &&
                        localModel.extension.equals("gguf", true)
                    ) {
                        1
                    } else {
                        0
                    }
                )
            }

        val databaseFile = appContext.getDatabasePath(
            "socialsim_database"
        )

        val databaseBytes =
            fileSize(databaseFile) +
                fileSize(File(databaseFile.absolutePath + "-wal")) +
                fileSize(File(databaseFile.absolutePath + "-shm"))

        val cacheBytes = directorySize(appContext.cacheDir)

        val filesDirectoryBytes = directorySize(appContext.filesDir)

        val otherPrivateBytes = (
            filesDirectoryBytes - modelBytes - imageBytes
        ).coerceAtLeast(0L)

        val backupUsage = if (backupTreeUri != null) {
            scanBackupFolder(backupTreeUri)
        } else {
            BackupFolderUsage(
                folderFound = false,
                bytes = 0L,
                fileCount = 0
            )
        }

        StorageOverview(
            modelBytes = modelBytes,
            modelGgufFileCount = modelFiles.size,
            modelAssignments = modelUsage,
            roleplayImageBytes = imageBytes,
            roleplayImageCount = imageFiles.size,
            databaseBytes = databaseBytes,
            cacheBytes = cacheBytes,
            otherPrivateFilesBytes = otherPrivateBytes,
            totalPrivateBytes =
                filesDirectoryBytes + cacheBytes + databaseBytes,
            backupFolderFound = backupUsage.folderFound,
            backupBytes = backupUsage.bytes,
            backupFileCount = backupUsage.fileCount
        )
    }

    suspend fun clearTemporaryCache(): Long =
        withContext(Dispatchers.IO) {

            val cacheDirectory = appContext.cacheDir
            val previousSize = directorySize(cacheDirectory)

            val children = cacheDirectory.listFiles()
                ?: return@withContext 0L

            children.forEach { child ->
                if (child.exists() && !child.deleteRecursively()) {
                    throw IllegalStateException(
                        "Android could not clear a temporary cache item: ${child.name}"
                    )
                }
            }

            previousSize
        }

    private data class BackupFolderUsage(
        val folderFound: Boolean,
        val bytes: Long,
        val fileCount: Int
    )

    private data class DocumentNode(
        val documentId: String,
        val displayName: String,
        val mimeType: String,
        val size: Long
    )

    private fun scanBackupFolder(
        treeUri: Uri
    ): BackupFolderUsage {

        return try {
            val rootDocumentId =
                DocumentsContract.getTreeDocumentId(treeUri)

            val backupFolder = queryChildren(
                treeUri,
                rootDocumentId
            ).firstOrNull {
                it.mimeType == DocumentsContract.Document.MIME_TYPE_DIR &&
                    it.displayName.equals(
                        "SocialSimBackups",
                        ignoreCase = true
                    )
            } ?: return BackupFolderUsage(
                folderFound = false,
                bytes = 0L,
                fileCount = 0
            )

            val visited = HashSet<String>()

            val result = scanDocumentDirectory(
                treeUri = treeUri,
                directoryId = backupFolder.documentId,
                visited = visited
            )

            BackupFolderUsage(
                folderFound = true,
                bytes = result.first,
                fileCount = result.second
            )

        } catch (_: Exception) {
            BackupFolderUsage(
                folderFound = false,
                bytes = 0L,
                fileCount = 0
            )
        }
    }

    private fun scanDocumentDirectory(
        treeUri: Uri,
        directoryId: String,
        visited: MutableSet<String>
    ): Pair<Long, Int> {

        if (!visited.add(directoryId)) {
            return 0L to 0
        }

        var totalBytes = 0L
        var totalFiles = 0

        val children = queryChildren(
            treeUri,
            directoryId
        )

        for (child in children) {

            if (
                child.mimeType ==
                DocumentsContract.Document.MIME_TYPE_DIR
            ) {
                val nested = scanDocumentDirectory(
                    treeUri = treeUri,
                    directoryId = child.documentId,
                    visited = visited
                )

                totalBytes += nested.first
                totalFiles += nested.second

            } else {
                val documentUri =
                    DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        child.documentId
                    )

                val measuredSize = if (child.size >= 0L) {
                    child.size
                } else {
                    measureDocumentStream(documentUri)
                }

                totalBytes += measuredSize
                totalFiles++
            }
        }

        return totalBytes to totalFiles
    }

    private fun queryChildren(
        treeUri: Uri,
        parentDocumentId: String
    ): List<DocumentNode> {

        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                parentDocumentId
            )

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        val result = mutableListOf<DocumentNode>()

        resolver.query(
            childrenUri,
            projection,
            null,
            null,
            null
        )?.use { cursor ->

            val idColumn = cursor.getColumnIndex(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID
            )

            val nameColumn = cursor.getColumnIndex(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            )

            val mimeColumn = cursor.getColumnIndex(
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )

            val sizeColumn = cursor.getColumnIndex(
                DocumentsContract.Document.COLUMN_SIZE
            )

            while (cursor.moveToNext()) {

                if (idColumn < 0 || nameColumn < 0 || mimeColumn < 0) {
                    continue
                }

                val documentId = cursor.getString(idColumn)
                    ?: continue

                val displayName = cursor.getString(nameColumn)
                    ?: "Unnamed file"

                val mimeType = cursor.getString(mimeColumn)
                    ?: "application/octet-stream"

                val size = if (
                    sizeColumn >= 0 &&
                    !cursor.isNull(sizeColumn)
                ) {
                    cursor.getLong(sizeColumn)
                } else {
                    -1L
                }

                result += DocumentNode(
                    documentId = documentId,
                    displayName = displayName,
                    mimeType = mimeType,
                    size = size
                )
            }
        }

        return result
    }

    private fun measureDocumentStream(uri: Uri): Long {

        return try {
            resolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L

                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                }

                total
            } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun directorySize(directory: File): Long {

        if (!directory.exists() || !directory.isDirectory) {
            return 0L
        }

        return directory.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    private fun fileSize(file: File): Long {
        return if (file.isFile) file.length() else 0L
    }
}
