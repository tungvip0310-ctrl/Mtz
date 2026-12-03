package vn.tung.mtzkeeper

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Prefs {
    private const val NAME = "mtzkeeper"
    const val DEFAULT_PKGS = "com.android.thememanager"

    fun blockedPackages(ctx: Context): List<String> =
        ctx.getSharedPreferences(NAME, 0).getString("pkgs", DEFAULT_PKGS)!!
            .split(',', '\n', ' ').map { it.trim() }.filter { it.isNotEmpty() }

    fun setBlockedPackages(ctx: Context, raw: String) =
        ctx.getSharedPreferences(NAME, 0).edit().putString("pkgs", raw).apply()

    fun rawPackages(ctx: Context): String =
        ctx.getSharedPreferences(NAME, 0).getString("pkgs", DEFAULT_PKGS)!!
}

/** Nhật ký đơn giản ghi ra file trong app, hiển thị ở màn hình chính. */
object Log {
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    var listener: (() -> Unit)? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "log.txt")

    @Synchronized
    fun add(ctx: Context, msg: String) {
        val f = file(ctx)
        val line = "${fmt.format(Date())}  $msg\n"
        // giữ tối đa ~200 dòng
        val old = if (f.exists()) f.readLines().takeLast(199) else emptyList()
        f.writeText(old.joinToString("\n").let { if (it.isEmpty()) "" else it + "\n" } + line)
        android.util.Log.i("MtzKeeper", msg)
        listener?.invoke()
    }

    fun read(ctx: Context): String = file(ctx).let { if (it.exists()) it.readText() else "" }

    fun clear(ctx: Context) { file(ctx).delete(); listener?.invoke() }
}
