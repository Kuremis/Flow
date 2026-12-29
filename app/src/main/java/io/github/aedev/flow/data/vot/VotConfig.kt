package io.github.aedev.flow.data.vot

/**
 * Constants for the native Voice-Over Translation (VOT) client, mirroring
 * @vot.js@2.4.12 (ilyhalight/voice-over-translation).
 */
internal object VotConfig {
    const val HOST_YANDEX = "api.browser.yandex.ru"
    const val HOST_WORKER = "vot-worker.toil.cc"

    const val PATH_SESSION_CREATE = "/session/create"
    const val PATH_VIDEO_TRANSLATION = "/video-translation/translate"

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 YaBrowser/25.4.0.0 Safari/537.36"
    const val COMPONENT_VERSION = "25.6.0.2259"
    const val HMAC_KEY = "bt8xH3VOlb4mqf0nqAibnDOoiPlXsisf"
    const val SESSION_MODULE_VIDEO_TRANSLATION = "video-translation"

    const val DEFAULT_DURATION_SECONDS = 343.0
    const val MAX_FIRST_WAIT_SECONDS = 180L
    const val POLL_INTERVAL_SECONDS = 30L
    const val MIN_WAIT_SECONDS = 2L

    val SUPPORTED_TARGET_LANGS =
        listOf(
            "ru" to "Русский",
            "en" to "English",
            "kk" to "Қазақша",
            "uk" to "Українська",
            "es" to "Español",
            "de" to "Deutsch",
            "fr" to "Français",
            "it" to "Italiano",
            "pt" to "Português",
            "zh" to "中文",
            "ja" to "日本語",
            "ko" to "한국어",
        )
}
