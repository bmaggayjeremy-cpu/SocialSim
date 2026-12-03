package com.socialsim.app.ai.model

import android.net.Uri

data class ModelFileInfo(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val isValidGguf: Boolean,
    val validationMessage: String
)
