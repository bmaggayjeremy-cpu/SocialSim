package com.socialsim.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ProfilePicturePreview(
    displayName: String,
    imageUri: Uri? = null,
    imagePath: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 88.dp
) {
    val context = LocalContext.current

    val bitmapState = produceState<Bitmap?>(
        initialValue = null,
        imageUri,
        imagePath
    ) {
        value = withContext(Dispatchers.IO) {
            decodeProfileBitmap(
                context = context,
                imageUri = imageUri,
                imagePath = imagePath
            )
        }
    }

    val bitmap = bitmapState.value

    Surface(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline,
                shape = CircleShape
            ),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "$displayName profile picture",
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = initialsFor(displayName),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun decodeProfileBitmap(
    context: Context,
    imageUri: Uri?,
    imagePath: String?
): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }

        openImageStream(context, imageUri, imagePath)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null
        }

        val sampleSize = calculateSampleSize(
            width = bounds.outWidth,
            height = bounds.outHeight,
            targetSize = 512
        )

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }

        openImageStream(context, imageUri, imagePath)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    } catch (_: Exception) {
        null
    }
}

private fun openImageStream(
    context: Context,
    imageUri: Uri?,
    imagePath: String?
): java.io.InputStream? {
    return when {
        imageUri != null -> context.contentResolver.openInputStream(imageUri)
        !imagePath.isNullOrBlank() -> {
            val file = File(imagePath)
            if (file.isFile && file.exists()) {
                file.inputStream()
            } else {
                null
            }
        }
        else -> null
    }
}

private fun calculateSampleSize(
    width: Int,
    height: Int,
    targetSize: Int
): Int {
    var sampleSize = 1
    var halfWidth = width / 2
    var halfHeight = height / 2

    while (
        halfWidth / sampleSize >= targetSize &&
        halfHeight / sampleSize >= targetSize
    ) {
        sampleSize *= 2
    }

    return sampleSize.coerceAtLeast(1)
}

private fun initialsFor(name: String): String {
    val words = name.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }

    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words.first().take(1).uppercase()
        else -> (
            words.first().take(1) +
                words.last().take(1)
            ).uppercase()
    }
}
