package io.github.mflac2mp3

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

object Converter {

    data class Result(val ok: Boolean, val output: String, val message: String)

    private fun mimeFor(ext: String): String = when (ext) {
        ".flac" -> "audio/flac"
        ".ogg" -> "audio/ogg"
        ".mp3" -> "audio/mpeg"
        ".m4a" -> "audio/mp4"
        ".wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

    fun outputName(srcName: String, ext: String): String {
        val base = srcName.substringBeforeLast('.', srcName).trim().trimEnd('.')
        return base + ext
    }

    fun convert(ctx: Context, item: EncFile): Result {
        val bytes = try {
            item.readBytes(ctx)
        } catch (e: Exception) {
            return Result(false, "", "读取失败：${e.message}")
        }
        val info = try {
            Qmc.parseFile(bytes, item.displayName)
        } catch (e: Exception) {
            return Result(false, "", "格式识别失败：${e.message}")
        }
        if (!info.offlineCapable) {
            return Result(false, "", "文件未内嵌密钥（musicex 新版），请用电脑端 mflac2mp3 转换")
        }
        val (audio, ext) = try {
            Qmc.decrypt(bytes, info)
        } catch (e: Exception) {
            return Result(false, "", "解密失败：${e.message}")
        }
        val name = outputName(item.displayName, ext)
        return try {
            val saved = save(ctx, name, mimeFor(ext), audio)
            Result(true, saved, "OK")
        } catch (e: Exception) {
            Result(false, "", "写入失败：${e.message}")
        }
    }

    private fun save(ctx: Context, name: String, mime: String, data: ByteArray): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/QQMusicDecrypted")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore 插入失败")
            try {
                resolver.openOutputStream(uri)?.use { it.write(data) }
                    ?: throw IllegalStateException("无法打开输出流")
                val done = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                return uri.toString()
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "QQMusicDecrypted")
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建输出目录")
        var target = File(dir, name)
        var i = 1
        while (target.exists()) {
            target = File(dir, "${name.substringBeforeLast('.')} (${i++}).${name.substringAfterLast('.')}")
        }
        target.writeBytes(data)
        return target.absolutePath
    }
}
