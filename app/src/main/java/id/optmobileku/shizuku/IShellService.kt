package id.optmobileku.shizuku

import android.os.Binder
import android.os.IBinder
import android.os.IInterface
import android.os.Parcel
import android.util.Log

/**
 * Binder manual (tanpa AIDL) untuk ShellService yang berjalan sebagai
 * Shizuku user-service (proses terpisah, UID shell 2000).
 *
 * Dipilih manual karena toolchain AIDL tidak terpicu di build CI proyek
 * ini (pola yang sama dengan RuangApung, terbukti jalan di lapangan).
 *
 * Kontrak hasil: seluruh output (stdout+stderr tergabung, dibatasi
 * ShellService) DITAMBAH penanda akhir "\n<<<EXIT:<kode>>>"; bila output
 * dipotong batas service, penanda "<<<TRUNCATED>>>" mendahului penanda
 * exit. Kode -998 = timeout service, -997 = perintah ditolak service
 * (terlalu panjang/kosong), -999 = error internal service.
 *
 * Tiga transaksi:
 * - [exec]: "sh -c <cmd>" timeout bawaan — HANYA untuk Terminal
 *   (shell bebas memang fiturnya) dan perintah konstan internal.
 * - [execTimed]: sama, timeout per perintah.
 * - [execArgv]: argv tanpa shell — jalur WAJIB semua fitur internal,
 *   agar nilai data (snapshot, hostname, package, kunci) tidak pernah
 *   ditafsirkan shell sebagai kode.
 * - [cancelCurrent]: tombol Berhenti Terminal — membunuh pohon proses
 *   perintah shell bebas yang sedang jalan (exit -996). Perintah argv
 *   internal tidak ikut dibatalkan.
 *
 * PENTING rilis: UserServiceArgs.version memakai VERSION_CODE, jadi
 * kontrak baru ini hanya aktif setelah versionCode naik (service lama
 * di proses :shell diganti Shizuku). Jangan rilis tanpa naik versi.
 */
interface IShellService : IInterface {

    fun exec(cmd: String): String

    fun execTimed(cmd: String, timeoutMs: Int): String

    fun execArgv(argv: Array<String>, timeoutMs: Int): String

    /** Bunuh pohon proses shell bebas yang sedang jalan. True bila ada. */
    fun cancelCurrent(): Boolean

    abstract class Stub : Binder(), IShellService {

        companion object {
            const val DESCRIPTOR = "id.optmobileku.IShellService"
            const val TRANSACTION_exec = IBinder.FIRST_CALL_TRANSACTION + 0
            const val TRANSACTION_exec_timed = IBinder.FIRST_CALL_TRANSACTION + 1
            const val TRANSACTION_exec_argv = IBinder.FIRST_CALL_TRANSACTION + 2
            const val TRANSACTION_cancel = IBinder.FIRST_CALL_TRANSACTION + 3

            fun asInterface(binder: IBinder?): IShellService? {
                if (binder == null) return null
                val local = binder.queryLocalInterface(DESCRIPTOR)
                if (local is IShellService) return local
                return Proxy(binder)
            }
        }

        init {
            attachInterface(this, DESCRIPTOR)
        }

        /**
         * UID aplikasi pemilik binder ini, dipatok dari pemanggil
         * pertama yang sah (Shizuku menyerahkan binder hanya ke
         * aplikasi ini, dan ShizukuCtl langsung memanggil sekali
         * sesudah bind untuk mematoknya). Transaksi dari UID lain
         * ditolak: binder yang bocor ke proses lain tidak menjadi
         * shell uid 2000 untuk pemanggil itu. UID 0/2000 (root/shell,
         * jalur Shizuku sendiri) selalu boleh.
         */
        @Volatile
        private var pinnedCallerUid: Int = -1

        private fun callerAllowed(): Boolean {
            val uid = Binder.getCallingUid()
            if (uid == 0 || uid == 2000) return true
            val pinned = pinnedCallerUid
            if (pinned == -1) {
                pinnedCallerUid = uid
                return true
            }
            if (uid == pinned) return true
            Log.w(
                "OptMobilekuShell",
                "Transaksi ShellService ditolak: UID pemanggil $uid bukan pemilik binder",
            )
            return false
        }

        override fun asBinder(): IBinder = this

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            // Transaksi destroy Shizuku: versi user-service diganti,
            // proses lama diminta mati sendiri (tidak otomatis dibunuh).
            if (code == 16777114 || code == 16777115) {
                System.exit(0)
                return true
            }
            if (code in TRANSACTION_exec..TRANSACTION_cancel && !callerAllowed()) {
                reply?.writeNoException()
                if (code == TRANSACTION_cancel) {
                    reply?.writeInt(0)
                } else {
                    reply?.writeString(
                        "ERROR: pemanggil bukan pemilik binder ShellService — ditolak" +
                            "\n<<<EXIT:-997>>>",
                    )
                }
                return true
            }
            when (code) {
                INTERFACE_TRANSACTION -> {
                    reply?.writeString(DESCRIPTOR)
                    return true
                }
                TRANSACTION_exec -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = exec(data.readString() ?: "")
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_exec_timed -> {
                    data.enforceInterface(DESCRIPTOR)
                    val cmd = data.readString() ?: ""
                    val timeoutMs = data.readInt()
                    val result = execTimed(cmd, timeoutMs)
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_exec_argv -> {
                    data.enforceInterface(DESCRIPTOR)
                    val argv = data.createStringArray() ?: emptyArray()
                    val timeoutMs = data.readInt()
                    val result = execArgv(argv, timeoutMs)
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_cancel -> {
                    data.enforceInterface(DESCRIPTOR)
                    val cancelled = cancelCurrent()
                    reply?.writeNoException()
                    reply?.writeInt(if (cancelled) 1 else 0)
                    return true
                }
            }
            return super.onTransact(code, data, reply, flags)
        }

        private class Proxy(private val remote: IBinder) : IShellService {
            override fun asBinder(): IBinder = remote

            override fun exec(cmd: String): String = transact(TRANSACTION_exec) { data ->
                data.writeString(cmd)
            }

            override fun execTimed(cmd: String, timeoutMs: Int): String =
                transact(TRANSACTION_exec_timed) { data ->
                    data.writeString(cmd)
                    data.writeInt(timeoutMs)
                }

            override fun execArgv(argv: Array<String>, timeoutMs: Int): String =
                transact(TRANSACTION_exec_argv) { data ->
                    data.writeStringArray(argv)
                    data.writeInt(timeoutMs)
                }

            override fun cancelCurrent(): Boolean {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                return try {
                    data.writeInterfaceToken(DESCRIPTOR)
                    remote.transact(TRANSACTION_cancel, data, reply, 0)
                    reply.readException()
                    reply.readInt() == 1
                } finally {
                    data.recycle()
                    reply.recycle()
                }
            }

            private fun transact(code: Int, fill: (Parcel) -> Unit): String {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                return try {
                    data.writeInterfaceToken(DESCRIPTOR)
                    fill(data)
                    remote.transact(code, data, reply, 0)
                    reply.readException()
                    reply.readString() ?: ""
                } finally {
                    data.recycle()
                    reply.recycle()
                }
            }
        }
    }
}
