package id.optmobileku.core

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import id.optmobileku.BuildConfig
import id.optmobileku.L10n
import id.optmobileku.R
import java.io.File
import java.security.MessageDigest

/**
 * Pemeriksa berkas APK unduhan (v1.0.0, pengumuman update tahap 1).
 *
 * Pengguna memilih berkas lewat pemilih berkas sistem (SAF, tanpa izin
 * baru); berkas disalin sementara ke cache sambil dihitung SHA-256,
 * lalu package, versi, dan sidik jari sertifikat penanda tangan dibaca
 * dari arsip APK dan dibandingkan dengan pin rilis resmi. Aplikasi
 * tidak online dan tidak bisa tahu SHA rilis terbaru, jadi yang
 * dinyatakan jujur adalah package + signer + versi relatif terhadap
 * versi terpasang — tiga hal yang menentukan keamanan update.
 * Berkas sementara selalu dihapus sesudah pemeriksaan.
 */
object ApkVerifier {

    /** Halaman rilis resmi; dibuka di browser pengguna, bukan di sini. */
    const val RELEASES_URL = "https://github.com/qioceky/optmobileku/releases/latest"
    const val RELEASES_ADDRESS = "github.com/qioceky/optmobileku/releases/latest"

    /** Sidik jari SHA-256 sertifikat penanda tangan rilis resmi. */
    const val SIGNER_PIN_SHA256 =
        "A34A3196F98848AF36A5EC8A217E5E69189FADE495A21084C21AAEA84267764D"

    /** Batas ukuran berkas yang diperiksa; APK rilis jauh di bawah ini. */
    private const val MAX_APK_BYTES = 128L * 1024 * 1024

    data class Result(
        val packageName: String?,
        val versionName: String?,
        val versionCode: Long,
        val signerSha256: List<String>,
        val fileSha256: String,
        val fileBytes: Long,
    ) {
        val packageMatches: Boolean get() = packageName == BuildConfig.APPLICATION_ID
        val signerMatches: Boolean get() = SIGNER_PIN_SHA256 in signerSha256
        val isOfficialUpdate: Boolean get() = packageMatches && signerMatches

        /** Teks hasil lengkap dalam bahasa aktif, jujur bila tidak cocok. */
        fun describe(): String {
            val versionText = when {
                versionCode > BuildConfig.VERSION_CODE ->
                    L10n.s(R.string.update_apk_newer, versionName ?: "?", versionCode)
                versionCode == BuildConfig.VERSION_CODE.toLong() ->
                    L10n.s(R.string.update_apk_same, versionName ?: "?", versionCode)
                versionCode > 0 ->
                    L10n.s(R.string.update_apk_older, versionName ?: "?", versionCode)
                else -> L10n.s(R.string.update_apk_version_unknown)
            }
            val verdict = when {
                isOfficialUpdate -> L10n.s(R.string.update_apk_official)
                !packageMatches -> L10n.s(
                    R.string.update_apk_wrong_package,
                    packageName ?: "?",
                    BuildConfig.APPLICATION_ID,
                )
                else -> L10n.s(R.string.update_apk_wrong_signer)
            }
            return listOf(
                verdict,
                versionText,
                L10n.s(R.string.update_apk_package_line, packageName ?: "?"),
                L10n.s(
                    R.string.update_apk_signer_line,
                    signerSha256.firstOrNull() ?: "?",
                ),
                L10n.s(R.string.update_apk_sha_line, fileSha256),
            ).joinToString("\n")
        }
    }

    /**
     * Periksa berkas di [uri]. Mengembalikan null + pesan gagal jujur
     * bila berkas tidak terbaca / bukan APK / terlalu besar.
     * Panggil dari IO dispatcher.
     */
    fun inspect(context: Context, uri: Uri): Pair<Result?, String?> {
        val temp = File(context.cacheDir, "apk-check-pending.apk")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            val input = context.contentResolver.openInputStream(uri)
                ?: return null to L10n.s(R.string.update_apk_unreadable)
            input.use { stream ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_APK_BYTES) {
                            return null to L10n.s(R.string.update_apk_too_big)
                        }
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                    }
                }
            }
            if (total == 0L) return null to L10n.s(R.string.update_apk_unreadable)
            val fileSha = digest.digest().joinToString("") { "%02X".format(it) }

            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val info = context.packageManager.getPackageArchiveInfo(temp.absolutePath, flags)
                ?: return null to L10n.s(R.string.update_apk_not_apk)
            // Tanpa sourceDir terisi, sebagian OEM mengembalikan info
            // parsial; isi eksplisit dari berkas sementara.
            info.applicationInfo?.let {
                it.sourceDir = temp.absolutePath
                it.publicSourceDir = temp.absolutePath
            }
            val certs: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
                    ?: emptyList()
            } else {
                @Suppress("DEPRECATION")
                info.signatures?.map { it.toByteArray() } ?: emptyList()
            }
            val signerDigests = certs.map { cert ->
                MessageDigest.getInstance("SHA-256").digest(cert)
                    .joinToString("") { "%02X".format(it) }
            }
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            return Result(
                packageName = info.packageName,
                versionName = info.versionName,
                versionCode = versionCode,
                signerSha256 = signerDigests,
                fileSha256 = fileSha,
                fileBytes = total,
            ) to null
        } catch (e: Exception) {
            return null to L10n.s(R.string.update_apk_unreadable)
        } finally {
            runCatching { temp.delete() }
        }
    }
}
