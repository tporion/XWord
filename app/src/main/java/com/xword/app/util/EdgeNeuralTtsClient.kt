package com.xword.app.util

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Pure-Kotlin, zero-dependency Microsoft Edge Neural TTS WebSocket client.
 *
 * Implements the Edge Read-Aloud v2 Sec-MS-GEC token (CS64 + SHA-256), RFC 6455
 * WebSocket framing over TLS, automatic server Date clock-skew adjustment, and
 * 24kHz 48kbps MP3 stream extraction.
 */
object EdgeNeuralTtsClient {

    private const val HOST = "speech.platform.bing.com"
    private const val PORT = 443
    private const val BASE_PATH = "/consumer/speech/synthesize/readaloud/edge/v1"
    private const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
    private const val CHROMIUM_MAJOR = "143"
    private const val SEC_MS_GEC_VERSION = "2-$CHROMIUM_FULL_VERSION"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR.0.0.0 Safari/537.36 Edg/$CHROMIUM_MAJOR.0.0.0"

    private const val WIN_EPOCH_SEC = 11644473600L

    @Volatile
    private var clockSkewSeconds: Long = 0L

    private val random = SecureRandom()

    /**
     * Synthesizes [text] with the given Edge neural [voiceShortName] (e.g. "en-US-EmmaMultilingualNeural")
     * and returns raw MP3 bytes (audio-24khz-48kbitrate-mono-mp3).
     * Automatically retries once if Microsoft rejects due to device clock skew.
     */
    fun synthesizeMp3(
        text: String,
        voiceShortName: String,
        rate: String = "+0%",
        timeoutMs: Int = 12000
    ): Result<ByteArray> {
        val cleanText = sanitizeText(text)
        if (cleanText.isEmpty()) {
            return Result.failure(IllegalArgumentException("朗读内容为空"))
        }

        val first = synthesizeOnce(cleanText, voiceShortName, rate, timeoutMs)
        if (first.isSuccess) return first

        val err = first.exceptionOrNull()
        if (err is ClockSkewRetryException || err is java.io.IOException) {
            try {
                Thread.sleep(250L)
            } catch (_: InterruptedException) {
            }
            return synthesizeOnce(cleanText, voiceShortName, rate, timeoutMs)
        }
        return first
    }

    private class ClockSkewRetryException(msg: String) : Exception(msg)

    private fun synthesizeOnce(
        cleanText: String,
        voiceShortName: String,
        rate: String,
        timeoutMs: Int
    ): Result<ByteArray> {
        var socket: SSLSocket? = null
        return try {
            val gec = generateSecMsGecV2()
            val connId = UUID.randomUUID().toString().replace("-", "")
            val muid = generateMuid()
            val path = "$BASE_PATH?TrustedClientToken=$TRUSTED_CLIENT_TOKEN" +
                "&Sec-MS-GEC=$gec" +
                "&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION" +
                "&ConnectionId=$connId"

            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val sslSock = factory.createSocket() as SSLSocket
            socket = sslSock
            sslSock.sslParameters = sslSock.sslParameters.apply {
                endpointIdentificationAlgorithm = "HTTPS"
            }
            val deadlineMs = System.currentTimeMillis() + maxOf(timeoutMs * 2L, 20_000L)
            sslSock.soTimeout = timeoutMs
            sslSock.connect(InetSocketAddress(HOST, PORT), timeoutMs)
            sslSock.startHandshake()

            val wsKeyBytes = ByteArray(16).also { random.nextBytes(it) }
            val wsKey = Base64.getEncoder().encodeToString(wsKeyBytes)
            val expectedAccept = computeWebSocketAccept(wsKey)

            val handshake = buildString {
                append("GET ").append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(HOST).append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("Pragma: no-cache\r\n")
                append("Cache-Control: no-cache\r\n")
                append("Origin: chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold\r\n")
                append("User-Agent: ").append(USER_AGENT).append("\r\n")
                append("Accept-Language: en-US,en;q=0.9\r\n")
                append("Cookie: muid=").append(muid).append(";\r\n")
                append("\r\n")
            }

            val out = sslSock.outputStream
            out.write(handshake.toByteArray(Charsets.UTF_8))
            out.flush()

            val input = BufferedInputStream(sslSock.inputStream, 16384)
            val statusAndHeaders = readHttpResponseHeaders(input)
            val lines = statusAndHeaders.split("\r\n")
            val statusLine = lines.firstOrNull().orEmpty()
            if (!statusLine.contains(" 101 ")) {
                // Adjust clock skew if server returned a Date header on 403
                val dateHeader = lines.firstOrNull { it.startsWith("Date:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim()
                if (statusLine.contains(" 403 ") && dateHeader != null && adjustClockSkewFromDate(dateHeader)) {
                    return Result.failure(ClockSkewRetryException("Clock skew adjusted, retrying"))
                }
                return Result.failure(RuntimeException("Edge 语音握手失败: $statusLine"))
            }
            val acceptHeader = lines.firstOrNull { it.startsWith("Sec-WebSocket-Accept:", ignoreCase = true) }
                ?.substringAfter(":")?.trim()
            if (acceptHeader != expectedAccept) {
                return Result.failure(SecurityException("WebSocket Accept 校验失败"))
            }

            val ts = currentEdgeTimestamp()
            val configMsg =
                "X-Timestamp:$ts\r\n" +
                    "Content-Type:application/json; charset=utf-8\r\n" +
                    "Path:speech.config\r\n\r\n" +
                    """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}""" +
                    "\r\n"
            sendWsTextFrame(out, configMsg)

            val requestId = UUID.randomUUID().toString().replace("-", "")
            val lang = voiceShortName.split("-").take(2).joinToString("-").ifBlank { "en-US" }
            val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$lang'>" +
                "<voice name='$voiceShortName'>" +
                "<prosody pitch='+0Hz' rate='$rate' volume='+0%'>" +
                escapeXml(cleanText) +
                "</prosody></voice></speak>"
            val ssmlMsg =
                "X-RequestId:$requestId\r\n" +
                    "Content-Type:application/ssml+xml\r\n" +
                    "X-Timestamp:${ts}Z\r\n" +
                    "Path:ssml\r\n\r\n" +
                    ssml
            sendWsTextFrame(out, ssmlMsg)
            out.flush()

            val audioOut = ByteArrayOutputStream(32768)
            val maxAudioBytes = 5 * 1024 * 1024
            var currentOpcode = -1
            val fragmentBuf = ByteArrayOutputStream()

            while (!Thread.currentThread().isInterrupted) {
                val remainingMs = deadlineMs - System.currentTimeMillis()
                if (remainingMs <= 0L) {
                    return Result.failure(java.net.SocketTimeoutException("Edge 语音合成超时"))
                }
                sslSock.soTimeout = remainingMs.coerceIn(500L, timeoutMs.toLong()).toInt()
                val frame = readWsFrame(input) ?: break
                val effectiveOpcode = if (frame.opcode == 0) currentOpcode else frame.opcode

                // Handle WebSocket control frames
                if (frame.opcode == 8) break // Close
                if (frame.opcode == 9) { // Ping -> Pong (RFC 6455 control frame max 125 bytes)
                    if (frame.payload.size <= 125) {
                        sendWsControlFrame(out, 10, frame.payload)
                    }
                    continue
                }
                if (frame.opcode == 10) continue // Pong

                if (!frame.fin) {
                    if (frame.opcode != 0) {
                        currentOpcode = frame.opcode
                        fragmentBuf.reset()
                    }
                    if (fragmentBuf.size() + frame.payload.size <= maxAudioBytes) {
                        fragmentBuf.write(frame.payload)
                    }
                    continue
                }

                val fullPayload = if (frame.opcode == 0) {
                    if (fragmentBuf.size() + frame.payload.size <= maxAudioBytes) {
                        fragmentBuf.write(frame.payload)
                    }
                    val bytes = fragmentBuf.toByteArray()
                    fragmentBuf.reset()
                    currentOpcode = -1
                    bytes
                } else {
                    frame.payload
                }

                when (effectiveOpcode) {
                    1 -> { // Text frame
                        val textFrame = String(fullPayload, Charsets.UTF_8)
                        if (textFrame.contains("Path:turn.end")) {
                            break
                        }
                    }

                    2 -> { // Binary frame: 2-byte big-endian header length + headers + audio payload
                        if (fullPayload.size > 2) {
                            val headerLen = ((fullPayload[0].toInt() and 0xFF) shl 8) or (fullPayload[1].toInt() and 0xFF)
                            val dataOffset = 2 + headerLen
                            if (dataOffset < fullPayload.size) {
                                val headerStr = String(fullPayload, 2, headerLen, Charsets.UTF_8)
                                if (headerStr.contains("Path:audio")) {
                                    val chunkLen = fullPayload.size - dataOffset
                                    if (audioOut.size() + chunkLen > maxAudioBytes) {
                                        break
                                    }
                                    audioOut.write(fullPayload, dataOffset, chunkLen)
                                }
                            }
                        }
                    }
                }
            }

            val audioBytes = audioOut.toByteArray()
            if (audioBytes.size < 400) {
                Result.failure(RuntimeException("Edge 语音未返回有效音频"))
            } else {
                Result.success(audioBytes)
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try {
                socket?.close()
            } catch (_: Throwable) {
            }
        }
    }

    // ==================== WebSocket Framing (RFC 6455) ====================

    private class WsFrame(val fin: Boolean, val opcode: Int, val payload: ByteArray)

    private fun readHttpResponseHeaders(input: InputStream): String {
        val baos = ByteArrayOutputStream(512)
        var state = 0
        while (baos.size() < 16384) {
            val b = input.read()
            if (b == -1) break
            baos.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return baos.toString("ISO-8859-1")
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return baos.toString("ISO-8859-1")
    }

    private fun readExact(input: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = input.read(buf, read, n - read)
            if (r < 0) throw EOFException("WebSocket stream closed")
            read += r
        }
        return buf
    }

    private fun readWsFrame(input: InputStream): WsFrame? {
        val b1 = input.read()
        if (b1 == -1) return null
        val b2 = input.read()
        if (b2 == -1) return null

        val fin = (b1 and 0x80) != 0
        val opcode = b1 and 0x0F
        val masked = (b2 and 0x80) != 0
        var length = (b2 and 0x7F).toLong()
        if (length == 126L) {
            val ext = readExact(input, 2)
            length = (((ext[0].toInt() and 0xFF) shl 8) or (ext[1].toInt() and 0xFF)).toLong()
        } else if (length == 127L) {
            val ext = readExact(input, 8)
            length = ByteBuffer.wrap(ext).order(ByteOrder.BIG_ENDIAN).long
        }
        if (length < 0L || length > 8L * 1024L * 1024L) {
            throw IllegalStateException("Unexpected WebSocket frame size: $length")
        }
        val maskKey = if (masked) readExact(input, 4) else null
        val payload = readExact(input, length.toInt())
        if (maskKey != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }
        return WsFrame(fin, opcode, payload)
    }

    private fun sendWsTextFrame(out: java.io.OutputStream, text: String) {
        sendWsFrame(out, 0x81, text.toByteArray(Charsets.UTF_8))
    }

    private fun sendWsControlFrame(out: java.io.OutputStream, opcode: Int, payload: ByteArray) {
        sendWsFrame(out, 0x80 or (opcode and 0x0F), payload)
        out.flush()
    }

    private fun sendWsFrame(out: java.io.OutputStream, firstByte: Int, payload: ByteArray) {
        val maskKey = ByteArray(4).also { random.nextBytes(it) }
        val n = payload.size
        val header = ByteArrayOutputStream(14)
        header.write(firstByte)
        when {
            n < 126 -> header.write(0x80 or n)
            n < 65536 -> {
                header.write(0x80 or 126)
                header.write((n ushr 8) and 0xFF)
                header.write(n and 0xFF)
            }
            else -> {
                header.write(0x80 or 127)
                val lb = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(n.toLong()).array()
                header.write(lb)
            }
        }
        header.write(maskKey)
        val masked = ByteArray(n)
        for (i in 0 until n) {
            masked[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
        }
        out.write(header.toByteArray())
        out.write(masked)
    }

    // ==================== Edge v2 Sec-MS-GEC Token (CS64 + SHA-256) ====================

    private val SHA256_INITIAL = intArrayOf(
        0x6A09E667, 0xBB67AE85.toInt(), 0x3C6EF372, 0xA54FF53A.toInt(),
        0x510E527F, 0x9B05688C.toInt(), 0x1F83D9AB, 0x5BE0CD19
    )

    private val SHA256_STATE = intArrayOf(
        0xFD9FBEA2.toInt(), 0x91243CE7.toInt(), 0xBE499094.toInt(), 0xCD2E1E0A.toInt(),
        0x6C006F49, 0x04BD35AB, 0xFEB0A7E4.toInt(), 0x03EFFBD2
    )

    private val SHA256_SCHEDULE = intArrayOf(
        0xEB24BF9E.toInt(), 0x1558691F, 0xA0C09EE2.toInt(), 0x0CFA32BA,
        0xA622EE8C.toInt(), 0xD1DD9491.toInt(), 0xC0DD25A0.toInt(), 0xF9E70AB6.toInt(),
        0xF0C31573.toInt(), 0x7058CE4E, 0x7188E606, 0x00E5AB33,
        0xD258B060.toInt(), 0x72766564
    )

    private val SHA256_ROUND_CONSTANTS = intArrayOf(
        0x428A2F98, 0x71374491, 0xB5C0FBCF.toInt(), 0xE9B5DBA5.toInt(),
        0x3956C25B, 0x59F111F1, 0x923F82A4.toInt(), 0xAB1C5ED5.toInt(),
        0xD807AA98.toInt(), 0x12835B01, 0x243185BE, 0x550C7DC3,
        0x72BE5D74, 0x80DEB1FE.toInt(), 0x9BDC06A7.toInt(), 0xC19BF174.toInt(),
        0xE49B69C1.toInt(), 0xEFBE4786.toInt(), 0x0FC19DC6, 0x240CA1CC,
        0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA,
        0x983E5152.toInt(), 0xA831C66D.toInt(), 0xB00327C8.toInt(), 0xBF597FC7.toInt(),
        0xC6E00BF3.toInt(), 0xD5A79147.toInt(), 0x06CA6351, 0x14292967,
        0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13,
        0x650A7354, 0x766A0ABB, 0x81C2C92E.toInt(), 0x92722C85.toInt(),
        0xA2BFE8A1.toInt(), 0xA81A664B.toInt(), 0xC24B8B70.toInt(), 0xC76C51A3.toInt(),
        0xD192E819.toInt(), 0xD6990624.toInt(), 0xF40E3585.toInt(), 0x106AA070,
        0x19A4C116, 0x1E376C08, 0x2748774C, 0x34B0BCB5,
        0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3,
        0x748F82EE, 0x78A5636F, 0x84C87814.toInt(), 0x8CC70208.toInt(),
        0x90BEFFFA.toInt(), 0xA4506CEB.toInt(), 0xBEF9A3F7.toInt(), 0xC67178F2.toInt()
    )

    private const val SHA256_ADJUSTMENT = 0xC9DC06A7.toInt()
    private const val SHA256_SIGMA0_ADJUSTMENT = 0x059C0B80
    private const val SHA256_SIGMA1_ADJUSTMENT = 0x000B92C0

    private val SHA256_BLOCK_CONSTANTS = SHA256_ROUND_CONSTANTS.copyOf().apply {
        this[14] = SHA256_ADJUSTMENT
    }

    private val CS64_COEFF = intArrayOf(
        0xE82E91B1.toInt(), 0x44DE24C6, 0x3BEB65BC, 0xC89C5933.toInt(),
        0x8D1EC211.toInt(), 0x314EF5D5, 0xE92491B1.toInt(), 0xF0A5B9D5.toInt(),
        0x06064CF3, 0xDA79FA60.toInt(), 0xBED20560.toInt(), 0x89F9C9F8.toInt(),
        0x35FA38C6, 0xCB49E3C6.toInt()
    )
    private val CS64_OFF = intArrayOf(
        0xB32700D0.toInt(), 0x88DFF51D.toInt(), 0x29514038, 0xB328CBDF.toInt(),
        0xD405B4D5.toInt(), 0x26E55F3C, 0x607801C6, 0x82B2C1FB.toInt(),
        0xFA51A3DA.toInt(), 0x207CC464, 0x3C3C74F3, 0xD2D14B61.toInt(),
        0xBB04A2C1.toInt(), 0xC5626167.toInt()
    )
    private const val CS64_FACTOR = 0x82893933.toInt()
    private const val CS64_ADJUSTMENT0 = 0xF2F90B1A.toInt()
    private const val CS64_ADJUSTMENT1 = 0x0B1A0000

    private fun rotr(x: Int, n: Int): Int = (x ushr n) or (x shl (32 - n))
    private fun rol16(x: Int): Int = (x shl 16) or (x ushr 16)
    private fun sigma0(x: Int): Int = rotr(x, 7) xor rotr(x, 18) xor (x ushr 3)
    private fun sigma1(x: Int): Int = rotr(x, 17) xor rotr(x, 19) xor (x ushr 10)

    private fun sha256Rounds(state: IntArray, words: IntArray, firstRound: Int = 0): IntArray {
        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        var e = state[4]
        var f = state[5]
        var g = state[6]
        var h = state[7]
        val k = if (firstRound == 14) SHA256_BLOCK_CONSTANTS else SHA256_ROUND_CONSTANTS
        for (i in firstRound until 64) {
            val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
            val ch = g xor (e and (f xor g))
            val t1 = h + s1 + ch + k[i] + words[i]
            val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
            val maj = (a and b) or (c and (a or b))
            val t2 = s0 + maj
            h = g
            g = f
            f = e
            e = d + t1
            d = c
            c = b
            b = a
            a = t1 + t2
        }
        return intArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun expandSchedule(words: IntArray, firstWord: Int = 16) {
        for (i in firstWord until 64) {
            words[i] = sigma1(words[i - 2]) + words[i - 7] + sigma0(words[i - 15]) + words[i - 16]
        }
    }

    private fun sha256Init(first7: ByteArray): IntArray {
        val words = IntArray(64)
        words[14] = ((first7[0].toInt() and 0xFF) shl 16) or
            ((first7[1].toInt() and 0xFF) shl 8) or
            (first7[2].toInt() and 0xFF)
        words[15] = ((first7[3].toInt() and 0xFF) shl 24) or
            ((first7[4].toInt() and 0xFF) shl 16) or
            ((first7[5].toInt() and 0xFF) shl 8) or
            (first7[6].toInt() and 0xFF)
        for (i in 16 until 30) {
            var v = SHA256_SCHEDULE[i - 16]
            if (i - 2 >= 14) {
                v += if (i == 16) sigma1(words[i - 2]) xor SHA256_SIGMA1_ADJUSTMENT else sigma1(words[i - 2])
            }
            if (i - 7 >= 14) {
                v += words[i - 7]
            }
            if (i - 15 >= 14) {
                v += if (i == 29) sigma0(words[i - 15]) xor SHA256_SIGMA0_ADJUSTMENT else sigma0(words[i - 15])
            }
            words[i] = v
        }
        words[30] = sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] +
            SHA256_ADJUSTMENT - SHA256_ROUND_CONSTANTS[14]
        expandSchedule(words, 31)
        val working = sha256Rounds(SHA256_STATE, words, 14)
        return IntArray(8) { idx -> SHA256_INITIAL[idx] + working[idx] }
    }

    private fun sha256Digest(data: ByteArray): ByteArray {
        val totalLen = 57 + data.size
        val zeroPadLen = ((55 - totalLen) % 64 + 64) % 64
        val tail = ByteArrayOutputStream(data.size - 7 + 1 + zeroPadLen + 8)
        tail.write(data, 7, data.size - 7)
        tail.write(0x80)
        repeat(zeroPadLen) { tail.write(0) }
        val bitLen = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(totalLen.toLong() * 8L).array()
        tail.write(bitLen)
        val padded = tail.toByteArray()

        var state = sha256Init(data.copyOfRange(0, 7))
        val words = IntArray(64)
        var offset = 0
        while (offset < padded.size) {
            val bb = ByteBuffer.wrap(padded, offset, 64).order(ByteOrder.BIG_ENDIAN)
            for (i in 0 until 16) words[i] = bb.int
            expandSchedule(words, 16)
            val working = sha256Rounds(state, words, 0)
            state = IntArray(8) { idx -> state[idx] + working[idx] }
            offset += 64
        }
        val out = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        for (w in state) out.putInt(w)
        return out.array()
    }

    private fun wordsLe4Even(data: ByteArray): IntArray {
        val rem = ((-data.size) % 4 + 4) % 4
        val paddedLen = data.size + rem
        if (paddedLen == 0) return IntArray(0)
        val padded = data.copyOf(paddedLen)
        val count = paddedLen / 4
        val finalCount = if (count % 2 == 1) count + 1 else count
        val out = IntArray(finalCount)
        val bb = ByteBuffer.wrap(padded).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) out[i] = bb.int
        return out
    }

    private fun cs64Digest(data: ByteArray, digest: ByteArray): Pair<Int, Int> {
        val dbb = ByteBuffer.wrap(digest).order(ByteOrder.LITTLE_ENDIAN)
        val keyA = dbb.int or 1
        val keyB = dbb.int or 1
        val factorA = keyA * CS64_FACTOR
        val factorB = keyB * CS64_FACTOR

        val prefixed = ByteArray(1 + data.size)
        System.arraycopy(data, 0, prefixed, 1, data.size)
        val extraWords = wordsLe4Even(prefixed)

        val totalCount = CS64_COEFF.size + extraWords.size
        val terms = IntArray(totalCount)
        val offsets = IntArray(totalCount)
        for (i in CS64_COEFF.indices) {
            terms[i] = CS64_COEFF[i] * if (i % 2 == 0) factorA else factorB
            offsets[i] = CS64_OFF[i]
        }
        for (i in extraWords.indices) {
            val w = extraWords[i]
            var term = w * if (i % 2 == 0) keyA else keyB
            var off = rol16(w) * if (i % 2 == 0) 0xEF0569FB.toInt() else 0xC31713DB.toInt()
            if (i == 0) {
                term += CS64_ADJUSTMENT0 * factorA
                off += CS64_ADJUSTMENT1
            }
            terms[CS64_COEFF.size + i] = term
            offsets[CS64_COEFF.size + i] = off
        }

        var swapAcc = 0
        var swapLast = 0
        var state = 0
        var acc = 0
        var i = 0
        while (i < totalCount) {
            val x = terms[i]
            val y = terms[i + 1]
            var t = rol16(offsets[i] + x)
            var q = t * 0x76F50F34
            swapAcc += rol16(q) * 0xC3EFEA97.toInt() + q
            t = rol16(offsets[i + 1] + y)
            q = t * 0x1881CE3C
            swapLast = rol16(q) * 0x35BD1EC9 + q
            swapAcc += swapLast

            state = state * keyA + x
            state = rol16(state) * 0xCF98B111.toInt()
            state = rol16(state) * 0x87085B9F.toInt()
            state = rol16(state) * 0x12CEB96D
            state = rol16(state) * 0x257E1D83
            acc += state
            t = state * keyB + y
            t = rol16(t) * 0xA27416F5.toInt()
            t = rol16(t) * 0xD38396FF.toInt()
            state = rol16(rol16(t) * 0x7C932B89) * 0xBFA49F69.toInt()
            acc += state
            i += 2
        }
        return (swapLast xor state) to (swapAcc xor acc)
    }

    internal fun generateSecMsGecV2(unixSecondsOverride: Long? = null): String {
        val unixSec = unixSecondsOverride ?: (System.currentTimeMillis() / 1000L + clockSkewSeconds)
        var ticks = unixSec + WIN_EPOCH_SEC
        ticks -= ticks % 300L
        val fileTime100ns = ticks * 10_000_000L
        val raw = "${fileTime100ns}$TRUSTED_CLIENT_TOKEN".toByteArray(Charsets.US_ASCII)
        val digest = sha256Digest(raw)
        val (w1, w2) = cs64Digest(raw, digest)
        val cs64Bytes = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(w1).putInt(w2).array()
        val cs64Hex = cs64Bytes.joinToString("") { "%02X".format(it) }
        val shaHex = digest.joinToString("") { "%02X".format(it) }
        return "$cs64Hex-$shaHex"
    }

    private fun generateMuid(): String {
        val bytes = ByteArray(16).also { random.nextBytes(it) }
        return bytes.joinToString("") { "%02X".format(it) }
    }

    private val EDGE_TS_FMT: DateTimeFormatter = DateTimeFormatter
        .ofPattern("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        .withZone(ZoneOffset.UTC)

    private const val WS_ACCEPT_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

    internal fun computeWebSocketAccept(wsKey: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest((wsKey.trim() + WS_ACCEPT_GUID).toByteArray(Charsets.US_ASCII))
        return Base64.getEncoder().encodeToString(digest)
    }

    internal fun parseRfc1123EpochSeconds(rfcDate: String): Long? {
        return try {
            ZonedDateTime.parse(rfcDate.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
        } catch (_: Throwable) {
            null
        }
    }

    private fun currentEdgeTimestamp(): String {
        val epochMs = System.currentTimeMillis() + clockSkewSeconds * 1000L
        return EDGE_TS_FMT.format(Instant.ofEpochMilli(epochMs))
    }

    private fun adjustClockSkewFromDate(rfcDate: String): Boolean {
        val serverSec = parseRfc1123EpochSeconds(rfcDate) ?: return false
        val localSec = System.currentTimeMillis() / 1000L
        val newSkew = serverSec - localSec
        return if (kotlin.math.abs(newSkew - clockSkewSeconds) >= 5L) {
            clockSkewSeconds = newSkew
            true
        } else {
            false
        }
    }

    private fun sanitizeText(raw: String): String =
        TextSanitizer.cleanForSpeech(raw, maxLength = 500)

    internal fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
