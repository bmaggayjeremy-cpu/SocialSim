package com.socialsim.app.ai.model

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException

object ModelFileValidator {

    private const val MAX_HEADER_BYTES = 4

    private val GGUF_MAGIC = byteArrayOf(
        0x47,
        0x47,
        0x55,
        0x46
    )

    fun inspect(
        context: Context,
        uri: Uri
    ): ModelFileInfo {

        val resolver = context.contentResolver

        val displayName = getDisplayName(resolver, uri)
        val sizeBytes = getFileSize(resolver, uri)

        val extensionValid =
            displayName.endsWith(".gguf", ignoreCase = true)

        if (!extensionValid) {
            return result(
                uri,
                displayName,
                sizeBytes,
                false,
                "The selected file does not have a .gguf extension."
            )
        }

        if (sizeBytes == 0L) {
            return result(
                uri,
                displayName,
                sizeBytes,
                false,
                "The file is empty or its size could not be determined."
            )
        }

        return try {

            val input = resolver.openInputStream(uri)
                ?: throw IOException("Unable to open model file.")

            val header = input.use {
                ByteArray(MAX_HEADER_BYTES).also { bytes ->
                    var offset = 0

                    while (offset < bytes.size) {
                        val count = it.read(
                            bytes,
                            offset,
                            bytes.size - offset
                        )

                        if (count < 0) break

                        offset += count
                    }

                    if (offset < MAX_HEADER_BYTES) {
                        throw IOException(
                            "The file is too small to contain a GGUF header."
                        )
                    }
                }
            }

            val headerValid = header.contentEquals(GGUF_MAGIC)

            if (headerValid) {
                result(
                    uri,
                    displayName,
                    sizeBytes,
                    true,
                    "GGUF header detected. Basic file validation passed."
                )
            } else {
                result(
                    uri,
                    displayName,
                    sizeBytes,
                    false,
                    "Invalid GGUF signature. This may not be a GGUF file."
                )
            }

        } catch (exception: Exception) {

            result(
                uri,
                displayName,
                sizeBytes,
                false,
                "Could not inspect the file: ${
                    exception.message ?: "Unknown error"
                }"
            )
        }
    }

    private fun getDisplayName(
        resolver: ContentResolver,
        uri: Uri
    ): String {

        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->

            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME
                )

                if (index >= 0) {
                    return cursor.getString(index)
                        ?: "Unknown model"
                }
            }
        }

        return uri.lastPathSegment ?: "Unknown model"
    }

    private fun getFileSize(
        resolver: ContentResolver,
        uri: Uri
    ): Long {

        resolver.query(
            uri,
            arrayOf(OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->

            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(
                    OpenableColumns.SIZE
                )

                if (index >= 0 && !cursor.isNull(index)) {
                    return cursor.getLong(index)
                }
            }
        }

        return -1L
    }

    private fun result(
        uri: Uri,
        name: String,
        size: Long,
        valid: Boolean,
        message: String
    ) = ModelFileInfo(
        uri = uri,
        displayName = name,
        sizeBytes = size,
        isValidGguf = valid,
        validationMessage = message
    )
}
