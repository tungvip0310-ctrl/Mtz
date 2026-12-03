package vn.tung.mtzkeeper

import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream

/**
 * VPN cục bộ: chỉ cho các app trong danh sách (mặc định Theme Manager) đi qua VPN,
 * rồi đọc và VỨT mọi gói tin -> các app đó mất mạng, app khác không bị ảnh hưởng.
 */
class BlockVpnService : VpnService() {

    companion object {
        const val ACTION_START = "vn.tung.mtzkeeper.START"
        const val ACTION_STOP = "vn.tung.mtzkeeper.STOP"
        @Volatile var running = false
            private set
    }

    private var tun: ParcelFileDescriptor? = null
    private var worker: Thread? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            stopSelf()
            return START_NOT_STICKY
        }
        startVpn()
        return START_STICKY
    }

    private fun startVpn() {
        if (tun != null) return
        val pkgs = Prefs.blockedPackages(this)
        val builder = Builder()
            .setSession("MTZ Keeper - chặn mạng Theme Manager")
            .addAddress("10.111.0.1", 32)
            .addRoute("0.0.0.0", 0)
            .addAddress("fd00:1:fd00:1::1", 128)
            .addRoute("::", 0)
            .setBlocking(true)

        var added = 0
        for (p in pkgs) {
            try {
                builder.addAllowedApplication(p)
                added++
                Log.add(this, "Chặn mạng: $p")
            } catch (e: PackageManager.NameNotFoundException) {
                Log.add(this, "Bỏ qua (không có trên máy): $p")
            }
        }
        if (added == 0) {
            // Không có app nào để chặn -> KHÔNG bật VPN, nếu không toàn bộ máy sẽ mất mạng.
            Log.add(this, "Không có package hợp lệ, không bật VPN")
            stopSelf()
            return
        }

        tun = builder.establish()
        if (tun == null) {
            Log.add(this, "Không lập được VPN (chưa cấp quyền?)")
            stopSelf()
            return
        }
        running = true
        Log.add(this, "VPN chặn mạng ĐÃ BẬT")

        val fd = tun!!.fileDescriptor
        worker = Thread {
            val input = FileInputStream(fd)
            val buf = ByteArray(32767)
            var dropped = 0L
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) {
                        dropped++
                        if (dropped == 1L || dropped % 50 == 0L) {
                            Log.add(this, "Đã chặn $dropped gói tin của Theme Manager")
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
    }

    private fun stopVpn() {
        worker?.interrupt()
        worker = null
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        if (running) Log.add(this, "VPN chặn mạng ĐÃ TẮT")
        running = false
    }

    override fun onRevoke() {
        Log.add(this, "VPN bị hệ thống/VPN khác thu hồi")
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
