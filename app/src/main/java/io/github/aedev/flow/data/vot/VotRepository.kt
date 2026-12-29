package io.github.aedev.flow.data.vot

import android.util.Log
import io.github.aedev.flow.network.ProxyAwareClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class VotWorkerEnvelope(
    val headers: Map<String, String>,
    val body: List<Int>,
)

sealed interface VotTranslationResult {
    data class Ready(
        val audioUrl: String,
        val translationId: String,
    ) : VotTranslationResult

    data class Pending(
        val remainingSeconds: Int,
        val message: String,
    ) : VotTranslationResult

    data class Failed(
        val reason: String,
    ) : VotTranslationResult
}

/**
 * Native Kotlin repository for Yandex Voice-Over Translation (VOT).
 * Supports both direct protobuf calls to `api.browser.yandex.ru` and the
 * optional `vot-worker.toil.cc` JSON-envelope proxy to bypass geo restrictions.
 */
@Singleton
class VotRepository
    @Inject
    constructor() {
        private val http = ProxyAwareClient()
        private val client: OkHttpClient
            get() =
                http
                    .get()
                    .newBuilder()
                    .callTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .build()

        private val sessionMutex = Mutex()
        private var cachedSession: VotSecure.Session? = null

        /**
         * Requests a voice-over translation audio URL for a YouTube [videoId] and polls while
         * Yandex reports WAITING / LONG_WAITING.
         */
        suspend fun translateVideo(
            videoId: String,
            durationSeconds: Double,
            targetLang: String,
            requestLang: String = "",
            useWorker: Boolean = false,
            onProgress: ((remainingSeconds: Int, message: String) -> Unit)? = null,
        ): VotTranslationResult =
            withContext(Dispatchers.IO) {
                val videoUrl = "https://youtu.be/$videoId"
                var attempt = 0
                while (attempt < MAX_POLL_ATTEMPTS) {
                    attempt++
                    val step =
                        requestTranslationOnce(
                            videoUrl = videoUrl,
                            durationSeconds = if (durationSeconds > 0) durationSeconds else VotConfig.DEFAULT_DURATION_SECONDS,
                            requestLang = requestLang,
                            targetLang = targetLang,
                            useWorker = useWorker,
                        )
                    when (step) {
                        is VotTranslationResult.Ready,
                        is VotTranslationResult.Failed,
                        -> {
                            return@withContext step
                        }

                        is VotTranslationResult.Pending -> {
                            onProgress?.invoke(step.remainingSeconds, step.message)
                            val waitSec =
                                if (attempt == 1 && step.remainingSeconds > 0) {
                                    step.remainingSeconds
                                        .toLong()
                                        .coerceIn(VotConfig.MIN_WAIT_SECONDS, VotConfig.MAX_FIRST_WAIT_SECONDS)
                                } else {
                                    VotConfig.POLL_INTERVAL_SECONDS
                                }
                            delay(waitSec * 1000L)
                        }
                    }
                }
                VotTranslationResult.Failed("Timed out waiting for translation")
            }

        private suspend fun requestTranslationOnce(
            videoUrl: String,
            durationSeconds: Double,
            requestLang: String,
            targetLang: String,
            useWorker: Boolean,
        ): VotTranslationResult {
            val session =
                getOrCreateSession(useWorker)
                    ?: return VotTranslationResult.Failed("Could not create VOT session")

            val body =
                VotProto.encodeTranslationRequest(
                    url = videoUrl,
                    durationSeconds = durationSeconds,
                    requestLang = requestLang,
                    responseLang = targetLang,
                )
            val headers = VotSecure.secYaHeaders("Vtrans", session, body, VotConfig.PATH_VIDEO_TRANSLATION)
            val rawResponse =
                executePost(
                    path = VotConfig.PATH_VIDEO_TRANSLATION,
                    body = body,
                    extraHeaders = headers,
                    useWorker = useWorker,
                ) ?: return VotTranslationResult.Failed("Network error requesting translation")

            val resp =
                try {
                    VotProto.decodeTranslationResponse(rawResponse)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to decode VOT response: ${e.message}")
                    return VotTranslationResult.Failed("Invalid VOT response")
                }

            return when (resp.status) {
                VotProto.Status.FINISHED, VotProto.Status.PART_CONTENT -> {
                    val url = resp.url
                    if (url.isNullOrBlank()) {
                        VotTranslationResult.Failed("Translation finished without audio URL")
                    } else {
                        VotTranslationResult.Ready(audioUrl = url, translationId = resp.translationId)
                    }
                }
                VotProto.Status.WAITING, VotProto.Status.LONG_WAITING, VotProto.Status.AUDIO_REQUESTED -> {
                    VotTranslationResult.Pending(
                        remainingSeconds = resp.remainingTime ?: 0,
                        message = resp.message.orEmpty(),
                    )
                }
                VotProto.Status.SESSION_REQUIRED -> VotTranslationResult.Failed("Yandex session required")
                else -> VotTranslationResult.Failed(resp.message ?: "Translation failed (${resp.status})")
            }
        }

        private suspend fun getOrCreateSession(useWorker: Boolean): VotSecure.Session? {
            val now = System.currentTimeMillis() / 1000L
            cachedSession?.takeIf { it.isValid(now) }?.let { return it }

            return sessionMutex.withLock {
                cachedSession?.takeIf { it.isValid(now) }?.let { return it }
                val uuid = VotSecure.uuid()
                val body = VotProto.encodeSessionRequest(uuid, VotConfig.SESSION_MODULE_VIDEO_TRANSLATION)
                val headers = mapOf("Vtrans-Signature" to VotSecure.signature(body))
                val raw = executePost(VotConfig.PATH_SESSION_CREATE, body, headers, useWorker) ?: return null
                val resp =
                    try {
                        VotProto.decodeSessionResponse(raw)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to decode VOT session: ${e.message}")
                        return null
                    }
                if (resp.secretKey.isBlank()) return null
                VotSecure.Session(
                    secretKey = resp.secretKey,
                    expiresSeconds = resp.expires,
                    timestampSeconds = now,
                    uuid = uuid,
                ).also { cachedSession = it }
            }
        }

        private fun executePost(
            path: String,
            body: ByteArray,
            extraHeaders: Map<String, String>,
            useWorker: Boolean,
        ): ByteArray? =
            try {
                val request =
                    if (useWorker) {
                        val allHeaders =
                            buildMap {
                                put("User-Agent", VotConfig.USER_AGENT)
                                putAll(extraHeaders)
                            }
                        val envelope =
                            Json.encodeToString(
                                VotWorkerEnvelope(
                                    headers = allHeaders,
                                    body = body.map { it.toInt() and 0xFF },
                                ),
                            )
                        Request
                            .Builder()
                            .url("https://${VotConfig.HOST_WORKER}$path")
                            .post(envelope.toRequestBody(JSON_MEDIA_TYPE))
                            .build()
                    } else {
                        val builder =
                            Request
                                .Builder()
                                .url("https://${VotConfig.HOST_YANDEX}$path")
                                .header("User-Agent", VotConfig.USER_AGENT)
                                .post(body.toRequestBody(PROTOBUF_MEDIA_TYPE))
                        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
                        builder.build()
                    }
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "VOT HTTP ${response.code} for $path")
                        null
                    } else {
                        response.body.bytes()
                    }
                }
            } catch (e: IOException) {
                Log.w(TAG, "VOT request error for $path: ${e.message}")
                null
            }

        private companion object {
            const val TAG = "VotRepository"
            const val REQUEST_TIMEOUT_SECONDS = 30L
            const val MAX_POLL_ATTEMPTS = 12
            val PROTOBUF_MEDIA_TYPE = "application/x-protobuf".toMediaType()
            val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        }
    }
