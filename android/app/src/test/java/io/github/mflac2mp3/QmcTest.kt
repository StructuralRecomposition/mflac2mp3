package io.github.mflac2mp3

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.Base64

class QmcTest {

    private fun md5(b: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

    private fun u32be(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte(),
    )

    @Test
    fun sniffDetectsFormats() {
        assertEquals(".flac", Qmc.sniff("fLaC000000000000".toByteArray()))
        assertEquals(".ogg", Qmc.sniff("OggS000000000000".toByteArray()))
        assertEquals(".mp3", Qmc.sniff("ID3\u0004\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray()))
        assertEquals(".m4a", Qmc.sniff(byteArrayOf(0, 0, 0, 0) + "ftypM4A 0000".toByteArray()))
    }

    @Test
    fun qtagRoundTripBothCiphers() {
        val plain = ByteArray(300_000) { ((it * 31 + 7) and 0xFF).toByte() }
        "fLaC".toByteArray().copyInto(plain)

        for (klen in intArrayOf(200, 512)) {
            val key = ByteArray(klen) { ((it * 37 + 11) and 0xFF).toByte() }
            val ek = Base64.getEncoder().encodeToString(key)
            assertArrayEquals("parseEkey 应还原原始密钥 (klen=$klen)", key, Qmc.parseEkey(ek))

            val enc = Qmc.qmc2Decrypt(plain, key)
            val footer = (ek + ",123456,2").toByteArray()
            val blob = enc + footer + u32be(footer.size) + "QTag".toByteArray()

            val info = Qmc.parseFile(blob, "song.mflac")
            assertEquals("qtag", info.kind)
            assertTrue(info.offlineCapable)
            assertEquals("123456", info.songId.toString())

            val (out, ext) = Qmc.decrypt(blob, info)
            assertArrayEquals("解密结果应与原文一致 (klen=$klen)", plain, out)
            assertEquals(".flac", ext)
        }
    }

    @Test
    fun musicexFooterIsDetectedAsSealed() {
        val audio = ByteArray(64) { 0x11 }
        // 真实布局：192 字节 footer = [songId..][0xAC flag][0xB0 size][0xB4 ver][0xB8 magic]
        val footer = ByteArray(0xC0)
        footer[0] = 0x00; footer[1] = 0xAF.toByte(); footer[2] = 0x04; footer[3] = 0x00
        "004Ba7Yf4S1glA".forEachIndexed { i, c -> footer[0x0C + i * 2] = c.code.toByte() }
        "F0M0x.mflac".forEachIndexed { i, c -> footer[0x48 + i * 2] = c.code.toByte() }
        footer[0xAC] = 1
        footer[0xB0] = 0xC0.toByte()
        footer[0xB4] = 1
        "musicex\u0000".toByteArray().copyInto(footer, 0xB8)
        val blob = audio + footer
        val info = Qmc.parseFile(blob, "song.mflac")
        assertEquals("musicex", info.kind)
        assertEquals(306944L, info.songId)
        assertEquals("004Ba7Yf4S1glA", info.mediaMid)
        assertTrue(!info.offlineCapable)
        // 不该声称能解密
        assertTrue(runCatching { Qmc.decrypt(blob, info) }.isFailure)
    }

    /**
     * 真实样本校验：设置 VEC_DIR 指向包含 musicex.mflac / ekey.txt / qtag_*.mflac 的目录。
     * 未设置时自动跳过（CI 默认跳过，避免提交真实 ekey）。
     */
    @Test
    fun realVectorsIfPresent() {
        val dir = System.getenv("VEC_DIR")?.let(::File) ?: return
        if (!dir.isDirectory) return

        val music = File(dir, "musicex.mflac")
        if (music.exists()) {
            val data = music.readBytes()
            val info = Qmc.parseFile(data, music.name)
            assertEquals("musicex", info.kind)
            val ekey = File(dir, "ekey.txt").readText().trim()
            val plain = Qmc.qmc2Decrypt(
                data.copyOfRange(0, info.audioLen.toInt()),
                Qmc.parseEkey(ekey),
            )
            assertEquals("fLaC", String(plain, 0, 4, Charsets.US_ASCII))
            assertEquals("a072385688b2ae91fa7844fe6d6b5555", md5(plain))
        }

        for (name in listOf("qtag_map", "qtag_rc4")) {
            val f = File(dir, "$name.mflac")
            if (!f.exists()) continue
            val data = f.readBytes()
            val info = Qmc.parseFile(data, f.name)
            val (out, ext) = Qmc.decrypt(data, info)
            assertEquals(".flac", ext)
            assertEquals("71cc7584969ee5be69ed5cdc31318bd5", md5(out))
        }
    }
}
