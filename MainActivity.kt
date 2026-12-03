package vn.tung.mtzkeeper

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.os.StrictMode
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader

class MainActivity : Activity() {

    companion object {
        private const val REQ_PICK = 1
        private const val REQ_VPN = 2
        private const val REQ_SHIZUKU = 10
        private const val TM_PKG = "com.android.thememanager"
        private const val TM_APPLY = "com.android.thememanager.ApplyThemeForScreenshot"
        // Thư mục Theme Manager quét để nhập theme cục bộ (xác nhận từ code 11.6: StorageMigration)
        private const val MIUI_THEME_DIR = "/sdcard/MIUI/theme"
        // Màn hình "Theme của tôi" (exported) để vào xem theme cục bộ
        private const val TM_MINE = "com.android.thememanager.mine.remote.view.activity.MineResourceTabActivity"
    }

    private var pickedUri: Uri? = null
    private var pickedName: String = "theme.mtz"
    private var lastUri: Uri? = null
    private var lastPath: String? = null

    private lateinit var tvFile: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvLog: TextView
    private lateinit var btnVpn: Button
    private lateinit var etPkgs: EditText

    private val permListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == REQ_SHIZUKU) {
            if (result == PackageManager.PERMISSION_GRANTED) {
                Log.add(this, "Shizuku: đã được cấp quyền")
            } else {
                Log.add(this, "Shizuku: bị từ chối quyền")
            }
        }
    }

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

        label("Cách dùng: (1) Chọn .mtz → (2) Bật chặn mạng → (3) Apply qua Shizuku → vào 'Theme của tôi' áp theme vừa nhập.")
            .setTypeface(null, Typeface.BOLD)

        tvStatus = label("")
        btnVpn = btn("") { toggleVpn() }

        tvFile = label("Chưa chọn file .mtz")
        btn("Chọn file .mtz") { pickFile() }

        label("— Shizuku —")
        btn("Kiểm tra / xin quyền Shizuku") { ensureShizuku(verbose = true) }
        btn("APPLY QUA SHIZUKU (nhập vào theme cục bộ)") { applyViaShizuku() }
        btn("Mở 'Theme của tôi' (để áp theme)") { openMine() }

        label("— Cách thường (không Shizuku) —")
        btn("Apply kiểu intent (thử)") { applyViaIntent() }
        btn("Dò Theme Manager") { probeThemeManager() }
        btn("Mở cài đặt Theme Manager (Buộc dừng / Xoá dữ liệu)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$TM_PKG")))
        }

        label("Package bị chặn mạng (cách nhau bằng dấu phẩy):")
        etPkgs = EditText(this).apply {
            setText(Prefs.rawPackages(this@MainActivity))
            root.addView(this)
        }
        btn("Lưu danh sách (tắt/bật lại VPN để áp dụng)") {
            Prefs.setBlockedPackages(this, etPkgs.text.toString())
            Toast.makeText(this, "Đã lưu", Toast.LENGTH_SHORT).show()
        }

        label("Nhật ký:")
        btn("Sao chép nhật ký") {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("log", Log.read(this)))
            Toast.makeText(this, "Đã sao chép", Toast.LENGTH_SHORT).show()
        }
        btn("Xoá nhật ký") { Log.clear(this) }
        tvLog = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            root.addView(this)
        }

        setContentView(ScrollView(this).apply { addView(root) })

        try { Shizuku.addRequestPermissionResultListener(permListener) } catch (_: Throwable) {}
    }

    override fun onResume() {
        super.onResume()
        Log.listener = { runOnUiThread { refresh() } }
        refresh()
    }

    override fun onPause() { Log.listener = null; super.onPause() }

    override fun onDestroy() {
        try { Shizuku.removeRequestPermissionResultListener(permListener) } catch (_: Throwable) {}
        super.onDestroy()
    }

    private fun refresh() {
        val on = BlockVpnService.running
        tvStatus.text = if (on) "Chặn mạng: ĐANG BẬT" else "Chặn mạng: tắt"
        btnVpn.text = if (on) "Tắt chặn mạng" else "Bật chặn mạng Theme Manager"
        tvLog.text = Log.read(this).lines().reversed().joinToString("\n")
    }

    // ---------- Shizuku ----------
    private fun shizukuAlive(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }
    private fun shizukuGranted(): Boolean = try {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    private fun ensureShizuku(verbose: Boolean): Boolean {
        if (!shizukuAlive()) {
            Log.add(this, "Shizuku CHƯA chạy. Mở app Shizuku và bấm Start trước.")
            return false
        }
        if (shizukuGranted()) {
            if (verbose) Log.add(this, "Shizuku OK (đã chạy + đã cấp quyền)")
            return true
        }
        try {
            Log.add(this, "Đang xin quyền Shizuku...")
            Shizuku.requestPermission(REQ_SHIZUKU)
        } catch (e: Throwable) {
            Log.add(this, "Lỗi xin quyền Shizuku: ${e.javaClass.simpleName}")
        }
        return false
    }

    /** Chạy 1 lệnh shell qua Shizuku (UID shell). Trả về stdout+stderr. */
    private fun sh(cmd: String): String {
        return try {
            val m = Shizuku::class.java.getMethod(
                "newProcess",
                Array<String>::class.java, Array<String>::class.java, String::class.java
            )
            m.isAccessible = true
            val proc = m.invoke(null, arrayOf("sh", "-c", cmd), null, null)!!
            val cls = proc.javaClass
            val out = cls.getMethod("getInputStream").invoke(proc) as InputStream
            val err = cls.getMethod("getErrorStream").invoke(proc) as InputStream
            val sb = StringBuilder()
            readAll(out, sb); readAll(err, sb)
            cls.getMethod("waitFor").invoke(proc)
            sb.toString().trim()
        } catch (e: Throwable) {
            "ERR ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun readAll(s: InputStream, sb: StringBuilder) {
        try {
            val br = BufferedReader(InputStreamReader(s))
            var line = br.readLine()
            while (line != null) { sb.append(line).append('\n'); line = br.readLine() }
        } catch (_: Throwable) {}
    }

    private fun applyViaShizuku() {
        val src = pickedUri ?: run {
            Toast.makeText(this, "Chọn file .mtz trước", Toast.LENGTH_SHORT).show(); return
        }
        if (!ensureShizuku(verbose = false)) return
        val path = try { copyToDownloads(src, pickedName) } catch (e: Exception) {
            Log.add(this, "Lỗi chép file: ${e.message}"); return
        }
        val dest = "$MIUI_THEME_DIR/$pickedName"

        Log.add(this, "— Apply qua Shizuku —")
        Log.add(this, "whoami: " + sh("id -u 2>/dev/null; whoami"))
        sh("mkdir -p '$MIUI_THEME_DIR'")
        val cp = sh("cp -f '$path' '$dest' && echo COPIED || echo COPYFAIL")
        Log.add(this, "copy -> $cp")
        Log.add(this, "ls: " + sh("ls -l '$MIUI_THEME_DIR' 2>&1"))

        // Khởi động lại Theme Manager để nó quét & nhập theme cục bộ từ MIUI/theme
        Log.add(this, "force-stop: " + sh("am force-stop $TM_PKG; echo done"))
        val start = sh("am start -n $TM_PKG/$TM_MINE 2>&1; echo RC=$?")
        Log.add(this, "mở Theme của tôi -> $start")

        // Thử thêm đường apply trực tiếp (shell gọi được cả activity nội bộ) — để log
        val direct = sh("am start -n $TM_PKG/$TM_APPLY --es theme_file_path '$dest' 2>&1; echo RC=$?")
        Log.add(this, "thử apply trực tiếp -> $direct")

        Log.add(this, "→ Giờ vào 'Theme của tôi' → mục theme cục bộ, bấm Áp dụng theme vừa nhập.")
        Log.add(this, "→ Nếu KHÔNG thấy theme: sao chép nhật ký gửi em.")
    }

    private fun openMine() {
        if (!ensureShizuku(verbose = false)) {
            // vẫn thử mở bằng intent thường
            try { startActivity(Intent().setClassName(TM_PKG, TM_MINE)); return } catch (_: Exception) {}
            packageManager.getLaunchIntentForPackage(TM_PKG)?.let { startActivity(it) }
            return
        }
        Log.add(this, "mở Mine: " + sh("am start -n $TM_PKG/$TM_MINE 2>&1; echo RC=$?"))
    }

    // ---------- Cách thường ----------
    private fun applyViaIntent() {
        val src = pickedUri ?: run {
            Toast.makeText(this, "Chọn file .mtz trước", Toast.LENGTH_SHORT).show(); return
        }
        val path = try { copyToDownloads(src, pickedName) } catch (e: Exception) {
            Log.add(this, "Lỗi chép file: ${e.message}"); return
        }
        val contentUri = lastUri
        val tries = mutableListOf<Pair<String, Intent>>()
        tries += "ApplyThemeForScreenshot" to Intent().apply {
            component = ComponentName(TM_PKG, TM_APPLY)
            putExtra("api_called_from", TM_PKG)
            putExtra("theme_file_path", path)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        if (contentUri != null) {
            for (mime in listOf("application/x-mtz", "application/zip", "*/*")) {
                tries += "VIEW content $mime" to Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, mime); setPackage(TM_PKG)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        }
        StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
        for ((name, intent) in tries) {
            val ok = try { startActivity(intent); true } catch (e: Exception) {
                Log.add(this, "✗ $name: ${e.javaClass.simpleName}"); false
            }
            if (ok) { Log.add(this, "✓ gửi được bằng: $name"); return }
        }
        Log.add(this, "→ Cách intent không được (đúng như dự đoán với bản 11.6). Dùng Apply qua Shizuku.")
    }

    private fun probeThemeManager() {
        try {
            @Suppress("DEPRECATION")
            val pi = packageManager.getPackageInfo(TM_PKG, PackageManager.GET_ACTIVITIES)
            Log.add(this, "Theme Manager ${pi.versionName} (${pi.longVersionCode})")
        } catch (e: Exception) {
            Log.add(this, "Không đọc được Theme Manager: ${e.javaClass.simpleName}")
        }
    }

    // ---------- VPN ----------
    private fun toggleVpn() {
        if (BlockVpnService.running) {
            startService(Intent(this, BlockVpnService::class.java).setAction(BlockVpnService.ACTION_STOP))
            tvStatus.postDelayed({ refresh() }, 300); return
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
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
        }
        startActivityForResult(i, REQ_PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            if (requestCode == REQ_VPN) Log.add(this, "Chưa cấp quyền VPN")
            return
        }
        when (requestCode) {
            REQ_VPN -> startVpn()
            REQ_PICK -> {
                val uri = data?.data ?: return
                pickedUri = uri
                pickedName = (queryName(uri) ?: "theme.mtz").let {
                    if (it.endsWith(".mtz", true)) it else "$it.mtz"
                }
                tvFile.text = "File: $pickedName"
                Log.add(this, "Đã chọn $pickedName")
            }
        }
    }

    private fun queryName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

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
        lastUri = target
        @Suppress("DEPRECATION")
        val real = contentResolver.query(target, arrayOf(MediaStore.Downloads.DATA), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        lastPath = real ?: "/storage/emulated/0/Download/MtzKeeper/$name"
        return lastPath!!
    }
}
