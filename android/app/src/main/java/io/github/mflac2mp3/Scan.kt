package io.github.mflac2mp3

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import java.io.File

data class EncFile(
    val displayName: String,
    val size: Long,
    val file: File? = null,
    val uri: Uri? = null,
    val relPath: String = "",
    var info: Qmc.FileInfo? = null,
    var hint: String? = null,
    var error: String? = null,
    var selected: Boolean = false,
) {
    val key: String get() = uri?.toString() ?: file?.absolutePath ?: displayName

    fun readBytes(ctx: Context): ByteArray {
        file?.let { return it.readBytes() }
        uri?.let { u ->
            ctx.contentResolver.openInputStream(u)?.use { return it.readBytes() }
                ?: throw Qmc.QmcException("无法读取文件")
        }
        throw Qmc.QmcException("无效的文件来源")
    }
}

object Scanner {
    private val EXTS = setOf(
        "mflac", "mgg", "mflac0", "mgg0", "mgg1", "mggl", "mmp4",
        "qmc0", "qmc2", "qmc3", "qmc4", "qmc6", "qmc8", "qmcflac", "qmcogg",
        "tkm", "bkcmp3", "bkcm4a", "bkcflac", "bkcwav", "bkcape", "bkcogg", "bkcwma",
    )

    fun isTarget(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in EXTS
    }

    /** 常见的 QQ 音乐 / 下载目录。 */
    fun defaultRoots(): List<File> {
        val sdcard = Environment.getExternalStorageDirectory()
        return listOf(
            File(sdcard, "qqmusic"),
            File(sdcard, "QQMusic"),
            File(sdcard, "Music/qqmusic"),
            File(sdcard, "Download"),
            File(sdcard, "Music"),
            File(sdcard, "Android/data/com.tencent.qqmusic"),
        ).filter { it.isDirectory }
    }

    fun scanFile(file: File, depth: Int = 0, out: MutableList<EncFile> = mutableListOf(), max: Int = 3000): List<EncFile> {
        if (out.size >= max || depth > 8) return out
        if (file.isDirectory) {
            file.listFiles()?.forEach { scanFile(it, depth + 1, out, max) }
        } else if (isTarget(file.name) && file.length() > 0) {
            out += EncFile(file.name, file.length(), file = file, relPath = file.parent ?: "")
        }
        return out
    }

    fun scanRoots(): Pair<List<EncFile>, List<String>> {
        val found = mutableListOf<EncFile>()
        val notes = mutableListOf<String>()
        for (root in defaultRoots()) {
            try {
                scanFile(root, out = found)
                notes += "${root.absolutePath}（可读）"
            } catch (e: Exception) {
                notes += "${root.absolutePath}（不可读：${e.message}）"
            }
        }
        return found to notes
    }

    fun scanTree(ctx: Context, treeUri: Uri, max: Int = 3000): List<EncFile> {
        val root = DocumentFile.fromTreeUri(ctx, treeUri) ?: return emptyList()
        val out = mutableListOf<EncFile>()
        fun walk(doc: DocumentFile, depth: Int) {
            if (out.size >= max || depth > 10) return
            for (child in doc.listFiles()) {
                if (child.isDirectory) {
                    walk(child, depth + 1)
                } else if (isTarget(child.name ?: "") && (child.length() > 0)) {
                    out += EncFile(
                        child.name ?: "unknown",
                        child.length(),
                        uri = child.uri,
                        relPath = doc.name ?: "",
                    )
                }
            }
        }
        walk(root, 0)
        return out
    }
}
