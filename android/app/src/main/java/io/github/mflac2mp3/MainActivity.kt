package io.github.mflac2mp3

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.RandomAccessFile

class MainActivity : AppCompatActivity() {

    private val items = mutableListOf<EncFile>()
    private lateinit var adapter: FileAdapter
    private lateinit var list: RecyclerView
    private lateinit var tvHint: android.widget.TextView
    private lateinit var tvEmpty: android.widget.TextView
    private lateinit var tvCount: android.widget.TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var cbAll: MaterialCheckBox
    private var converting = false

    private val pickDir = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
        loadFromTree(uri)
    }

    private val storagePerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) doAutoScan() else askStorage()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        list = findViewById(R.id.list)
        tvHint = findViewById(R.id.tvHint)
        tvEmpty = findViewById(R.id.tvEmpty)
        tvCount = findViewById(R.id.tvCount)
        progress = findViewById(R.id.progress)
        cbAll = findViewById(R.id.cbAll)

        adapter = FileAdapter(items) { item, checked -> item.selected = checked; updateCount() }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        findViewById<MaterialButton>(R.id.btnScan).setOnClickListener { startScan() }
        findViewById<MaterialButton>(R.id.btnPick).setOnClickListener { pickDir.launch(null) }
        findViewById<MaterialButton>(R.id.btnConvert).setOnClickListener { convertSelected() }
        cbAll.setOnCheckedChangeListener { _, checked ->
            items.forEach { it.selected = checked }
            adapter.notifyDataSetChanged()
            updateCount()
        }

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        uri ?: return
        val name = queryName(uri) ?: "shared_file"
        if (!Scanner.isTarget(name)) {
            toast("不支持的文件类型：$name")
            return
        }
        val size = querySize(uri)
        addItems(listOf(EncFile(name, size, uri = uri, relPath = "分享")))
        tvHint.text = "已加入：$name"
    }

    private fun queryName(uri: Uri): String? =
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) c.getString(idx) else null
            } else null
        }

    private fun querySize(uri: Uri): Long =
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (idx >= 0) c.getLong(idx) else 0L
            } else 0L
        } ?: 0L

    private fun startScan() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (Environment.isExternalStorageManager()) doAutoScan() else askStorage()
        } else {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) doAutoScan() else storagePerm.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun askStorage() {
        val msg = "自动扫描需要“所有文件访问权限”，用来在 qqmusic / Download / Music 等目录里找加密文件。\n\n" +
            "不想授权的话，也可以用“选择文件夹”，只授权某个目录。"
        MaterialAlertDialogBuilder(this)
            .setTitle("需要文件访问权限")
            .setMessage(msg)
            .setPositiveButton("去授权") { _, _ ->
                val intent = if (Build.VERSION.SDK_INT >= 30) {
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                }
                startActivity(intent)
            }
            .setNeutralButton("选择文件夹") { _, _ -> pickDir.launch(null) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun doAutoScan() {
        tvHint.text = "扫描中…"
        lifecycleScope.launch {
            val (found, notes) = withContext(Dispatchers.IO) { Scanner.scanRoots() }
            addItems(found)
            tvHint.text = if (found.isEmpty()) notes.joinToString("；") else "自动扫描：找到 ${found.size} 个文件"
        }
    }

    private fun loadFromTree(uri: Uri) {
        tvHint.text = "扫描中…"
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) { Scanner.scanTree(this@MainActivity, uri) }
            addItems(found)
            tvHint.text = "文件夹扫描：找到 ${found.size} 个文件"
        }
    }

    private fun addItems(newItems: List<EncFile>) {
        val existing = items.map { it.key }.toSet()
        var added = 0
        for (it in newItems) {
            if (it.key !in existing && items.none { e -> e.key == it.key }) {
                items += it
                added++
            }
        }
        adapter.notifyDataSetChanged()
        tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        updateCount()
        if (added > 0) peekHints(items.takeLast(added))
    }

    /** 读文件尾部，标记“可离线 / 需密钥”。 */
    private fun peekHints(targets: List<EncFile>) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                for (item in targets) {
                    val f = item.file ?: continue
                    try {
                        RandomAccessFile(f, "r").use { raf ->
                            val len = minOf(8192L, raf.length())
                            if (len <= 0) return@use
                            val buf = ByteArray(len.toInt())
                            raf.seek(raf.length() - len)
                            raf.readFully(buf)
                            item.hint = Qmc.peekKind(buf)
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            adapter.notifyDataSetChanged()
        }
    }

    private fun updateCount() {
        val sel = items.count { it.selected }
        tvCount.text = "已选 $sel / 共 ${items.size}"
    }

    private fun convertSelected() {
        if (converting) return
        val chosen = items.filter { it.selected }
        if (chosen.isEmpty()) {
            toast("先选几个文件")
            return
        }
        converting = true
        progress.visibility = View.VISIBLE
        progress.max = chosen.size
        progress.progress = 0
        val results = mutableListOf<Pair<EncFile, Converter.Result>>()
        lifecycleScope.launch {
            for ((idx, item) in chosen.withIndex()) {
                val r = withContext(Dispatchers.IO) { Converter.convert(this@MainActivity, item) }
                results += item to r
                progress.progress = idx + 1
                tvHint.text = "转换中 ${idx + 1}/${chosen.size}：${item.displayName}"
            }
            converting = false
            progress.visibility = View.GONE
            showSummary(results)
        }
    }

    private fun showSummary(results: List<Pair<EncFile, Converter.Result>>) {
        val ok = results.count { it.second.ok }
        val fail = results.size - ok
        val detail = results.filter { !it.second.ok }
            .take(6)
            .joinToString("\n") { "· ${it.first.displayName}\n  ${it.second.message}" }
        val msg = buildString {
            append("成功 $ok 个")
            if (fail > 0) append("，失败 $fail 个")
            append("\n\n输出目录：Music/QQMusicDecrypted")
            if (detail.isNotEmpty()) append("\n\n").append(detail)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("转换完成")
            .setMessage(msg)
            .setPositiveButton("好", null)
            .show()
        tvHint.text = "完成：成功 $ok / 失败 $fail"
        items.forEach { if (it.selected) it.selected = false }
        adapter.notifyDataSetChanged()
        cbAll.isChecked = false
        updateCount()
    }

    private fun toast(s: String) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()
    }
}
