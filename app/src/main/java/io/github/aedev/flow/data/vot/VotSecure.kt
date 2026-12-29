package io.github.aedev.flow.data.vot

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * HMAC-SHA256 request signing and session token helpers for the Yandex VOT API.
 * Ported from @vot.js/shared/dist/secure.js.
 */
internal object VotSecure {
    private const val HEX_DIGITS = "0123456789ABCDEF"
    private const val HMAC_ALGO = "HmacSHA256"
    private val random = SecureRandom()

    data class Session(
        val secretKey: String,
        val expiresSeconds: Int,
        val timestampSeconds: Long,
        val uuid: String,
    ) {
        fun isValid(nowSeconds: Long): Boolean =
            secretKey.isNotEmpty() && timestampSeconds + expiresSeconds.toLong() > nowSeconds
    }

    /** Returns lowercase hex HMAC-SHA256 of [body] using the public VOT HMAC key. */
    fun signature(body: ByteArray): String {
        val mac = Mac.getInstance(HMAC_ALGO)
        mac.init(SecretKeySpec(VotConfig.HMAC_KEY.toByteArray(Charsets.UTF_8), HMAC_ALGO))
        val digest = mac.doFinal(body)
        val out = CharArray(digest.size * 2)
        val lowerHex = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = lowerHex[v ushr 4]
            out[i * 2 + 1] = lowerHex[v and 0x0F]
        }
        return String(out)
    }

    /** Builds the per-request security headers (`Vtrans` or `Vsubs`). */
    fun secYaHeaders(
        secType: String,
        session: Session,
        body: ByteArray,
        path: String,
    ): Map<String, String> {
        val token = "${session.uuid}:$path:${VotConfig.COMPONENT_VERSION}"
        val tokenSign = signature(token.toByteArray(Charsets.UTF_8))
        return mapOf(
            "$secType-Signature" to signature(body),
            "Sec-$secType-Sk" to session.secretKey,
            "Sec-$secType-Token" to "$tokenSign:$token",
        )
    }

    /** Generates 32 random uppercase hex characters (not RFC-4122). */
    fun uuid(): String {
        val rnd = ByteArray(32)
        random.nextBytes(rnd)
        val out = CharArray(32)
        for (i in out.indices) {
            out[i] = HEX_DIGITS[rnd[i].toInt() and 0x0F]
        }
        return String(out)
    }
}
