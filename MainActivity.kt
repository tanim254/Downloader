package com.taslim.videodownloader

import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var urlInput: EditText
    private lateinit var btnPaste: Button
    private lateinit var btnClear: Button
    private lateinit var btnDownload: Button
    private lateinit var btnUpdate: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        urlInput = findViewById(R.id.urlInput)
        btnPaste = findViewById(R.id.btnPaste)
        btnClear = findViewById(R.id.btnClear)
        btnDownload = findViewById(R.id.btnDownload)
        btnUpdate = findViewById(R.id.btnUpdate)
        progressBar = findViewById(R.id.progressBar)
        statusText = findViewById(R.id.statusText)

        btnPaste.setOnClickListener { pasteFromClipboard() }
        btnClear.setOnClickListener { urlInput.setText("") }
        btnDownload.setOnClickListener { startDownload() }
        btnUpdate.setOnClickListener { updateEngine() }

        App.initError?.let { status("⚠️ ইঞ্জিন চালু হয়নি: $it") }

        handleIncomingIntent(intent)
        showAgeGateIfNeeded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    // অন্য অ্যাপ (YouTube, Facebook ইত্যাদি) থেকে Share করলে লিঙ্ক এখানে আসবে
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            extractUrl(shared)?.let { urlInput.setText(it) }
        }
    }

    private fun showAgeGateIfNeeded() {
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (prefs.getBoolean("age_ok", false)) return
        AlertDialog.Builder(this)
            .setTitle(R.string.age_title)
            .setMessage(R.string.age_message)
            .setCancelable(false)
            .setPositiveButton(R.string.age_yes) { _, _ ->
                prefs.edit().putBoolean("age_ok", true).apply()
            }
            .setNegativeButton(R.string.age_no) { _, _ -> finish() }
            .show()
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()
        val url = text?.let { extractUrl(it) }
        if (url != null) {
            urlInput.setText(url)
        } else {
            Toast.makeText(this, R.string.no_link_in_clipboard, Toast.LENGTH_SHORT).show()
        }
    }

    private fun extractUrl(text: String): String? =
        Regex("https?://\\S+").find(text)?.value

    private fun startDownload() {
        val url = extractUrl(urlInput.text.toString())
        if (url == null) {
            Toast.makeText(this, R.string.invalid_link, Toast.LENGTH_SHORT).show()
            return
        }
        setBusy(true)
        progressBar.progress = 0
        status(getString(R.string.searching))

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { downloadAndSave(url) } }
            setBusy(false)
            result.onSuccess { name ->
                progressBar.progress = 100
                status("✅ ডাউনলোড শেষ: $name\n\nগ্যালারি বা ফাইল ম্যানেজারে Movies/VideoDownloader ফোল্ডারে পাবেন।")
            }.onFailure { e ->
                status("❌ ডাউনলোড ব্যর্থ:\n${e.message?.take(400)}\n\nআপডেট বাটন চেপে ইঞ্জিন আপডেট করে আবার চেষ্টা করুন।")
            }
        }
    }

    private fun downloadAndSave(url: String): String {
        val tmpDir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "tmp").apply {
            deleteRecursively()
            mkdirs()
        }

        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("-f", "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b")
            addOption("--merge-output-format", "mp4")
            addOption("-o", tmpDir.absolutePath + "/%(title).80s.%(ext)s")
        }

        YoutubeDL.getInstance().execute(request) { progress, _, _ ->
            runOnUiThread {
                progressBar.progress = progress.toInt()
                status("ডাউনলোড হচ্ছে… ${progress.toInt()}%")
            }
        }

        val file = tmpDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.maxByOrNull { it.lastModified() }
            ?: throw IllegalStateException("ডাউনলোড করা ফাইল পাওয়া যায়নি")

        saveToGallery(file)
        return file.name
    }

    private fun saveToGallery(file: File) {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "video/mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, mime)
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/VideoDownloader")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("ফাইল সেভ করা যায়নি")
        resolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
        } ?: throw IllegalStateException("ফাইল লেখা যায়নি")
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        file.delete()
    }

    private fun updateEngine() {
        setBusy(true)
        status(getString(R.string.updating))
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { YoutubeDL.getInstance().updateYoutubeDL(this@MainActivity) }
            }
            setBusy(false)
            result.onSuccess { status("✅ ইঞ্জিন আপডেট শেষ: ${it ?: "সর্বশেষ ভার্সন"}") }
                .onFailure { status("❌ আপডেট ব্যর্থ: ${it.message?.take(300)}") }
        }
    }

    private fun setBusy(busy: Boolean) {
        btnDownload.isEnabled = !busy
        btnUpdate.isEnabled = !busy
        btnPaste.isEnabled = !busy
        progressBar.visibility = if (busy) View.VISIBLE else View.INVISIBLE
    }

    private fun status(text: String) {
        statusText.text = text
    }
}
