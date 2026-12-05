
package com.socialsim.app.ai.runtime

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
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

        private const val FALLBACK_BASE_URL =
            "http://localhost:8081"

        private const val CONNECT_TIMEOUT = 5000
        private const val HEALTH_READ_TIMEOUT = 5000

        private const val GENERATION_READ_TIMEOUT = 0

        private const val HEALTH_PROMPT =
            "SocialSim connection test"
    }

    private val mutableStatus =
        MutableStateFlow(LocalDreamStatus())

    val status: StateFlow<LocalDreamStatus> =
        mutableStatus.asStateFlow()

    /**
     * Checks whether Local Dream's actual model backend is responding.
     *
     * Local Dream starts its HTTP backend after a model has been
     * selected. The documented POST /tokenize endpoint is used
     * instead of relying on an undocumented health endpoint.
     *
     * Both loopback addresses are attempted:
     * 1. 127.0.0.1
     * 2. localhost
     */
    suspend fun checkHealth(): Boolean =
        withContext(Dispatchers.IO) {

            val baseUrls = listOf(
                PRIMARY_BASE_URL,
                FALLBACK_BASE_URL
            )

            val errors = mutableListOf<String>()

            for (baseUrl in baseUrls) {

                var connection: HttpURLConnection? = null

                try {
                    connection =
                        (URL("$baseUrl/tokenize").openConnection()
                            as HttpURLConnection)

                    connection.requestMethod = "POST"
                    connection.connectTimeout = CONNECT_TIMEOUT
                    connection.readTimeout = HEALTH_READ_TIMEOUT
                    connection.doOutput = true
                    connection.doInput = true
                    connection.useCaches = false
                    connection.instanceFollowRedirects = false

                    connection.setRequestProperty(
                        "Content-Type",
                        "application/json; charset=utf-8"
                    )

                    connection.setRequestProperty(
                        "Accept",
                        "application/json"
                    )

                    val body = JSONObject()
                        .put("prompt", HEALTH_PROMPT)
                        .toString()
                        .toByteArray(Charsets.UTF_8)

                    connection.outputStream.use { output ->
                        output.write(body)
                        output.flush()
                    }

                    val responseCode = connection.responseCode

                    val responseText =
                        if (responseCode in 200..299) {
                            connection.inputStream
                                .bufferedReader()
                                .use { it.readText() }
                        } else {
                            connection.errorStream
                                ?.bufferedReader()
                                ?.use { it.readText() }
                                .orEmpty()
                        }

                    if (responseCode !in 200..299) {
                        throw IllegalStateException(
                            "HTTP $responseCode from $baseUrl/tokenize" +
                                if (responseText.isNotBlank()) {
                                    ": ${responseText.take(300)}"
                                } else {
                                    ""
                                }
                        )
                    }

                    val json = try {
                        JSONObject(responseText)
                    } catch (exception: Exception) {
                        throw IllegalStateException(
                            "Local Dream returned invalid JSON from /tokenize.",
                            exception
                        )
                    }

                    if (
                        !json.has("count") ||
                        !json.has("max_length")
                    ) {
                        throw IllegalStateException(
                            "Local Dream responded, but its /tokenize response " +
                                "did not contain count and max_length."
                        )
                    }

                    val tokenCount = json.optInt("count", -1)
                    val maximumLength = json.optInt("max_length", -1)

                    if (
                        tokenCount < 0 ||
                        maximumLength < 1
                    ) {
                        throw IllegalStateException(
                            "Local Dream returned invalid token information."
                        )
                    }

                    mutableStatus.value = LocalDreamStatus(
                        isReady = true,
                        message =
                            "Local Dream is connected and responding. " +
                                "Backend: $baseUrl"
                    )

                    return@withContext true

                } catch (exception: Exception) {

                    val reason = exception.message
                        ?: exception.javaClass.simpleName

                    errors.add("$baseUrl: $reason")

                } finally {
                    connection?.disconnect()
                }
            }

            mutableStatus.value = LocalDreamStatus(
                isReady = false,
                message = buildString {
                    append("Local Dream connection failed.")

                    if (errors.isNotEmpty()) {
                        append("\n")
                        append(errors.joinToString("\n"))
                    }

                    append(
                        "\n\nCheck that Local Dream is open, " +
                            "a model is loaded, and its backend " +
                            "is listening on port 8081."
                    )
                }
            )

            false
        }

    /**
     * Generates an image through Local Dream's documented
     * Server-Sent Events generation endpoint.
     *
     * The complete event stream is consumed until a complete
     * image is returned or an error occurs.
     */
    suspend fun generateImage(
        prompt: String,
        negativePrompt: String = "",
        steps: Int = 20,
        cfg: Float = 7.5f,
        size: Int = 512,
        seed: Long? = null
    ): Result<Bitmap> = withContext(Dispatchers.IO) {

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

        val connection =
            (URL("$PRIMARY_BASE_URL/generate").openConnection()
                as HttpURLConnection)

        try {

            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_TIMEOUT
            connection.readTimeout = GENERATION_READ_TIMEOUT
            connection.doOutput = true
            connection.doInput = true
            connection.useCaches = false

            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=utf-8"
            )

            connection.setRequestProperty(
                "Accept",
                "text/event-stream"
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

            connection.outputStream.use {
                it.write(
                    request.toString().toByteArray(Charsets.UTF_8)
                )
                it.flush()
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

            var completedBitmap: Bitmap? = null

            connection.inputStream.bufferedReader().use { reader ->

                while (true) {

                    val line = reader.readLine() ?: break

                    if (!line.startsWith("data:")) {
                        continue
                    }

                    val data = line
                        .substringAfter("data:")
                        .trim()

                    if (data.isEmpty()) {
                        continue
                    }

                    val event = try {
                        JSONObject(data)
                    } catch (exception: Exception) {
                        throw IllegalStateException(
                            "Local Dream returned an invalid SSE event.",
                            exception
                        )
                    }

                    when (event.optString("type")) {

                        "progress" -> {
                            // Progress previews are disabled.
                        }

                        "error" -> {
                            throw IllegalStateException(
                                event.optString(
                                    "message",
                                    "Local Dream image generation failed."
                                )
                            )
                        }

                        "complete" -> {

                            val imageData =
                                event.optString("image")

                            val width =
                                event.optInt("width")

                            val height =
                                event.optInt("height")

                            val channels =
                                event.optInt("channels")

                            if (
                                imageData.isBlank() ||
                                width < 1 ||
                                height < 1 ||
                                channels != 3
                            ) {
                                throw IllegalStateException(
                                    "Local Dream returned invalid image information."
                                )
                            }

                            completedBitmap = rawRgbToBitmap(
                                base64Image = imageData,
                                width = width,
                                height = height
                            )
                        }
                    }
                }
            }

            val bitmap = completedBitmap
                ?: throw IllegalStateException(
                    "Local Dream finished without returning an image."
                )

            mutableStatus.value = LocalDreamStatus(
                isReady = true,
                message = "Local Dream is active and responding."
            )

            Result.success(bitmap)

        } catch (exception: Exception) {

            mutableStatus.value = LocalDreamStatus(
                isReady = false,
                message = "Image generation failed: " +
                    (exception.message ?: "Unknown error.")
            )

            Result.failure(exception)

        } finally {
            connection.disconnect()
        }
    }

    /**
     * Converts Local Dream's raw RGB byte array into an Android Bitmap.
     */
    private fun rawRgbToBitmap(
        base64Image: String,
        width: Int,
        height: Int
    ): Bitmap {

        require(
            width in 1..4096 &&
                height in 1..4096
        ) {
            "Generated image dimensions are too large."
        }

        val expectedBytes =
            width.toLong() * height.toLong() * 3L

        require(expectedBytes <= Int.MAX_VALUE) {
            "Generated image is too large to process."
        }

        val rgbBytes =
            Base64.decode(base64Image, Base64.DEFAULT)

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
}
