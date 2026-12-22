package id.optmobileku.boot

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import id.optmobileku.MainActivity
import id.optmobileku.R
import id.optmobileku.data.OptStore
import id.optmobileku.data.RestrictionStore

/**
 * Pengingat sesudah restart (v1.0.0).
 *
 * Shizuku tanpa root mati tiap restart; preset/profil yang
 * bergantung padanya tidak bisa diterapkan ulang sampai Shizuku
 * jalan lagi. Penerima ini TIDAK mengaktifkan Shizuku (memang tidak
 * bisa) dan TIDAK menerapkan apa pun diam-diam: ia hanya menandai
 * tawaran terapkan ulang untuk kartu Beranda dan — bila saklar di
 * Info menyala, izin notifikasi diberikan, dan memang ada
 * preset/profil/pembatasan tercatat — menampilkan SATU notifikasi
 * kepentingan rendah (tanpa bunyi/getar) per restart.
 *
 * Autostart dibatasi agresif di sebagian OEM: notifikasi bisa tidak
 * muncul. Itu sebabnya deteksi restart juga dilakukan dari
 * BOOT_COUNT saat aplikasi dibuka (OptStore.detectBootSinceLastOpen)
 * — pengingat ini bantuan, bukan jaminan.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!OptStore.isBootReminderEnabled(context)) return
        if (!hasSomethingToReapply(context)) return
        OptStore.setBootPending(context, true)
        notifyOnce(context)
    }

    companion object {
        private const val CHANNEL_ID = "pengingat_restart"
        private const val NOTIFICATION_ID = 1001

        /** Ada preset/profil/pembatasan tercatat yang layak ditawarkan ulang. */
        fun hasSomethingToReapply(context: Context): Boolean =
            OptStore.getLastPresetKey(context) != null ||
                OptStore.getAllAppProfiles(context).isNotEmpty() ||
                RestrictionStore.hasAny(context)

        private fun notifyOnce(context: Context) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                // Tanpa izin, kartu tawaran di Beranda tetap bekerja
                // saat aplikasi dibuka; notifikasi saja yang absen.
                return
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Pengingat sesudah restart",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Satu pengingat tenang sesudah HP restart " +
                        "agar Shizuku dijalankan lagi dan preset/profil " +
                        "diterapkan ulang. Bisa dimatikan di tab Info."
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
            val openIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("HP baru restart — Shizuku belum aktif")
                .setContentText(
                    "Ketuk untuk panduan menjalankan Shizuku lagi, lalu " +
                        "terapkan ulang preset/profil terakhir dengan satu ketuk.",
                )
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        "Shizuku tanpa root mati tiap restart, jadi preset/profil " +
                            "Opt Mobileku belum bisa diterapkan ulang. Ketuk untuk " +
                            "membuka Opt Mobileku: jalankan Shizuku, lalu ketuk " +
                            "Terapkan Ulang di Beranda. Pengingat ini bisa dimatikan " +
                            "di tab Info.",
                    ),
                )
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .build()
            runCatching {
                NotificationManagerCompat.from(context)
                    .notify(NOTIFICATION_ID, notification)
            }
        }
    }
}
