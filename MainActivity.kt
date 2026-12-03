package vn.tung.mtzkeeper

import android.app.Activity
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    companion object {
        private const val REQ_PICK = 1
        private const val REQ_VPN = 2
        private const val TM_PKG = "com.android.thememanager"
        private const val TM_APPLY = "com.android.thememanager.ApplyThemeForScreenshot"
    }

    private var pickedUri: Uri? = null
    private var pickedName: String = "theme.mtz"

    private lateinit var tvFile: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvLog: TextView
    private lateinit var btnVpn: Button
    private lateinit var etPkgs: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (12 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun btn(text: String, onClick: () -> Unit) = Button(this).apply {
            this.text = text
            isAllCaps = false
            setOnClickListener { onClick() }
            root.addView(this)
        }
        fun label(text: String) = TextView(this).apply {
            this.text = text
            setPadding(0, pad / 2, 0, pad / 4)
            root.addView(this)
        }

        label("Thứ tự test: (1) Bật chặn mạng → (2) Chọn .mtz → (3) Apply → để máy 5–10 phút, xem theme có bị trả về không.")
            .setTypeface(null, Typeface.BOLD)

        tvStatus = label("")
        btnVpn = btn("") { toggleVpn() }

        tvFile = label("Chưa chọn file .mtz")
        btn("Chọn file .mtz") { pickFile() }
        btn("Apply theme") { applyTheme() }
        btn("Ghi mốc: theme VỪA BỊ RESET") {
            Log.add(this, "⚠ Anh đánh dấu: theme bị reset")
        }
        btn("Mở cài đặt app Theme Manager (Buộc dừng / Xoá dữ liệu)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$TM_PKG")))
        }

        label("Danh sách package bị chặn mạng (cách nhau bằng dấu phẩy):")
        etPkgs = EditText(this).apply {
            setText(Prefs.rawPackages(this@MainActivity))
            root.addView(this)
        }
        btn("Lưu danh sách (tắt/bật lại VPN để áp dụng)") {
            Prefs.setBlockedPackages(this, etPkgs.text.toString())
            Toast.makeText(this, "Đã lưu", Toast.LENGTH_SHORT).show()
        }

        label("Nhật ký:")
        btn("Xoá nhật ký") { Log.clear(this) }
        tvLog = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            root.addView(this)
        }

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        Log.listener = { runOnUiThread { refresh() } }
        refresh()
    }

    override fun onPause() {
        Log.listener = null
        super.onPause()
    }

    private fun refresh() {
        val on = BlockVpnService.running
        tvStatus.text = if (on) "Trạng thái: ĐANG chặn mạng Theme Manager" else "Trạng thái: KHÔNG chặn"
        btnVpn.text = if (on) "Tắt chặn mạng" else "Bật chặn mạng Theme Manager"
        tvLog.text = Log.read(this).lines().reversed().joinToString("\n")
    }

    // ---------- VPN ----------
    private fun toggleVpn() {
        if (BlockVpnService.running) {
            startService(Intent(this, BlockVpnService::class.java).setAction(BlockVpnService.ACTION_STOP))
            tvStatus.postDelayed({ refresh() }, 300)
            return
        }
        val prep = VpnService.prepare(this)
        if (prep != null) startActivityForResult(prep, REQ_VPN) else startVpn()
    }

    private fun startVpn() {
        startService(Intent(this, BlockVpnService::class.java).setAction(BlockVpnService.ACTION_START))
        tvStatus.postDelayed({ refresh() }, 500)
    }

    // ---------- Chọn file ----------
    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(i, REQ_PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            if (requestCode == REQ_VPN) Log.add(this, "Anh chưa cấp quyền VPN")
            return
        }
        when (requestCode) {
            REQ_VPN -> startVpn()
            REQ_PICK -> {
                val uri = data?.data ?: return
                pickedUri = uri
                pickedName = queryName(uri) ?: "theme.mtz"
                if (!pickedName.endsWith(".mtz", true)) pickedName += ".mtz"
                tvFile.text = "File: $pickedName"
                Log.add(this, "Đã chọn $pickedName")
            }
        }
    }

    private fun queryName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    // ---------- Apply ----------
    private fun applyTheme() {
        val src = pickedUri ?: run {
            Toast.makeText(this, "Chọn file .mtz trước", Toast.LENGTH_SHORT).show(); return
        }
        if (!BlockVpnService.running) {
            Log.add(this, "Lưu ý: đang apply khi CHƯA bật chặn mạng")
        }
        val path = try {
            copyToDownloads(src, pickedName)
        } catch (e: Exception) {
            Log.add(this, "Lỗi chép file: ${e.message}"); return
        }
        Log.add(this, "Đã chép tới $path")

        // Cách MTZ Tester dùng: gọi thẳng activity ApplyThemeForScreenshot với đường dẫn file thật.
        val intent = Intent().apply {
            component = ComponentName(TM_PKG, TM_APPLY)
            putExtra("api_called_from", TM_PKG)
            putExtra("theme_file_path", path)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        try {
            startActivity(intent)
            Log.add(this, "Đã gọi Theme Manager apply (ApplyThemeForScreenshot)")
        } catch (e: Exception) {
            Log.add(this, "Không gọi được ApplyThemeForScreenshot: ${e.javaClass.simpleName}")
            Log.add(this, "→ Mở Theme Manager, tự chọn file trong Download/MtzKeeper")
            packageManager.getLaunchIntentForPackage(TM_PKG)?.let { startActivity(it) }
        }
    }

    /** Chép vào Download/MtzKeeper/ để tiến trình Theme Manager đọc được bằng đường dẫn file. */
    private fun copyToDownloads(src: Uri, name: String): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/MtzKeeper")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val target = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("MediaStore insert null")
        contentResolver.openOutputStream(target)!!.use { out ->
            contentResolver.openInputStream(src)!!.use { it.copyTo(out) }
        }
        contentResolver.update(target, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        @Suppress("DEPRECATION")
        val real = contentResolver.query(target, arrayOf(MediaStore.Downloads.DATA), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        return real ?: File("/storage/emulated/0/Download/MtzKeeper", name).absolutePath
    }
}
