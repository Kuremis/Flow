package io.github.aedev.flow.data.vot

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Byte-exact protobuf wire encoder/decoder for the Yandex VOT messages.
 * Mirrors @vot.js@2.4.12 field numbers, wire types, ordering, and non-default
 * omission so HMAC-SHA256 signatures over the encoded bytes match upstream.
 */
internal object VotProto {
    enum class Status(
        val code: Int,
    ) {
        FAILED(0),
        FINISHED(1),
        WAITING(2),
        LONG_WAITING(3),
        PART_CONTENT(5),
        AUDIO_REQUESTED(6),
        SESSION_REQUIRED(7),
        UNKNOWN(-1),
        ;

        companion object {
            fun fromCode(code: Int): Status = entries.firstOrNull { it.code == code } ?: UNKNOWN
        }
    }

    data class SessionResponse(
        val secretKey: String = "",
        val expires: Int = 0,
    )

    data class TranslationResponse(
        val url: String? = null,
        val duration: Double? = null,
        val status: Status = Status.FAILED,
        val remainingTime: Int? = null,
        val translationId: String = "",
        val language: String? = null,
        val message: String? = null,
        val isLivelyVoice: Boolean = false,
        val shouldRetry: Int? = null,
    )

    // Wire types
    private const val WIRE_VARINT = 0
    private const val WIRE_FIXED64 = 1
    private const val WIRE_BYTES = 2
    private const val WIRE_FIXED32 = 5

    fun encodeSessionRequest(
        uuid: String,
        module: String,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        if (uuid.isNotEmpty()) out.writeString(1, uuid)
        if (module.isNotEmpty()) out.writeString(2, module)
        return out.toByteArray()
    }

    fun decodeSessionResponse(bytes: ByteArray): SessionResponse {
        var secretKey = ""
        var expires = 0
        iterateFields(bytes) { fieldNum, wireType, reader ->
            when (fieldNum) {
                1 -> secretKey = reader.readString()
                2 -> expires = reader.readVarint().toInt()
                else -> reader.skip(wireType)
            }
        }
        return SessionResponse(secretKey = secretKey, expires = expires)
    }

    /** Encodes VideoTranslationRequest with upstream default constants (unknown0=1, unknown2=1, unknown3=2). */
    fun encodeTranslationRequest(
        url: String,
        durationSeconds: Double,
        requestLang: String = "",
        responseLang: String = "ru",
        forceSourceLang: Boolean = false,
        bypassCache: Boolean = false,
        useLivelyVoice: Boolean = false,
        videoTitle: String = "",
    ): ByteArray {
        val out = ByteArrayOutputStream()
        if (url.isNotEmpty()) out.writeString(3, url)
        out.writeBool(5, true) // firstRequest = true
        if (durationSeconds != 0.0) out.writeDouble(6, durationSeconds)
        out.writeInt32(7, 1) // unknown0 = 1
        if (requestLang.isNotEmpty()) out.writeString(8, requestLang)
        if (forceSourceLang) out.writeBool(9, true)
        out.writeString(14, responseLang)
        out.writeInt32(15, 1) // unknown2 = 1
        out.writeInt32(16, 2) // unknown3 = 2
        if (bypassCache) out.writeBool(17, true)
        if (useLivelyVoice) out.writeBool(18, true)
        if (videoTitle.isNotEmpty()) out.writeString(19, videoTitle)
        return out.toByteArray()
    }

    fun decodeTranslationResponse(bytes: ByteArray): TranslationResponse {
        var url: String? = null
        var duration: Double? = null
        var status = Status.FAILED
        var remainingTime: Int? = null
        var translationId = ""
        var language: String? = null
        var message: String? = null
        var isLivelyVoice = false
        var shouldRetry: Int? = null

        iterateFields(bytes) { fieldNum, wireType, reader ->
            when (fieldNum) {
                1 -> url = reader.readString()
                2 -> duration = reader.readDouble()
                4 -> status = Status.fromCode(reader.readVarint().toInt())
                5 -> remainingTime = reader.readVarint().toInt()
                7 -> translationId = reader.readString()
                8 -> language = reader.readString()
                9 -> message = reader.readString()
                10 -> isLivelyVoice = reader.readVarint() != 0L
                12 -> shouldRetry = reader.readVarint().toInt()
                else -> reader.skip(wireType)
            }
        }
        return TranslationResponse(
            url = url,
            duration = duration,
            status = status,
            remainingTime = remainingTime,
            translationId = translationId,
            language = language,
            message = message,
            isLivelyVoice = isLivelyVoice,
            shouldRetry = shouldRetry,
        )
    }

    // ---- Low-level wire helpers ----

    private fun ByteArrayOutputStream.writeVarint(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                write(v.toInt())
                return
            }
            write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }

    private fun ByteArrayOutputStream.writeTag(
        fieldNum: Int,
        wireType: Int,
    ) {
        writeVarint(((fieldNum shl 3) or wireType).toLong())
    }

    private fun ByteArrayOutputStream.writeString(
        fieldNum: Int,
        value: String,
    ) {
        val raw = value.toByteArray(Charsets.UTF_8)
        writeTag(fieldNum, WIRE_BYTES)
        writeVarint(raw.size.toLong())
        write(raw)
    }

    private fun ByteArrayOutputStream.writeBool(
        fieldNum: Int,
        value: Boolean,
    ) {
        writeTag(fieldNum, WIRE_VARINT)
        writeVarint(if (value) 1L else 0L)
    }

    private fun ByteArrayOutputStream.writeInt32(
        fieldNum: Int,
        value: Int,
    ) {
        writeTag(fieldNum, WIRE_VARINT)
        writeVarint(value.toLong())
    }

    private fun ByteArrayOutputStream.writeDouble(
        fieldNum: Int,
        value: Double,
    ) {
        writeTag(fieldNum, WIRE_FIXED64)
        val buf =
            ByteBuffer
                .allocate(8)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putDouble(value)
                .array()
        write(buf)
    }

    private class WireReader(
        private val data: ByteArray,
    ) {
        var pos = 0

        fun hasMore(): Boolean = pos < data.size

        fun readVarint(): Long {
            var shift = 0
            var result = 0L
            while (pos < data.size && shift < 64) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            error("Malformed protobuf varint")
        }

        fun readString(): String {
            val len = readVarint().toInt()
            require(len >= 0 && pos + len <= data.size) { "Malformed protobuf string length" }
            val s = String(data, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        fun readDouble(): Double {
            require(pos + 8 <= data.size) { "Malformed protobuf double" }
            val v = ByteBuffer.wrap(data, pos, 8).order(ByteOrder.LITTLE_ENDIAN).double
            pos += 8
            return v
        }

        fun skip(wireType: Int) {
            when (wireType) {
                WIRE_VARINT -> {
                    readVarint()
                }

                WIRE_FIXED64 -> {
                    pos += 8
                }

                WIRE_BYTES -> {
                    val len = readVarint().toInt()
                    pos += len
                }

                WIRE_FIXED32 -> {
                    pos += 4
                }

                else -> {
                    error("Unsupported protobuf wire type: $wireType")
                }
            }
        }
    }

    private inline fun iterateFields(
        bytes: ByteArray,
        fn: (fieldNum: Int, wireType: Int, reader: WireReader) -> Unit,
    ) {
        val reader = WireReader(bytes)
        while (reader.hasMore()) {
            val tag = reader.readVarint().toInt()
            val fieldNum = tag ushr 3
            val wireType = tag and 0x07
            fn(fieldNum, wireType, reader)
        }
    }
}
