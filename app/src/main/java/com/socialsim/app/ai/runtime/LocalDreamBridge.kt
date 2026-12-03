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
        private const val BASE_URL = "http://127.0.0.1:8081"
        private const val CONNECT_TIMEOUT = 3000
        private const val READ_TIMEOUT = 30000
    }

    private val mutableStatus =
        MutableStateFlow(LocalDreamStatus())

    val status: StateFlow<LocalDreamStatus> =
        mutableStatus.asStateFlow()

    suspend fun checkHealth(): Boolean =
        withContext(Dispatchers.IO) {

            val connection =
                (URL("$BASE_URL/tokenize").openConnection()
                    as HttpURLConnection)

            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = CONNECT_TIMEOUT
                connection.readTimeout = READ_TIMEOUT
                connection.doOutput = true
                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )

                val body = JSONObject()
                    .put("prompt", "SocialSim connection test")
                    .toString()

                connection.outputStream.use {
                    it.write(body.toByteArray(Charsets.UTF_8))
                }

                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException(
                        "Local Dream did not accept the health check."
                    )
                }

                val response =
                    connection.inputStream.bufferedReader().use {
                        it.readText()
                    }

                val json = JSONObject(response)

                if (!json.has("count") || !json.has("max_length")) {
                    throw IllegalStateException(
                        "Local Dream returned an unexpected health response."
                    )
                }

                mutableStatus.value = LocalDreamStatus(
                    isReady = true,
                    message = "Local Dream is active and responding."
                )

                true

            } catch (exception: Exception) {

                mutableStatus.value = LocalDreamStatus(
                    isReady = false,
                    message = "Waiting for Local Dream"
                )

                false

            } finally {
                connection.disconnect()
            }
        }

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

        if (steps < 1 || size < 64 || cfg <= 0f) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Invalid image generation settings."
                )
            )
        }

        val connection =
            (URL("$BASE_URL/generate").openConnection()
                as HttpURLConnection)

        try {

            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_TIMEOUT
            connection.readTimeout = 0
            connection.doOutput = true

            connection.setRequestProperty(
                "Content-Type",
                "application/json"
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
            }

            if (connection.responseCode !in 200..299) {
                val errorMessage =
                    connection.errorStream
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: "Local Dream returned HTTP ${connection.responseCode}."

                throw IllegalStateException(errorMessage)
            }

            var completedBitmap: Bitmap? = null

            connection.inputStream.bufferedReader().use { reader ->

                while (true) {

                    val line = reader.readLine() ?: break

                    if (!line.startsWith("data:")) {
                        continue
                    }

                    val data = line.substringAfter("data:").trim()

                    if (data.isEmpty()) {
                        continue
                    }

                    val event = JSONObject(data)

                    when (event.optString("type")) {

                        "progress" -> {
                            // Progress previews are disabled in this request.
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
                message = "Waiting for Local Dream"
            )

            Result.failure(exception)

        } finally {
            connection.disconnect()
        }
    }

    private fun rawRgbToBitmap(
        base64Image: String,
        width: Int,
        height: Int
    ): Bitmap {

        require(width <= 4096 && height <= 4096) {
            "Generated image dimensions are too large."
        }

        val rgbBytes =
            Base64.decode(base64Image, Base64.DEFAULT)

        val expectedBytes =
            width.toLong() * height.toLong() * 3L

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
