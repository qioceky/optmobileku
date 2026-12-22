package id.optmobileku.shizuku

import android.content.Context
import android.system.Os
import androidx.annotation.Keep
import android.system.OsConstants
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Implementasi IShellService. Dijalankan sebagai Shizuku user-service:
 * proses terpisah dengan UID shell (2000), sehingga perintahnya punya
 * hak level ADB: `settings put`, `cmd package`, `pm`, `dumpsys`, dll.
 *
 * Dibuat Shizuku lewat refleksi: server mencoba konstruktor
 * (Context) dulu, lalu tanpa argumen — keduanya disediakan dan
 * ditandai Keep agar R8 tidak menghapus/mengganti namanya
 * (bug v1.0.0: bind tidak pernah READY di APK R8 pertama).
 *
 * Pengaman eksekusi:
 * - stdin dari /dev/null: perintah yang membaca stdin langsung EOF,
 *   tidak menggantung sampai timeout.
 * - output disimpan maks [OUTPUT_CAP_BYTES]; sisanya tetap dikuras dari
 *   pipe (proses tidak blokir) tapi dibuang dan ditandai TRUNCATED.
 *   Cap dipilih di bawah batas Parcel binder (~1 MB) dengan margin.
 * - timeout per perintah (dijepit [MIN_TIMEOUT_MS]..[MAX_TIMEOUT_MS]);
 *   saat timeout pohon proses anak dimatikan (SIGTERM lalu SIGKILL),
 *   bukan hanya induk `sh`-nya.
 */
@Keep
class ShellService : IShellService.Stub {

    @Keep
    constructor() : super()

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context?) : super()

    /**
     * Proses shell bebas (Terminal) yang sedang jalan, untuk Berhenti.
     * Satu slot saja, diisi dengan CAS: run kedua yang datang saat
     * slot terisi DITOLAK (bukan menimpa slot), jadi tombol Berhenti
     * selalu membunuh run yang benar-benar sedang jalan. [id] membedakan
     * run yang berurutan agar pembersihan slot run lama tidak menghapus
     * slot run baru.
     */
    private class ActiveRun(val id: Long, val proc: Process) {
        val cancelled = AtomicBoolean(false)
        val killStarted = AtomicBoolean(false)
    }

    private val runIdSeq = AtomicLong(0)
    private val activeTerminalRun = AtomicReference<ActiveRun?>(null)

    override fun cancelCurrent(): Boolean {
        val run = activeTerminalRun.get() ?: return false
        if (!run.cancelled.compareAndSet(false, true)) return true
        killTreeOnce(run)
        return true
    }

    private fun killTreeOnce(run: ActiveRun) {
        if (run.killStarted.compareAndSet(false, true)) killTree(run.proc)
    }

    override fun exec(cmd: String): String = execTimed(cmd, DEFAULT_TIMEOUT_MS)

    override fun execTimed(cmd: String, timeoutMs: Int): String {
        if (cmd.isBlank() || cmd.length > MAX_CMD_CHARS || cmd.contains('\u0000')) {
            return "ERROR: perintah kosong/terlalu panjang ditolak service\n<<<EXIT:-997>>>"
        }
        return run(ProcessBuilder("sh", "-c", cmd), timeoutMs, cancellable = true)
    }

    override fun execArgv(argv: Array<String>, timeoutMs: Int): String {
        if (argv.isEmpty() || argv.any { it.contains('\u0000') || it.length > MAX_ARG_CHARS }) {
            return "ERROR: argv kosong/terlalu panjang ditolak service\n<<<EXIT:-997>>>"
        }
        return run(ProcessBuilder(argv.toList()), timeoutMs, cancellable = false)
    }

    private fun run(builder: ProcessBuilder, timeoutMs: Int, cancellable: Boolean): String {
        val timeout = timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS).toLong()
        var activeRun: ActiveRun? = null
        var reader: Thread? = null
        var procRef: Process? = null
        return try {
            val proc = builder
                .redirectErrorStream(true)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
                .start()
            procRef = proc
            if (cancellable) {
                val run = ActiveRun(runIdSeq.incrementAndGet(), proc)
                if (!activeTerminalRun.compareAndSet(null, run)) {
                    // Slot terisi run lain: tolak, jangan timpa. Proses
                    // yang baru terlanjur start ini dimatikan segera.
                    killTree(proc)
                    return "ERROR: perintah shell lain masih berjalan — " +
                        "tunggu selesai atau tekan Berhenti dulu\n<<<EXIT:-995>>>"
                }
                activeRun = run
            }
            // Baca output byte-wise di thread lain: simpan sampai cap,
            // kuras sisanya agar pipe tidak penuh. forEachLine tidak
            // dipakai — satu baris raksasa tidak boleh masuk memori utuh.
            val stored = ByteArrayOutputStream()
            val totalBytes = AtomicLong(0)
            val readerThread = Thread {
                try {
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = proc.inputStream.read(buf)
                        if (n < 0) break
                        synchronized(stored) {
                            totalBytes.addAndGet(n.toLong())
                            val room = OUTPUT_CAP_BYTES - stored.size()
                            if (room > 0) stored.write(buf, 0, minOf(n, room))
                        }
                    }
                } catch (_: Exception) {
                    // Pipe ditutup paksa saat proses dimatikan — wajar.
                }
            }
            reader = readerThread
            readerThread.isDaemon = true
            readerThread.start()

            // Tunggu berpotong: flag cancel diperiksa berkala, bukan
            // hanya sesudah waitFor(timeout) penuh kembali. Proses
            // bandel (state D/driver macet) dilaporkan jujur.
            val deadline = System.currentTimeMillis() + timeout
            var finished = false
            while (true) {
                if (proc.waitFor(100, TimeUnit.MILLISECONDS)) {
                    finished = true
                    break
                }
                if (activeRun?.cancelled?.get() == true) break
                if (System.currentTimeMillis() >= deadline) break
            }
            when {
                activeRun?.cancelled?.get() == true -> {
                    killTreeOnce(activeRun)
                    val dead = proc.waitFor(2_000, TimeUnit.MILLISECONDS)
                    closeReader(proc, readerThread)
                    val note = if (dead) {
                        ""
                    } else {
                        "\n[proses tidak bisa dimatikan service — mungkin masih " +
                            "berjalan di latar sampai selesai sendiri]"
                    }
                    resultText(stored, totalBytes.get(), readerThread.isAlive) +
                        note + "\n<<<EXIT:-996>>>"
                }
                !finished -> {
                    if (activeRun != null) killTreeOnce(activeRun) else killTree(proc)
                    val dead = proc.waitFor(2_000, TimeUnit.MILLISECONDS)
                    closeReader(proc, readerThread)
                    val note = if (dead) {
                        ""
                    } else {
                        "\n[proses tidak bisa dimatikan service sesudah timeout — " +
                            "mungkin masih berjalan di latar]"
                    }
                    resultText(stored, totalBytes.get(), readerThread.isAlive) +
                        note + "\n<<<EXIT:-998>>>"
                }
                else -> {
                    // Proses selesai tapi cucu proses bisa masih memegang
                    // stdout (proses latar yang disengaja user): jangan
                    // tunggu EOF tanpa batas dan jangan bunuh proses
                    // latar itu — tutup sisi baca pipe agar thread reader
                    // tidak bocor menumpuk, kembalikan yang terbaca.
                    readerThread.join(700)
                    if (readerThread.isAlive) closeReader(proc, readerThread)
                    val code = runCatching { proc.exitValue() }.getOrDefault(-999)
                    resultText(stored, totalBytes.get(), readerThread.isAlive) +
                        "\n<<<EXIT:$code>>>"
                }
            }
        } catch (e: Exception) {
            "ERROR: ${e.message}\n<<<EXIT:-999>>>"
        } finally {
            // Reader tidak boleh hidup lebih lama dari run ini.
            val r = reader
            val pr = procRef
            if (r != null && r.isAlive && pr != null) closeReader(pr, r)
            if (activeRun != null) {
                activeTerminalRun.compareAndSet(activeRun, null)
            }
        }
    }

    /** Tutup pipe baca + tunggu reader sebentar agar thread tidak bocor. */
    private fun closeReader(proc: Process, reader: Thread) {
        runCatching { proc.inputStream.close() }
        runCatching { reader.join(500) }
        if (reader.isAlive) runCatching { reader.interrupt() }
    }

    private fun resultText(stored: ByteArrayOutputStream, totalBytes: Long, readerAlive: Boolean): String {
        val (bytes, total) = synchronized(stored) { stored.toByteArray() to totalBytes }
        val text = String(bytes, Charsets.UTF_8)
        val truncated = total > bytes.size || readerAlive
        if (!truncated) return text
        val note = if (total > bytes.size) {
            "\n…(output dipotong di batas service ${OUTPUT_CAP_BYTES / 1024} KB; total terbaca $total byte)"
        } else {
            "\n…(output dipotong di batas service ${OUTPUT_CAP_BYTES / 1024} KB)"
        }
        // Penanda mesin dibaca ShizukuCtl; teks di atas untuk manusia/log.
        return text + note + "\n<<<TRUNCATED>>>"

    }

    /**
     * Matikan pohon proses: kumpulkan keturunan lewat /proc SEBELUM
     * induk mati (sesudah induk mati anak ter-reparent dan jejaknya
     * hilang), SIGTERM semua, beri jeda, lalu SIGKILL yang masih hidup.
     */
    private fun killTree(proc: Process) {
        val rootPid = pidOf(proc)
        val descendants = if (rootPid > 0) descendantPids(rootPid) else emptyList()
        // Anak terdalam dulu agar tidak sempat spawn pengganti.
        descendants.asReversed().forEach { signal(it, OsConstants.SIGTERM) }
        runCatching { proc.destroy() }
        val exited = runCatching { proc.waitFor(1500, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        val stillAlive = descendants.filter { File("/proc/$it").exists() }
        stillAlive.forEach { signal(it, OsConstants.SIGKILL) }
        if (!exited) {
            runCatching { proc.destroyForcibly() }
            runCatching { proc.waitFor(1000, TimeUnit.MILLISECONDS) }
        }
        // Sapu ulang: anak yang lahir selama jeda SIGTERM.
        if (rootPid > 0) {
            descendantPids(rootPid).forEach { signal(it, OsConstants.SIGKILL) }
        }
    }

    private fun signal(pid: Int, sig: Int) {
        runCatching { Os.kill(pid, sig) }
    }

    /** PID proses anak; Process.pid() tidak ada di semua API, refleksi field libcore. */
    private fun pidOf(proc: Process): Int = runCatching {
        val f = proc.javaClass.getDeclaredField("pid")
        f.isAccessible = true
        f.getInt(proc)
    }.getOrDefault(-1)

    /** Semua keturunan [rootPid] menurut ppid di /proc/<pid>/stat (BFS). */
    private fun descendantPids(rootPid: Int): List<Int> {
        val childrenOf = mutableMapOf<Int, MutableList<Int>>()
        val procDir = File("/proc")
        val entries = runCatching { procDir.listFiles() }.getOrNull() ?: return emptyList()
        for (entry in entries) {
            val pid = entry.name.toIntOrNull() ?: continue
            val stat = runCatching { File(entry, "stat").readText() }.getOrNull() ?: continue
            // Format: pid (comm) state ppid ... — comm bisa berisi spasi
            // dan kurung, jadi potong sesudah ')' terakhir.
            val close = stat.lastIndexOf(')')
            if (close < 0) continue
            val fields = stat.substring(close + 1).trim().split(Regex("\\s+"))
            // fields[0]=state, fields[1]=ppid
            val ppid = fields.getOrNull(1)?.toIntOrNull() ?: continue
            childrenOf.getOrPut(ppid) { mutableListOf() }.add(pid)
        }
        val out = mutableListOf<Int>()
        val queue = ArrayDeque<Int>()
        queue.add(rootPid)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (child in childrenOf[cur].orEmpty()) {
                out += child
                queue.add(child)
            }
        }
        return out
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 120_000
        const val MIN_TIMEOUT_MS = 1_000
        // 600 dtk: compile speed-profile satu aplikasi besar bisa
        // beberapa menit; pemanggil lain tetap meminta timeout pendek.
        const val MAX_TIMEOUT_MS = 600_000
        const val OUTPUT_CAP_BYTES = 256 * 1024
        const val MAX_CMD_CHARS = 64 * 1024
        const val MAX_ARG_CHARS = 16 * 1024
    }
}
