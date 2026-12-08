package io.github.mflac2mp3

import java.util.Base64
import kotlin.math.abs
import kotlin.math.tan

/**
 * QQ 音乐 QMC 解密核心（纯 Kotlin，无 Android 依赖，可在 JVM 单测）。
 *
 * 算法移植自 dylan121322/qqmusic-decrypt（AGPL-3.0），
 * 原始逆向来自 unlock-music 社区。
 */
object Qmc {

    const val M32 = 0xFFFFFFFFL
    private const val TEA_DELTA = 0x9E3779B9L
    private const val TEA_ROUNDS = 16
    private const val FIRST_SEGMENT = 0x80
    private const val SEGMENT_SIZE = 0x1400

    private val ENCV2_PREFIX = "QQMusic EncV2,Key:".toByteArray(Charsets.US_ASCII)
    private val ENCV2_K1 = "386ZJY!@#*\$%^&)(".toByteArray(Charsets.US_ASCII)
    private val ENCV2_K2 = "**#!(#\$%&^a1cZ,T".toByteArray(Charsets.US_ASCII)

    private val STATIC_BOX: ByteArray = hex(
        "77483273DEF2C0C895EC30B251C3E1A0" +
        "9EE69DCFFA7F14D1CEB8DCC34A6793D6" +
        "28C29170CA8DA2A4F00861907E6FA2E0" +
        "EBAE3EB667C792F491B5F66C5E8440F7" +
        "F31B027FD5AB418928F425CC5211AD43" +
        "68A6418B84B5FF2C924A26D8476A7C95" +
        "61CCE6CBBB3F47588975C375A1D9AFCC" +
        "087317DCAA9AA21641D8A206C68BFC66" +
        "349FCF1823A00A74E72B277092E9AF37" +
        "E68CA7BC62659CC208C988B3F343AC74" +
        "2C0FD4AFA1C30164954E489FF4357895" +
        "7A39D66AA06D40E84FA8EF111DF31B3F" +
        "3F07DD6F5B193019FBEF0E37F00ECD16" +
        "49FE5347131ABDA4F14019600EED6809" +
        "065F4DCF3D1AFE2077E4D9DAF9A42B76" +
        "1C71DB00BCFD0C6CA547F7F600794A11"
    )

    open class QmcException(message: String) : Exception(message)
    class TeaException(message: String) : QmcException(message)

    // ---------------------------------------------------------------- TEA

    private fun hex(s: String): ByteArray {
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            out[i] = ((Character.digit(s[i * 2], 16) shl 4) or Character.digit(s[i * 2 + 1], 16)).toByte()
        }
        return out
    }

    private fun keyInts(key: ByteArray): LongArray {
        if (key.size != 16) throw TeaException("TEA 密钥必须 16 字节，实际 ${key.size}")
        return LongArray(4) { i ->
            ((key[i * 4].toLong() and 0xFF) shl 24) or
                ((key[i * 4 + 1].toLong() and 0xFF) shl 16) or
                ((key[i * 4 + 2].toLong() and 0xFF) shl 8) or
                (key[i * 4 + 3].toLong() and 0xFF)
        }
    }

    private fun teaEncryptBlock(block: Long, k: LongArray): Long {
        var y = (block ushr 32) and M32
        var z = block and M32
        var sum = 0L
        repeat(TEA_ROUNDS) {
            sum = (sum + TEA_DELTA) and M32
            y = (y + ((((z shl 4) + k[0]) and M32) xor ((z + sum) and M32) xor ((z ushr 5) + k[1]))) and M32
            z = (z + ((((y shl 4) + k[2]) and M32) xor ((y + sum) and M32) xor ((y ushr 5) + k[3]))) and M32
        }
        return (y shl 32) or z
    }

    private fun teaDecryptBlock(block: Long, k: LongArray): Long {
        var y = (block ushr 32) and M32
        var z = block and M32
        var sum = (TEA_DELTA * TEA_ROUNDS) and M32
        repeat(TEA_ROUNDS) {
            z = (z - ((((y shl 4) + k[2]) and M32) xor ((y + sum) and M32) xor ((y ushr 5) + k[3]))) and M32
            y = (y - ((((z shl 4) + k[0]) and M32) xor ((z + sum) and M32) xor ((z ushr 5) + k[1]))) and M32
            sum = (sum - TEA_DELTA) and M32
        }
        return (y shl 32) or z
    }

    private fun readU64BE(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return v
    }

    private fun writeU64BE(b: ByteArray, off: Int, v: Long) {
        for (i in 0 until 8) b[off + i] = ((v ushr (56 - i * 8)) and 0xFF).toByte()
    }

    /** 腾讯 TEA CBC 解密：PadLen(1)+Padding+Salt(2)+Body+Zero(7) 帧。 */
    fun teaDecrypt(cipher: ByteArray, key: ByteArray): ByteArray {
        if (cipher.size < 16 || cipher.size % 8 != 0) {
            throw TeaException("非法 TEA 密文长度: ${cipher.size}")
        }
        val k = keyInts(key)
        val plain = ByteArray(cipher.size)
        var iv1 = 0L
        var iv2 = 0L
        var i = 0
        while (i < cipher.size) {
            val c = readU64BE(cipher, i)
            val d = teaDecryptBlock(c xor iv2, k)
            writeU64BE(plain, i, d xor iv1)
            iv1 = c
            iv2 = d
            i += 8
        }
        val pad = plain[0].toInt() and 0x7
        val start = 1 + pad + 2
        val end = plain.size - 7
        if (end < start) throw TeaException("TEA 帧过短")
        for (j in end until plain.size) {
            if (plain[j].toInt() != 0) throw TeaException("TEA zero-check 失败（密钥错误或数据损坏）")
        }
        return plain.copyOfRange(start, end)
    }

    private fun simpleMakeKey(seed: Int, n: Int): ByteArray =
        ByteArray(n) { i -> (abs(tan(seed + i * 0.1)) * 100.0).toInt().and(0xFF).toByte() }

    private fun deriveTeaKey(header: ByteArray): ByteArray {
        val smk = simpleMakeKey(106, 8)
        val out = ByteArray(16)
        for (i in 0 until 16) {
            out[i] = if (i % 2 == 0) smk[i / 2] else header[i / 2]
        }
        return out
    }

    /** ekey（base64）→ QMC2 流密钥。支持 EncV2 双包装 / EncV1 / 原生。 */
    fun parseEkey(ekey: String): ByteArray {
        val s = ekey.trim { it <= ' ' || it == '\u0000' }
        if (s.isEmpty()) throw QmcException("ekey 为空")
        var raw = try {
            Base64.getDecoder().decode(s)
        } catch (e: IllegalArgumentException) {
            throw QmcException("ekey base64 解码失败: ${e.message}")
        }
        if (raw.size >= ENCV2_PREFIX.size && raw.copyOfRange(0, ENCV2_PREFIX.size).contentEquals(ENCV2_PREFIX)) {
            val blob = raw.copyOfRange(ENCV2_PREFIX.size, raw.size)
            val stage1 = teaDecrypt(blob, ENCV2_K1)
            val stage2 = teaDecrypt(stage1, ENCV2_K2)
            raw = Base64.getDecoder().decode(stage2)
        }
        if (raw.size < 8) throw QmcException("解码后密钥过短: ${raw.size} 字节")
        val header = raw.copyOfRange(0, 8)
        val body = raw.copyOfRange(8, raw.size)
        if (body.isEmpty()) return header
        return try {
            header + teaDecrypt(body, deriveTeaKey(header))
        } catch (e: TeaException) {
            raw // 可能本来就是原生密钥
        }
    }

    // ------------------------------------------------------------- ciphers

    private fun rot8(v: Int, i: Int): Int {
        val r = (i + 4) % 8
        return ((v shl r) or (v ushr r)) and 0xFF
    }

    class MapCipher(private val key: ByteArray) {
        private val n = key.size
        fun decrypt(buf: ByteArray, offset0: Int) {
            var off = offset0.toLong()
            for (i in buf.indices) {
                var o = off
                if (o > 0x7FFF) o %= 0x7FFF
                val idx = ((o * o + 71214) % n).toInt()
                val k = key[idx].toInt() and 0xFF
                buf[i] = (buf[i].toInt() xor rot8(k, idx and 0x7)).toByte()
                off++
            }
        }
    }

    class Rc4Cipher(private val key: ByteArray) {
        private val n = key.size
        private val s0: ByteArray = ByteArray(n) { (it and 0xFF).toByte() }
        private val hash: Long

        init {
            var j = 0
            for (i in 0 until n) {
                j = ((s0[i].toInt() and 0xFF) + j + (key[i % n].toInt() and 0xFF)) % n
                val t = s0[i]; s0[i] = s0[j]; s0[j] = t
            }
            var h = 1L
            for (b in key) {
                val v = b.toInt() and 0xFF
                if (v == 0) continue
                val nh = (h * v) and M32
                if (nh == 0L || nh <= h) break
                h = nh
            }
            hash = h
        }

        private fun segKey(segId: Int, seed: Int): Long {
            val div = (segId + 1).toLong() * seed
            if (div == 0L) return 0L // Python: inf → float(2^64) → int(...) & 0x1FF == 0
            val v = hash.toDouble() / div.toDouble() * 100.0
            return v.toLong()
        }

        fun decrypt(buf: ByteArray, offset0: Int) {
            var i = 0
            var off = offset0
            val total = buf.size

            if (off < FIRST_SEGMENT) {
                val cnt = minOf(total, FIRST_SEGMENT - off)
                repeat(cnt) {
                    val k1 = key[off % n].toInt() and 0xFF
                    val k2 = Math.floorMod(segKey(off, k1), n.toLong()).toInt()
                    buf[i] = (buf[i].toInt() xor (key[k2].toInt() and 0xFF)).toByte()
                    off++; i++
                }
            }
            while (i < total) {
                val segId = off / SEGMENT_SIZE
                val segSmall = (segId and 0x1FF) % n
                val skip = (segKey(segId, key[segSmall].toInt() and 0xFF) and 0x1FF).toInt() +
                    (off % SEGMENT_SIZE)
                val s = s0.copyOf()
                var j = 0
                var k = 0
                repeat(skip) {
                    j = (j + 1) % n
                    k = ((s[j].toInt() and 0xFF) + k) % n
                    val t = s[j]; s[j] = s[k]; s[k] = t
                }
                val cnt = minOf(total - i, SEGMENT_SIZE - (off % SEGMENT_SIZE))
                repeat(cnt) {
                    j = (j + 1) % n
                    k = ((s[j].toInt() and 0xFF) + k) % n
                    val t = s[j]; s[j] = s[k]; s[k] = t
                    val x = (s[j].toInt() and 0xFF) + (s[k].toInt() and 0xFF)
                    buf[i] = (buf[i].toInt() xor (s[x % n].toInt() and 0xFF)).toByte()
                    i++; off++
                }
            }
        }
    }

    class StaticCipher {
        fun decrypt(buf: ByteArray, offset0: Int) {
            var off = offset0.toLong()
            for (i in buf.indices) {
                var o = off
                if (o > 0x7FFF) o %= 0x7FFF
                buf[i] = (buf[i].toInt() xor (STATIC_BOX[((o * o + 27) and 0xFF).toInt()].toInt() and 0xFF)).toByte()
                off++
            }
        }
    }

    fun cipherFor(key: ByteArray): Any = if (key.size > 300) Rc4Cipher(key) else MapCipher(key)

    fun qmc2Decrypt(data: ByteArray, key: ByteArray): ByteArray {
        val buf = data.copyOf()
        when (val c = cipherFor(key)) {
            is Rc4Cipher -> c.decrypt(buf, 0)
            is MapCipher -> c.decrypt(buf, 0)
        }
        return buf
    }

    // ------------------------------------------------------------- parsers

    data class FileInfo(
        val kind: String,          // musicex / qtag / v1 / static / cache / win_cache
        val audioLen: Long,
        val ext: String,
        val ekey: String? = null,
        val songId: Long? = null,
        val mediaMid: String? = null,
        val apiFileName: String? = null,
        val sealed: Boolean = false,
    ) {
        /** 能否离线解密（密钥是否在文件里） */
        val offlineCapable: Boolean get() = when (kind) {
            "qtag", "v1", "static" -> true
            else -> false
        }
    }

    private fun u32le(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24)

    private fun u32be(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    private fun utf16le(b: ByteArray, off: Int, maxLen: Int): String {
        val sb = StringBuilder()
        val end = minOf(off + maxLen, b.size)
        var i = off
        while (i + 1 < end) {
            val c = ((b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8))
            if (c == 0) break
            sb.append(c.toChar())
            i += 2
        }
        return sb.toString()
    }

    private fun endsWith(b: ByteArray, suffix: ByteArray): Boolean {
        if (b.size < suffix.size) return false
        for (i in suffix.indices) {
            if (b[b.size - suffix.size + i] != suffix[i]) return false
        }
        return true
    }

    private fun parseMusicex(data: ByteArray): FileInfo? {
        if (data.size < 16 || !endsWith(data, byteArrayOf(0x6d, 0x75, 0x73, 0x69, 0x63, 0x65, 0x78, 0x00))) return null
        val footerSize = u32le(data, data.size - 16)
        val version = u32le(data, data.size - 12)
        if (version != 1L || footerSize < 16 || footerSize > data.size) {
            throw QmcException("musicex footer 异常: size=0x${footerSize.toString(16)} version=$version")
        }
        val f = (data.size - footerSize).toInt()
        val songId = u32le(data, f)
        val mid = utf16le(data, f + 0x0C, 60)
        val name = utf16le(data, f + 0x48, 68)
        if (mid.isEmpty() || name.isEmpty()) throw QmcException("musicex footer 缺少 media_mid/filename")
        return FileInfo("musicex", data.size - footerSize, ".musicex", songId = songId,
            mediaMid = mid, apiFileName = name, sealed = true)
    }

    private fun parseQtag(data: ByteArray): FileInfo? {
        if (!endsWith(data, "QTag".toByteArray(Charsets.US_ASCII))) return null
        val keySize = u32be(data, data.size - 8)
        val audioLen = data.size - keySize - 8
        if (audioLen <= 0 || audioLen + keySize + 8 > data.size) throw QmcException("QTag 尾部长度字段非法")
        val raw = data.copyOfRange(audioLen.toInt(), data.size - 8)
        val parts = String(raw, Charsets.ISO_8859_1).split(",", limit = 3)
        if (parts.size < 3) throw QmcException("QTag 元数据缺逗号分段")
        val songId = parts[1].toLongOrNull()
        return FileInfo("qtag", audioLen, ".qtag", ekey = parts[0], songId = songId)
    }

    private fun parseV1(data: ByteArray): FileInfo? {
        val keySize = u32le(data, data.size - 4)
        if (keySize <= 0 || keySize > 0x400) return null
        val audioLen = data.size - keySize - 4
        if (audioLen <= 0) throw QmcException("V1 尾部 key 长度非法")
        val ekey = String(data.copyOfRange(audioLen.toInt(), data.size - 4), Charsets.UTF_8)
        return FileInfo("v1", audioLen, ".v1", ekey = ekey)
    }

    private val LEGACY = setOf(
        ".qmc0", ".qmc2", ".qmc3", ".qmc4", ".qmc6", ".qmc8", ".qmcflac", ".qmcogg",
        ".tkm", ".bkcmp3", ".bkcm4a", ".bkcflac", ".bkcwav", ".bkcape", ".bkcogg", ".bkcwma"
    )
    private val MGG_MFLAC = setOf(".mflac", ".mgg", ".mflac0", ".mgg0", ".mgg1", ".mggl", ".mmp4")

    fun parseFile(data: ByteArray, path: String): FileInfo {
        val ext = path.substringAfterLast('.', "").lowercase().let { if (it.isEmpty()) "" else ".$it" }
        parseMusicex(data)?.let { return it.copy(ext = ext) }
        parseQtag(data)?.let { return it.copy(ext = ext) }
        parseV1(data)?.let { return it.copy(ext = ext) }
        if (ext in MGG_MFLAC) return FileInfo("cache", data.size.toLong(), ext, sealed = true)
        if (ext in LEGACY) return FileInfo("static", data.size.toLong(), ext)
        throw QmcException("不支持的后缀: $ext")
    }

    /** 只凭文件尾部若干字节推断类型（用于列表快速标记）。 */
    fun peekKind(tail: ByteArray): String = when {
        endsWith(tail, byteArrayOf(0x6d, 0x75, 0x73, 0x69, 0x63, 0x65, 0x78, 0x00)) -> "需密钥"
        endsWith(tail, "QTag".toByteArray(Charsets.US_ASCII)) -> "可离线"
        tail.size >= 4 && run {
            val n = u32le(tail, tail.size - 4)
            n in 1..0x400
        } -> "可离线"
        else -> "未知"
    }

    fun sniff(data: ByteArray): String? {
        if (data.size < 12) return null
        return when {
            data.copyOfRange(0, 4).contentEquals("OggS".toByteArray(Charsets.US_ASCII)) -> ".ogg"
            data.copyOfRange(0, 4).contentEquals("fLaC".toByteArray(Charsets.US_ASCII)) -> ".flac"
            data[0] == 'I'.code.toByte() && data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte() -> ".mp3"
            (data[0].toInt() and 0xFF) == 0xFF && ((data[1].toInt() and 0xE0) == 0xE0) -> ".mp3"
            data.copyOfRange(4, 8).contentEquals("ftyp".toByteArray(Charsets.US_ASCII)) -> ".m4a"
            data.copyOfRange(0, 4).contentEquals("RIFF".toByteArray(Charsets.US_ASCII)) -> ".wav"
            else -> null
        }
    }

    /** 完整解密：返回 (音频字节, 建议后缀)。 */
    fun decrypt(data: ByteArray, info: FileInfo): Pair<ByteArray, String> {
        val audioLen = info.audioLen.toInt()
        val body = data.copyOfRange(0, audioLen)
        val out = when (info.kind) {
            "qtag", "v1" -> {
                val ek = info.ekey ?: throw QmcException("缺少 ekey")
                qmc2Decrypt(body, parseEkey(ek))
            }
            "static" -> {
                StaticCipher().decrypt(body, 0)
                body
            }
            else -> throw QmcException("该文件未内嵌密钥，需要账号 ekey 或 root 密钥库")
        }
        val ext = sniff(out) ?: ".bin"
        return out to ext
    }
}
