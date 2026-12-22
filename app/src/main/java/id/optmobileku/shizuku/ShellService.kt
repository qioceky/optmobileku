package id.optmobileku.shizuku

import android.system.Os
import android.system.OsConstants
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Implementasi IShellService. Dijalankan sebagai Shizuku user-service:
 * proses terpisah dengan UID shell (2000), sehingga perintahnya punya
 * hak level ADB: `settings put`, `cmd package`, `pm`, `dumpsys`, dll.
 *
 * Wajib punya konstruktor tanpa argumen (dibuat Shizuku lewat refleksi).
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
class ShellService : IShellService.Stub() {

    /** Proses shell bebas (Terminal) yang sedang jalan, untuk Berhenti. */
    private class ActiveRun(val proc: Process) {
        val cancelled = AtomicBoolean(false)
    }

    @Volatile
    private var activeTerminalRun: ActiveRun? = null

    override fun cancelCurrent(): Boolean {
        val run = activeTerminalRun ?: return false
        if (!run.cancelled.compareAndSet(false, true)) return true
        killTree(run.proc)
        return true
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
        return try {
            val proc = builder
                .redirectErrorStream(true)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
                .start()
            if (cancellable) {
                activeRun = ActiveRun(proc)
                activeTerminalRun = activeRun
            }
            // Baca output byte-wise di thread lain: simpan sampai cap,
            // kuras sisanya agar pipe tidak penuh. forEachLine tidak
            // dipakai — satu baris raksasa tidak boleh masuk memori utuh.
            val stored = ByteArrayOutputStream()
            var totalBytes = 0L
            val reader = Thread {
                try {
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = proc.inputStream.read(buf)
                        if (n < 0) break
                        synchronized(stored) {
                            totalBytes += n
                            val room = OUTPUT_CAP_BYTES - stored.size()
                            if (room > 0) stored.write(buf, 0, minOf(n, room))
                        }
                    }
                } catch (_: Exception) {
                    // Pipe ditutup paksa saat proses dimatikan — wajar.
                }
            }
            reader.isDaemon = true
            reader.start()

            val finished = proc.waitFor(timeout, TimeUnit.MILLISECONDS)
            if (activeRun?.cancelled?.get() == true) {
                reader.join(1000)
                return resultText(stored, totalBytes, readerAlive = reader.isAlive) +
                    "\n<<<EXIT:-996>>>"
            }
            if (!finished) {
                killTree(proc)
                reader.join(1000)
                return resultText(stored, totalBytes, readerAlive = reader.isAlive) +
                    "\n<<<EXIT:-998>>>"
            }
            // Proses selesai tapi cucu proses bisa masih memegang stdout
            // (mis. `sleep 100 & echo halo` di Terminal): jangan tunggu
            // EOF tanpa batas dan jangan bunuh proses latar yang memang
            // disengaja user — kembalikan yang sudah terbaca, tandai
            // terpotong bila reader belum selesai.
            reader.join(700)
            val code = runCatching { proc.exitValue() }.getOrDefault(-999)
            resultText(stored, totalBytes, readerAlive = reader.isAlive) +
                "\n<<<EXIT:$code>>>"
        } catch (e: Exception) {
            "ERROR: ${e.message}\n<<<EXIT:-999>>>"
        } finally {
            if (activeRun != null && activeTerminalRun === activeRun) {
                activeTerminalRun = null
            }
        }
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
