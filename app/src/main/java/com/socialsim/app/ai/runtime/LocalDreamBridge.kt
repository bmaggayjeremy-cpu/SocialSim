
package com.socialsim.app.ai.runtime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class LocalDreamStatus(
    val isReady: Boolean = false,
    val message: String = "Waiting for Local Dream"
)

class LocalDreamBridge {

    companion object {
        private const val PRIMARY_BASE_URL =
            "http://127.0.0.1:8081"

        private const val CONNECT_TIMEOUT = 8000
        private const val HEALTH_READ_TIMEOUT = 10000
        private const val GENERATION_READ_TIMEOUT = 180_000

        private const val HEALTH_PROMPT =
            "SocialSim connection test"

        private val imageGenerationMutex = Mutex()
    }

    private val healthCheckMutex = Mutex()

    private val mutableStatus =
        MutableStateFlow(LocalDreamStatus())

    val status: StateFlow<LocalDreamStatus> =
        mutableStatus.asStateFlow()

    /**
     * Checks the Local Dream backend without starting tokenization or image generation.
     * Current versions expose GET /health; older builds fall back to POST /tokenize.
     */
    suspend fun checkHealth(): Boolean =
        healthCheckMutex.withLock {
            withContext(Dispatchers.IO) {
                val checks = listOf("GET" to "/health", "POST" to "/tokenize")
                val errors = mutableListOf<String>()

                for ((method, path) in checks) {
                    var connection: HttpURLConnection? = null
                    try {
                        connection = (URL("$PRIMARY_BASE_URL$path").openConnection()
                            as HttpURLConnection)
                        connection.requestMethod = method
                        connection.connectTimeout = CONNECT_TIMEOUT
                        connection.readTimeout = HEALTH_READ_TIMEOUT
                        connection.doInput = true
                        connection.useCaches = false
                        connection.instanceFollowRedirects = false
                        connection.setRequestProperty(
                            "Accept",
                            "application/json, text/plain, */*"
                        )

                        if (method == "POST") {
                            connection.doOutput = true
                            connection.setRequestProperty(
                                "Content-Type",
                                "application/json; charset=utf-8"
                            )
                            val body = JSONObject()
                                .put("prompt", HEALTH_PROMPT)
                                .toString()
                                .toByteArray(Charsets.UTF_8)
                            connection.outputStream.use { output ->
                                output.write(body)
                                output.flush()
                            }
                        }

                        val responseCode = connection.responseCode
                        if (responseCode in 200..299) {
                            mutableStatus.value = LocalDreamStatus(
                                isReady = true,
                                message = "Connected / Ready — Local Dream backend responded to $method $path."
                            )
                            return@withContext true
                        }

                        val responseText = connection.errorStream
                            ?.bufferedReader()
                            ?.use { it.readText() }
                            .orEmpty()
                        errors.add(
                            "$method $path returned HTTP $responseCode" +
                                if (responseText.isNotBlank()) {
                                    ": ${responseText.take(240)}"
                                } else {
                                    ""
                                }
                        )
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        errors.add(
                            "$method $path: " +
                                (exception.message ?: exception.javaClass.simpleName)
                        )
                    } finally {
                        connection?.disconnect()
                    }
                }

                mutableStatus.value = LocalDreamStatus(
                    isReady = false,
                    message = buildString {
                        append("Local Dream backend did not respond.")
                        if (errors.isNotEmpty()) {
                            append("\n")
                            append(errors.joinToString("\n"))
                        }
                        append(
                            "\n\nKeep Local Dream open with a model loaded, " +
                                "and make sure its backend is listening on 127.0.0.1:8081."
                        )
                    }
                )
                false
            }
        }

    /**
     * Generates an image through Local Dream's /generate endpoint.
     *
     * Supports:
     * - Server-Sent Events containing JSON image data.
     * - A normal JSON response containing image data.
     * - Nested JSON image fields.
     * - Direct encoded image responses.
     * - Base64 PNG/JPEG/WebP data.
     * - Raw RGB data when dimensions are supplied.
     */
    suspend fun generateImage(
        prompt: String,
        negativePrompt: String = "",
        steps: Int = 20,
        cfg: Float = 7.5f,
        size: Int = 512,
        seed: Long? = null
    ): Result<Bitmap> = imageGenerationMutex.withLock {
        withContext(Dispatchers.IO) {

        if (prompt.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Image prompt cannot be empty."
                )
            )
        }

        if (
            steps < 1 ||
            size < 64 ||
            cfg <= 0f
        ) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Invalid image generation settings."
                )
            )
        }

        var connection: HttpURLConnection? = null

        try {
            connection =
                (URL("$PRIMARY_BASE_URL/generate").openConnection()
                    as HttpURLConnection)

            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_TIMEOUT
            connection.readTimeout = GENERATION_READ_TIMEOUT
            connection.doOutput = true
            connection.doInput = true
            connection.useCaches = false
            connection.instanceFollowRedirects = true

            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=utf-8"
            )

            connection.setRequestProperty(
                "Accept",
                "text/event-stream, application/json, image/*, */*"
            )

            val request = JSONObject()
                .put("prompt", prompt)
                .put("negative_prompt", negativePrompt)
                .put("steps", steps)
                .put("cfg", cfg.toDouble())
                .put("size", size)
                .put("show_diffusion_process", false)

            if (seed != null) {
                request.put("seed", seed)
            }

            connection.outputStream.use { output ->
                output.write(
                    request.toString().toByteArray(Charsets.UTF_8)
                )
                output.flush()
            }

            val responseCode = connection.responseCode

            if (responseCode !in 200..299) {
                val errorMessage =
                    connection.errorStream
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: "Local Dream returned HTTP $responseCode."

                throw IllegalStateException(
                    errorMessage.take(1000)
                )
            }

            val contentType =
                connection.contentType.orEmpty().lowercase()

            val responseBytes =
                connection.inputStream.use { it.readBytes() }

            if (responseBytes.isEmpty()) {
                throw IllegalStateException(
                    "Local Dream returned an empty image response."
                )
            }

            val bitmap = if (contentType.startsWith("image/")) {
                decodeEncodedImage(responseBytes)
                    ?: throw IllegalStateException(
                        "Local Dream returned an image response that Android could not decode."
                    )
            } else {
                parseGenerationResponse(responseBytes)
            }

            mutableStatus.value = LocalDreamStatus(
                isReady = true,
                message = "Connected / Ready — Local Dream generated an image."
            )

            Result.success(bitmap)

        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {

            mutableStatus.value = LocalDreamStatus(
                isReady = false,
                message = "Image generation failed: " +
                    (exception.message ?: "Unknown error.")
            )

            Result.failure(exception)

        } finally {
            connection?.disconnect()
        }
        }
    }

    /**
     * Parses either an SSE stream or a regular JSON response.
     */
    private fun parseGenerationResponse(
        responseBytes: ByteArray
    ): Bitmap {

        val responseText =
            responseBytes.toString(Charsets.UTF_8)
                .removePrefix("\uFEFF")
                .trim()

        if (responseText.isBlank()) {
            throw IllegalStateException(
                "Local Dream returned an empty response."
            )
        }

        // First try a regular JSON object.
        if (responseText.startsWith("{")) {
            try {
                val json = JSONObject(responseText)
                return bitmapFromJson(json)
                    ?: throw IllegalStateException(
                        "The JSON response did not contain a recognized image field."
                    )
            } catch (exception: IllegalStateException) {
                throw exception
            } catch (_: Exception) {
                // It may be an SSE stream containing JSON data.
            }
        }

        // Then parse Server-Sent Events.
        var completedBitmap: Bitmap? = null

        val dataLines = mutableListOf<String>()

        fun processEvent() {
            if (dataLines.isEmpty()) {
                return
            }

            val eventData = dataLines.joinToString("\n").trim()
            dataLines.clear()

            if (eventData.isBlank()) {
                return
            }

            val event = try {
                JSONObject(eventData)
            } catch (_: Exception) {
                return
            }

            val eventType =
                event.optString("type")
                    .lowercase()

            if (eventType == "error") {
                throw IllegalStateException(
                    findErrorMessage(event)
                        ?: "Local Dream image generation failed."
                )
            }

            val bitmap = bitmapFromJson(event)

            if (bitmap != null) {
                completedBitmap = bitmap
            }
        }

        responseText.lineSequence().forEach { originalLine ->

            val line = originalLine.trim()

            if (line.isEmpty()) {
                processEvent()
                return@forEach
            }

            if (line.startsWith("data:")) {
                dataLines.add(
                    line.substringAfter("data:").trim()
                )
            } else if (
                line.startsWith("{") &&
                dataLines.isEmpty()
            ) {
                // Also tolerate servers that send JSON lines
                // without the normal SSE "data:" prefix.
                dataLines.add(line)
                processEvent()
            }
        }

        processEvent()

        return completedBitmap
            ?: throw IllegalStateException(
                "Local Dream finished without returning a recognizable image. " +
                    "The response format may be unsupported."
            )
    }

    /**
     * Finds image data in common Local Dream response formats.
     */
    private fun bitmapFromJson(
        json: JSONObject
    ): Bitmap? {

        val directImageKeys = listOf(
            "image",
            "image_base64",
            "image_data",
            "b64_json",
            "base64",
            "output_image"
        )

        for (key in directImageKeys) {
            val value = json.opt(key)

            if (value is String && value.isNotBlank()) {
                val decoded = decodeImageString(
                    imageData = value,
                    width = readDimension(
                        json,
                        "width",
                        "image_width"
                    ),
                    height = readDimension(
                        json,
                        "height",
                        "image_height"
                    ),
                    channels = readDimension(
                        json,
                        "channels",
                        "channel_count"
                    )
                )

                if (decoded != null) {
                    return decoded
                }
            }

            if (value is JSONObject) {
                val nested = bitmapFromJson(value)
                if (nested != null) {
                    return nested
                }
            }

            if (value is JSONArray) {
                val nested = bitmapFromJsonArray(value)
                if (nested != null) {
                    return nested
                }
            }
        }

        // Some responses place the image under data, result,
        // output, or images instead of a direct image key.
        val nestedKeys = listOf(
            "data",
            "result",
            "output",
            "images",
            "artifacts"
        )

        for (key in nestedKeys) {
            when (val value = json.opt(key)) {
                is JSONObject -> {
                    val nested = bitmapFromJson(value)
                    if (nested != null) {
                        return nested
                    }
                }

                is JSONArray -> {
                    val nested = bitmapFromJsonArray(value)
                    if (nested != null) {
                        return nested
                    }
                }

                is String -> {
                    if (key == "data" && value.isNotBlank()) {
                        val decoded = decodeImageString(
                            imageData = value,
                            width = readDimension(
                                json,
                                "width",
                                "image_width"
                            ),
                            height = readDimension(
                                json,
                                "height",
                                "image_height"
                            ),
                            channels = readDimension(
                                json,
                                "channels",
                                "channel_count"
                            )
                        )

                        if (decoded != null) {
                            return decoded
                        }
                    }
                }
            }
        }

        return null
    }

    private fun bitmapFromJsonArray(
        array: JSONArray
    ): Bitmap? {
        for (index in 0 until array.length()) {
            when (val item = array.opt(index)) {
                is JSONObject -> {
                    val bitmap = bitmapFromJson(item)
                    if (bitmap != null) {
                        return bitmap
                    }
                }

                is String -> {
                    val bitmap = decodeImageString(
                        imageData = item
                    )
                    if (bitmap != null) {
                        return bitmap
                    }
                }
            }
        }

        return null
    }

    /**
     * Decodes a Base64 image string.
     *
     * Normal encoded image formats are attempted first.
     * Raw RGB is used as a fallback when dimensions are present.
     */
    private fun decodeImageString(
        imageData: String,
        width: Int = 0,
        height: Int = 0,
        channels: Int = 0
    ): Bitmap? {

        val cleanedData = imageData
            .trim()
            .let { value ->
                if (value.startsWith("data:") && value.contains(",")) {
                    value.substringAfter(",")
                } else {
                    value
                }
            }

        val decodedBytes = try {
            Base64.decode(
                cleanedData,
                Base64.DEFAULT
            )
        } catch (_: Exception) {
            return null
        }

        if (decodedBytes.isEmpty()) {
            return null
        }

        decodeEncodedImage(decodedBytes)?.let {
            return it
        }

        if (
            width > 0 &&
            height > 0 &&
            (channels == 0 || channels == 3)
        ) {
            return try {
                rawRgbToBitmap(
                    rgbBytes = decodedBytes,
                    width = width,
                    height = height
                )
            } catch (_: Exception) {
                null
            }
        }

        return null
    }

    /**
     * Decodes PNG, JPEG, WebP, or another Android-supported
     * encoded image format.
     */
    private fun decodeEncodedImage(
        imageBytes: ByteArray
    ): Bitmap? {
        return try {
            BitmapFactory.decodeByteArray(
                imageBytes,
                0,
                imageBytes.size
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Converts raw RGB bytes into an Android Bitmap.
     */
    private fun rawRgbToBitmap(
        rgbBytes: ByteArray,
        width: Int,
        height: Int
    ): Bitmap {

        require(
            width in 1..4096 &&
                height in 1..4096
        ) {
            "Generated image dimensions are invalid or too large."
        }

        val expectedBytes =
            width.toLong() * height.toLong() * 3L

        require(expectedBytes <= Int.MAX_VALUE) {
            "Generated image is too large to process."
        }

        require(rgbBytes.size.toLong() == expectedBytes) {
            "Local Dream returned an incomplete RGB image."
        }

        val pixels = IntArray(width * height)

        var byteIndex = 0

        for (pixelIndex in pixels.indices) {

            val red =
                rgbBytes[byteIndex++].toInt() and 0xFF

            val green =
                rgbBytes[byteIndex++].toInt() and 0xFF

            val blue =
                rgbBytes[byteIndex++].toInt() and 0xFF

            pixels[pixelIndex] =
                (0xFF shl 24) or
                    (red shl 16) or
                    (green shl 8) or
                    blue
        }

        return Bitmap.createBitmap(
            width,
            height,
            Bitmap.Config.ARGB_8888
        ).apply {
            setPixels(
                pixels,
                0,
                width,
                0,
                0,
                width,
                height
            )
        }
    }

    private fun readDimension(
        json: JSONObject,
        vararg keys: String
    ): Int {
        for (key in keys) {
            val value = json.opt(key)

            val number = when (value) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull()
                else -> null
            }

            if (number != null && number > 0) {
                return number
            }
        }

        return 0
    }

    private fun findErrorMessage(
        json: JSONObject
    ): String? {

        val keys = listOf(
            "message",
            "error",
            "detail",
            "description"
        )

        for (key in keys) {
            val value = json.opt(key)

            if (value is String && value.isNotBlank()) {
                return value
            }

            if (value is JSONObject) {
                val nested = findErrorMessage(value)
                if (nested != null) {
                    return nested
                }
            }
        }

        return null
    }
}
 
