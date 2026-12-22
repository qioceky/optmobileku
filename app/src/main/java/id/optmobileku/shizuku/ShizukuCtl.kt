package id.optmobileku.shizuku

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.DeadObjectException
import android.os.IBinder
import android.os.RemoteException
import id.optmobileku.BuildConfig
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import rikka.shizuku.Shizuku.UserServiceArgs
import java.io.ByteArrayOutputStream
import java.io.InputStream
import android.os.ParcelFileDescriptor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.concurrent.withLock as withReentrantLock

/**
 * Pengatur integrasi Shizuku: status, minta izin, dan bind ke
 * ShellService (user-service, UID shell).
 *
 * Panggilan binder (ensureBound/exec) JANGAN dari main thread.
 * Pola dasar meniru ShizukuCtl RuangApung yang terbukti jalan di
 * lapangan, ditambah pengaman siklus hidup:
 * - linkToDeath pada binder user-service + listener binder Shizuku:
 *   service mati terdeteksi, state tidak lagi READY palsu, dan bind
 *   ulang bisa tanpa restart aplikasi.
 * - ensureBound anti bind-ganda: panggilan bersamaan (UI vs tile)
 *   mengantre callback pada satu bind yang sama.
 * - eksekusi internal (argv) diserialisasi per perintah, dan aksi
 *   mutasi utuh (preset, Pulihkan Semua, profil) diserialisasi lewat
 *   [serialized] agar UI vs tile tidak saling menyela.
 */
object ShizukuCtl {

    enum class State {
        NOT_INSTALLED, // aplikasi Shizuku belum terpasang
        NOT_RUNNING,   // terpasang tapi service-nya belum jalan
        DENIED,        // izin Shizuku untuk aplikasi ini belum diberikan
        NOT_BOUND,     // izin ada, tapi user-service belum terhubung
        READY,         // siap dipakai
    }

    data class ShellResult(
        val output: String,
        val exitCode: Int,
        /** Output dipotong batas service (256 KB) — jangan percaya kelengkapannya. */
        val truncated: Boolean = false,
        /** Perintah dipotong timeout service; efeknya mungkin sebagian. */
        val timedOut: Boolean = false,
        /** Binder user-service mati di tengah perintah; hasil tidak pasti. */
        val binderDead: Boolean = false,
        /** Dihentikan user lewat tombol Berhenti Terminal. */
        val cancelled: Boolean = false,
    ) {
        val ok: Boolean get() = exitCode == 0
    }

    private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    const val REQUEST_CODE = 1001

    /** Timeout bawaan perintah internal (baca/tulis setting dsb). */
    const val TIMEOUT_INTERNAL_MS = 15_000

    /** Timeout perintah internal yang wajar lebih lama (trim cache, dumpsys besar). */
    const val TIMEOUT_LONG_MS = 60_000

    /** Timeout Terminal (shell bebas user). */
    const val TIMEOUT_TERMINAL_MS = 120_000

    /** Timeout compile speed-profile satu aplikasi (bisa beberapa menit). */
    const val TIMEOUT_COMPILE_MS = 600_000

    // Pool, BUKAN satu thread: bind lama yang menunggu latch tidak
    // boleh memblokir bind baru di antrean executor yang sama
    // (v1.0.1: Segarkan saat bind macet ikut menunggu 35 dtk).
    private val binderThreads = Executors.newCachedThreadPool { r ->
        Thread(r, "optmobileku-binder").apply { isDaemon = true }
    }

    /**
     * Tahap bind terakhir untuk hero + Log. Kegagalan bind harus
     * menentukan dari screenshot: tahap mana yang terakhir tercapai
     * (ping/izin/peek/bind dipanggil/connected/exec true/ready).
     */
    @Volatile
    var bindStage: String = "-"
        private set

    /** Hook diagnostik bind ke Log aplikasi (diisi OptApplication). */
    @Volatile
    var diagLogger: ((String) -> Unit)? = null

    private fun stage(msg: String) {
        bindStage = msg
        android.util.Log.i("OptMobilekuShizuku", msg)
        runCatching { diagLogger?.invoke(msg) }
    }

    // Identitas record user-service di server Shizuku adalah
    // package:tag. Tag lama "shell" (v1.0.0/v1.0.1) bisa menempel
    // ke record/proses basi yang tidak pernah memanggil connected;
    // tag baru memaksa record segar, record lama dibuang eksplisit.
    private const val SERVICE_TAG = "optmobileku-shell-v2"
    private const val OLD_SERVICE_TAG = "shell"

    @Volatile
    private var oldRecordRemoved = false

    private fun serviceArgs(context: Context, tag: String): UserServiceArgs =
        UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
            .version(BuildConfig.VERSION_CODE)
            .processNameSuffix("shell")
            .daemon(false)
            .debuggable(BuildConfig.DEBUG)
            .tag(tag)

    @Volatile
    private var service: IShellService? = null

    @Volatile
    private var bound = false

    @Volatile
    private var appContext: Context? = null

    /** Jalur eksekusi yang sedang dipakai; hero/Log menyebutnya jujur. */
    enum class Mode { NONE, USER_SERVICE, FALLBACK }

    @Volatile
    var mode: Mode = Mode.NONE
        private set

    // Fallback proses langsung (newProcess): dipakai bila proses
    // user-service gagal start di server (lapangan v1.0.3: bind
    // timeout 20 dtk tanpa onServiceConnected, tanpa R8 sekalipun).
    // preferFallback diingat per proses aplikasi agar buka
    // berikutnya langsung probe fallback, tidak menunggu bind lagi.
    @Volatile
    private var fallbackReady = false

    @Volatile
    private var preferFallback = false

    private val activeRemote = AtomicReference<IRemoteProcess?>(null)
    private val activeRemoteCancelled = AtomicBoolean(false)

    private fun clearFallback() {
        fallbackReady = false
        if (mode == Mode.FALLBACK) mode = Mode.NONE
    }

    // --- Keadaan bind (semua diakses di bawah bindLock) ---
    private val bindLock = ReentrantLock()
    private var bindingInFlight = false
    private var pendingCallbacks = mutableListOf<(Boolean, String?) -> Unit>()
    private var activeConnection: ServiceConnection? = null
    private var activeArgs: UserServiceArgs? = null
    private var activeBinder: IBinder? = null
    private var deathRecipient: IBinder.DeathRecipient? = null
    private var bindGeneration = 0
    // Cooldown sesudah bind gagal: pemanggil otomatis (listener
    // binder, sticky, refresh status) tidak boleh memicu percobaan
    // beruntun — log lapangan v1.0.2 menunjukkan puluhan bind dalam
    // semenit. Tombol Segarkan eksplisit (rebind) melewati cooldown,
    // tapi tetap tidak membatalkan bind yang sedang berjalan.
    private var lastBindFailureAt = 0L
    private var lastBindError: String? = null
    private const val BIND_FAILURE_COOLDOWN_MS = 10_000L
    private const val BIND_TIMEOUT_MS = 6_000L
    private const val OUTPUT_CAP_BYTES = 256 * 1024

    /**
     * Pasang listener binder Shizuku sekali (dari OptApplication).
     * Binder mati -> state dibersihkan; binder diterima lagi + izin ada
     * -> bind ulang proaktif, tanpa restart aplikasi.
     */
    fun init(context: Context) {
        appContext = context.applicationContext
        runCatching {
            Shizuku.addBinderDeadListener {
                clearService(null, unbindOld = false)
                clearFallback()
                preferFallback = false
            }
        }
        runCatching {
            Shizuku.addBinderReceivedListenerSticky {
                val ctx = appContext
                if (ctx != null) {
                    val perm = runCatching { Shizuku.checkSelfPermission() }
                        .getOrDefault(PackageManager.PERMISSION_DENIED)
                    if (perm == PackageManager.PERMISSION_GRANTED && !isReady()) {
                        ensureBound(ctx) { _, _ -> }
                    }
                }
            }
        }
    }

    fun isShizukuAppInstalled(context: Context): Boolean =
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(SHIZUKU_PKG, 0)
            true
        }.getOrDefault(false)

    fun state(context: Context): State {
        // Binder yang sudah mati tidak boleh menyamar READY.
        val svc = service
        if (bound && svc != null && !runCatching { svc.asBinder().isBinderAlive }.getOrDefault(false)) {
            clearService(svc.asBinder(), unbindOld = false)
        }
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            return if (isShizukuAppInstalled(context)) State.NOT_RUNNING else State.NOT_INSTALLED
        }
        val perm = runCatching { Shizuku.checkSelfPermission() }.getOrDefault(PackageManager.PERMISSION_DENIED)
        if (perm != PackageManager.PERMISSION_GRANTED) return State.DENIED
        if (bound && service != null) return State.READY
        if (fallbackReady) return State.READY
        return State.NOT_BOUND
    }

    fun isReady(): Boolean {
        val svc = service
        if (bound && svc != null &&
            runCatching { svc.asBinder().isBinderAlive }.getOrDefault(false)
        ) return true
        // Fallback hidup selama binder server Shizuku hidup; binder
        // mati membersihkannya lewat listener di init().
        return fallbackReady &&
            runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    }

    fun requestPermission() {
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    /**
     * Buka aplikasi Shizuku langsung (onboarding: start/pairing ada di
     * sana). False bila Shizuku tidak terpasang/tidak punya layar
     * peluncur — pemanggil menampilkan jalan lain, bukan crash.
     */
    fun openShizukuApp(context: Context): Boolean {
        val intent = runCatching {
            context.packageManager.getLaunchIntentForPackage(SHIZUKU_PKG)
        }.getOrNull() ?: return false
        return runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    fun openInStore(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$SHIZUKU_PKG"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$SHIZUKU_PKG"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    /**
     * Pastikan user-service ter-bind. Callback tiba di thread binder
     * (atau thread pemanggil bila sudah siap/gagal seketika) tepat
     * sekali. Panggilan bersamaan mengantre pada bind yang sama —
     * tidak ada bind ganda UI vs tile.
     */
    fun ensureBound(context: Context, cb: (ok: Boolean, err: String?) -> Unit) =
        ensureBoundInternal(context, listOf(cb))

    /**
     * Bind ulang BERSIH atas permintaan eksplisit user (tombol
     * Segarkan saat NOT_BOUND). Bila bind sedang berjalan, callback
     * hanya antre pada bind itu — generasi TIDAK dibatalkan dan
     * bindUserService TIDAK dipanggil lagi (spam v1.0.2). Bila tidak
     * ada bind berjalan, koneksi lama di-unbind remove=true agar
     * catatan user-service di server dibuang, lalu satu bind baru.
     */
    fun rebind(context: Context, cb: (ok: Boolean, err: String?) -> Unit) {
        appContext = context.applicationContext
        if (isReady()) {
            cb(true, null)
            return
        }
        var oldArgs: UserServiceArgs? = null
        var oldConn: ServiceConnection? = null
        var queueFull = false
        var queuedRebind = false
        bindLock.withReentrantLock {
            if (bindingInFlight) {
                // Satu bind in-flight mutlak: Segarkan selama bind
                // berjalan hanya antre callback. Membatalkan generasi
                // di sini adalah sumber spam bind v1.0.2 — tiap
                // ketukan/listener memulai bindUserService baru
                // sementara yang lama belum timeout.
                if (pendingCallbacks.size < 32) {
                    pendingCallbacks += cb
                    queuedRebind = true
                } else {
                    // Antrean penuh: callback TETAP dipanggil gagal di
                    // bawah — membuangnya diam-diam membuat pemanggil
                    // (tile) macet permanen menunggu.
                    queueFull = true
                }
                return@withReentrantLock
            }
            oldArgs = activeArgs
            oldConn = activeConnection
            activeArgs = null
            activeConnection = null
        }
        if (queueFull) {
            runCatching { cb(false, L10n.s(R.string.ui_bind_queue_full)) }
            return
        }
        // Callback yang antre pada bind berjalan selesai di finishBind.
        if (queuedRebind) return
        clearService(null, unbindOld = false)
        val a = oldArgs
        val c = oldConn
        if (a != null && c != null) {
            runCatching { Shizuku.unbindUserService(a, c, true) }
        }
        // Permintaan eksplisit user: lewati cooldown kegagalan,
        // satu percobaan bersih per ketukan sesudah bind lama selesai.
        ensureBoundInternal(context, listOf(cb), bypassCooldown = true)
    }

    private fun ensureBoundInternal(
        context: Context,
        callbacks: List<(Boolean, String?) -> Unit>,
        bypassCooldown: Boolean = false,
    ) {
        appContext = context.applicationContext
        if (isReady()) {
            callbacks.forEach { runCatching { it(true, null) } }
            return
        }
        val generation: Int
        var cachedError: String? = null
        var overflow: List<(Boolean, String?) -> Unit> = emptyList()
        var queued = false
        bindLock.withReentrantLock {
            if (bindingInFlight) {
                // Antre pada bind yang sama; batasi antrean agar
                // listener yang beruntun tidak menumpuk callback.
                // Yang tidak muat TETAP dipanggil gagal (di bawah),
                // tidak dibuang diam-diam.
                val room = (32 - pendingCallbacks.size).coerceAtLeast(0)
                pendingCallbacks += callbacks.take(room)
                overflow = callbacks.drop(room)
                queued = true
                generation = bindGeneration
                return@withReentrantLock
            }
            if (!bypassCooldown && !preferFallback && lastBindError != null &&
                System.currentTimeMillis() - lastBindFailureAt < BIND_FAILURE_COOLDOWN_MS
            ) {
                // Baru saja gagal: kembalikan sebab yang sama tanpa
                // percobaan baru dan tanpa baris log baru.
                cachedError = lastBindError
                generation = bindGeneration
                return@withReentrantLock
            }
            bindingInFlight = true
            pendingCallbacks = callbacks.toMutableList()
            generation = ++bindGeneration
        }
        if (overflow.isNotEmpty()) {
            overflow.forEach {
                runCatching { it(false, L10n.s(R.string.ui_bind_queue_full)) }
            }
        }
        if (queued) return
        cachedError?.let { err ->
            callbacks.forEach { runCatching { it(false, err) } }
            return
        }
        binderThreads.execute {
            var failure: String? = null
            try {
                stage(
                    L10n.s(R.string.ui_bind_start) + " ping=" +
                        runCatching { Shizuku.pingBinder() }.getOrDefault(false) +
                        " permission=" + runCatching { Shizuku.checkSelfPermission() }.getOrNull() +
                        " server=" + runCatching { Shizuku.getVersion() }.getOrNull() +
                        " uid=" + runCatching { Shizuku.getUid() }.getOrNull(),
                )
                if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
                    failure = L10n.s(R.string.shizuku_service_shizuku_belum_jalan_e5a1a9)
                } else {
                    val perm = runCatching { Shizuku.checkSelfPermission() }
                        .getOrDefault(PackageManager.PERMISSION_DENIED)
                    if (perm != PackageManager.PERMISSION_GRANTED) {
                        failure = L10n.s(R.string.shizuku_izin_shizuku_belum_diberikan_204b82)
                    } else if (isReady()) {
                        finishBind(generation, true, null)
                        return@execute
                    } else if (preferFallback && probeFallback()) {
                        finishBind(generation, true, null)
                        return@execute
                    } else {
                        // Bind singkat saja: proses user-service yang
                        // sehat connected <2 dtk; menunggu 20 dtk
                        // hanya membuat aplikasi mati total di HP
                        // yang prosesnya gagal start (v1.0.3).
                        failure = bindOnce(context, generation, BIND_TIMEOUT_MS)
                        if (failure == null) return@execute // sukses sudah di-finishBind
                        stage(L10n.s(R.string.ui_bind_fallback_try, failure))
                        if (probeFallback()) {
                            finishBind(generation, true, null)
                            return@execute
                        }
                        failure = L10n.s(R.string.ui_bind_fallback_failed, failure)
                    }
                }
            } catch (e: Exception) {
                failure = e.message ?: e.toString()
            }
            finishBind(generation, false, failure ?: L10n.s(R.string.shizuku_gagal_menghubungkan_service_shizuku_711f9b))
        }
    }

    /** Satu percobaan bind; null = sukses (callback sudah dipanggil). */
    private fun bindOnce(context: Context, generation: Int, timeoutMs: Long): String? {
        // Lepas koneksi lama yang sudah mati agar tidak bocor.
        val (oldArgs, oldConn) = bindLock.withReentrantLock {
            val pair = activeArgs to activeConnection
            activeArgs = null
            activeConnection = null
            pair
        }
        if (oldArgs != null && oldConn != null) {
            runCatching { Shizuku.unbindUserService(oldArgs, oldConn, false) }
        }

        // Buang record tag lama sekali per proses + intip record
        // baru: membedakan "server punya record basi" dari "proses
        // shell gagal start" tanpa logcat.
        if (!oldRecordRemoved) {
            oldRecordRemoved = true
            val dummy = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {}
                override fun onServiceDisconnected(name: ComponentName?) {
                stage("onServiceDisconnected")}
            }
            stage(
                L10n.s(R.string.ui_bind_peek_old) + "=" + runCatching {
                    Shizuku.peekUserService(serviceArgs(context, OLD_SERVICE_TAG), dummy)
                }.getOrElse { "err:${it.javaClass.simpleName}" } +
                    " " + L10n.s(R.string.ui_bind_peek_new) + "=" + runCatching {
                        Shizuku.peekUserService(serviceArgs(context, SERVICE_TAG), dummy)
                    }.getOrElse { "err:${it.javaClass.simpleName}" },
            )
            stage(
                L10n.s(R.string.ui_bind_drop_old) + ": " + runCatching {
                    Shizuku.unbindUserService(serviceArgs(context, OLD_SERVICE_TAG), dummy, true)
                    "ok"
                }.getOrElse { "err:${it.javaClass.simpleName}:${it.message}" },
            )
        }

        val latch = CountDownLatch(1)
        val ref = AtomicReference<IBinder?>()
        val args = serviceArgs(context, SERVICE_TAG)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                // Koneksi basi (bind sudah timeout/diganti generasi):
                // langsung unbind, jangan isi state.
                val stale = bindLock.withReentrantLock {
                    generation != bindGeneration || activeConnection !== this
                }
                if (stale) {
                    stage(L10n.s(R.string.ui_bind_stale_ignored))
                    runCatching { Shizuku.unbindUserService(args, this, false) }
                    return
                }
                stage("onServiceConnected: binder=" + (binder != null))
                ref.set(binder)
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                // Hanya koneksi aktif yang boleh membersihkan state;
                // disconnect koneksi lama tidak membunuh yang baru.
                val isActive = bindLock.withReentrantLock { activeConnection === this }
                if (isActive) clearService(null, unbindOld = false)
            }
        }
        bindLock.withReentrantLock {
            activeConnection = conn
            activeArgs = args
        }
        stage(L10n.s(R.string.ui_bind_called, SERVICE_TAG, BuildConfig.VERSION_CODE))
        Shizuku.bindUserService(args, conn)
        stage(L10n.s(R.string.ui_bind_waiting))
        // Spawn proses shell normalnya <2 dtk; batas singkat lalu
        // fallback newProcess. Tunggu berpotong agar generasi basi
        // berhenti segera, tidak menahan thread sampai timeout.
        val deadline = System.currentTimeMillis() + timeoutMs
        var connected = false
        while (System.currentTimeMillis() < deadline) {
            if (latch.await(500, TimeUnit.MILLISECONDS)) {
                connected = true
                break
            }
            val stale = bindLock.withReentrantLock { generation != bindGeneration }
            if (stale) return L10n.s(R.string.ui_bind_cancelled_newer)
        }
        if (!connected) {
            stage(L10n.s(R.string.ui_bind_timeout_stage, timeoutMs / 1000))
            // Lepas penanda koneksi aktif: onServiceConnected yang
            // terlambat akan melihat dirinya bukan koneksi aktif lalu
            // meng-unbind dirinya; koneksi pending tidak bocor.
            // remove=true membuang catatan macet di server agar
            // percobaan berikutnya benar-benar segar.
            bindLock.withReentrantLock {
                if (activeConnection === conn) {
                    activeConnection = null
                    activeArgs = null
                }
            }
            runCatching { Shizuku.unbindUserService(args, conn, true) }
            return L10n.s(R.string.shizuku_timeout_menghubungkan_service_shizuku_30fb88)
        }
        val binder = ref.get() ?: return L10n.s(R.string.shizuku_binder_shizuku_null_b55969)
        val svc = IShellService.Stub.asInterface(binder) ?: return L10n.s(R.string.shizuku_binder_shizuku_null_b55969)
        // Patok UID aplikasi ini sebagai pemilik binder ShellService
        // sebelum service dinyatakan siap (lihat IShellService.Stub).
        // Hasilnya DICEK: exec gagal = belum siap, sebabnya tampil.
        val probe = runCatching { svc.execArgv(arrayOf("true"), 5_000) }
        stage("exec true: " + probe.getOrElse { "err:${it.javaClass.simpleName}:${it.message}" })
        val probeText = probe.getOrNull()
        if (probeText == null || !probeText.contains("<<<EXIT:0>>>")) {
            return L10n.s(
                R.string.ui_bind_probe_failed,
                probeText ?: probe.exceptionOrNull()?.message ?: L10n.s(R.string.ui_no_result),
            )
        }
        val recipient = IBinder.DeathRecipient {
            clearService(binder, unbindOld = false)
        }
        val linked = runCatching { binder.linkToDeath(recipient, 0); true }.getOrDefault(false)
        if (!linked || !binder.isBinderAlive) {
            return L10n.s(R.string.shizuku_binder_shizuku_mati_sebelum_c03c65)
        }
        bindLock.withReentrantLock {
            service = svc
            bound = true
            activeBinder = binder
            deathRecipient = recipient
        }
        mode = Mode.USER_SERVICE
        stage(L10n.s(R.string.ui_bind_ready_service))
        finishBind(generation, true, null)
        return null
    }

    private fun finishBind(generation: Int, ok: Boolean, err: String?) {
        val callbacks: List<(Boolean, String?) -> Unit>
        bindLock.withReentrantLock {
            // Hanya bind yang sedang in-flight yang boleh menyelesaikan
            // antrean; generasi lain berarti antrean ini sudah diganti.
            if (!bindingInFlight || generation != bindGeneration) return
            callbacks = pendingCallbacks
            pendingCallbacks = mutableListOf()
            bindingInFlight = false
            if (ok) {
                lastBindError = null
                lastBindFailureAt = 0L
            } else {
                lastBindError = err
                lastBindFailureAt = System.currentTimeMillis()
            }
        }
        if (!ok) {
            // Satu baris Log per percobaan gagal, dicatat di sini
            // saja — bukan per callback antrean (v1.0.2: belasan
            // baris Failed untuk satu timeout). UI hanya
            // menampilkan err di hero.
            stage(L10n.s(R.string.ui_bind_failed_stage, err))
        }
        callbacks.forEach { runCatching { it(ok, err) } }
    }

    /**
     * Bersihkan state service. Bila [expectedBinder] diisi, hanya
     * bersihkan bila binder aktif masih yang itu (kematian koneksi lama
     * tidak membunuh koneksi baru yang sehat).
     */
    private fun clearService(expectedBinder: IBinder?, unbindOld: Boolean) {
        var oldArgs: UserServiceArgs? = null
        var oldConn: ServiceConnection? = null
        bindLock.withReentrantLock {
            if (expectedBinder != null && activeBinder !== expectedBinder) return
            val binder = activeBinder
            val recipient = deathRecipient
            if (binder != null && recipient != null) {
                runCatching { binder.unlinkToDeath(recipient, 0) }
            }
            service = null
            bound = false
            activeBinder = null
            deathRecipient = null
            if (unbindOld) {
                oldArgs = activeArgs
                oldConn = activeConnection
                activeArgs = null
                activeConnection = null
            }
        }
        val a = oldArgs
        val c = oldConn
        if (a != null && c != null) {
            runCatching { Shizuku.unbindUserService(a, c, false) }
        }
    }

    // ---------- Serialisasi aksi ----------

    private val actionMutex = Mutex()

    private class ActionLockElement : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<ActionLockElement>
    }

    /**
     * Jalankan satu AKSI mutasi utuh (preset, Pulihkan Semua, profil,
     * tweak) secara serial terhadap aksi mutasi lain dari UI/tile/tab
     * mana pun. Panggilan bersarang di korutin yang sama (applyPreset
     * memanggil setAnimationScale dst.) tidak deadlock: elemen konteks
     * menandai kunci sudah dipegang.
     */
    suspend fun <T> serialized(block: suspend () -> T): T {
        if (currentCoroutineContext()[ActionLockElement.Key] != null) return block()
        return actionMutex.withLock {
            withContext(ActionLockElement()) { block() }
        }
    }

    // ---------- Eksekusi ----------

    /**
     * Hook log eksekusi: dipanggil untuk SETIAP perintah yang lewat
     * execBlocking/execArgvBlocking — (perintah, kode exit, output
     * mentah, durasi ms). Kode exit null = perintah tidak sempat jalan
     * (service belum siap). Diisi OptApplication dengan penulis ke
     * OptStore; ShizukuCtl sendiri tidak tahu-menahu soal penyimpanan.
     */
    @Volatile
    var execLogger: ((cmd: String, exitCode: Int?, output: String, durationMs: Long) -> Unit)? = null

    private fun logExec(cmd: String, exitCode: Int?, output: String, startedAt: Long) {
        runCatching {
            execLogger?.invoke(cmd, exitCode, output, System.currentTimeMillis() - startedAt)
        }
    }

    /** Kuotasi satu argumen untuk tampilan log / perintah shell konstan. */
    fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    // Perintah internal diserialisasi per perintah juga, sebagai pagar
    // kedua di bawah serialisasi aksi (mis. baca status vs tulis).
    private val execLock = ReentrantLock()

    /**
     * Jalankan perintah shell bebas dan tunggu hasilnya. HARUS dari
     * background thread. Null bila service belum siap.
     * Jalur ini untuk Terminal + perintah konstan internal TANPA nilai
     * interpolasi; fitur internal wajib [execArgvBlocking].
     *
     * Ikut [execLock] yang sama dengan argv internal: shell bebas
     * tidak menyela perintah internal yang sedang jalan, dan slot
     * proses aktif di service hanya diisi satu run dalam satu waktu
     * sehingga tombol Berhenti membunuh proses yang benar.
     */
    fun execBlocking(
        cmd: String,
        timeoutMs: Int = TIMEOUT_TERMINAL_MS,
        checkCancelled: (() -> Boolean)? = null,
    ): ShellResult? {
        val startedAt = System.currentTimeMillis()
        return execLock.withReentrantLock {
            // Dibatalkan selagi antre execLock: jangan mulai sama sekali.
            if (checkCancelled?.invoke() == true) {
                val res = ShellResult("", -996, cancelled = true)
                logExec(cmd, res.exitCode, res.output, startedAt)
                return@withReentrantLock res
            }
            if (checkCancelled != null) terminalStarted = true
            val s = service
            if ((s == null || !bound) && fallbackReady) {
                if (cmd.isBlank() || cmd.length > 64 * 1024 || cmd.contains('\u0000')) {
                    val res = ShellResult(L10n.s(R.string.ui_error_cmd_rejected), -997)
                    logExec(cmd, res.exitCode, res.output, startedAt)
                    return@withReentrantLock res
                }
                val res = runRemote(arrayOf("sh", "-c", cmd), timeoutMs, cancellable = true)
                logExec(cmd, res.exitCode, res.output, startedAt)
                return@withReentrantLock res
            }
            if (s == null || !bound) {
                logExec(cmd, null, "", startedAt)
                null
            } else {
                var failure: ShellResult? = null
                val raw: String? = try {
                    s.execTimed(cmd, timeoutMs)
                } catch (e: DeadObjectException) {
                    failure = binderDeadResult(cmd, s, e, startedAt)
                    null
                } catch (e: RemoteException) {
                    failure = binderDeadResult(cmd, s, e, startedAt)
                    null
                } catch (e: Exception) {
                    val res = ShellResult("ERROR: ${e.message}", -1)
                    logExec(cmd, res.exitCode, res.output, startedAt)
                    failure = res
                    null
                }
                if (raw != null) {
                    val res = parseResult(raw)
                    logExec(cmd, res.exitCode, res.output, startedAt)
                    res
                } else {
                    failure
                }
            }
        }
    }

    /**
     * Jalankan perintah Terminal di bawah serialisasi AKSI yang sama
     * dengan preset/Pulihkan/profil: perintah Terminal tidak menyela
     * mutasi internal di tengah jalan, dan mutasi internal menunggu
     * perintah Terminal selesai (atau dihentikan tombol Berhenti).
     */
    // Token batal per-run Terminal, didaftarkan SEBELUM antre
    // serialisasi: Berhenti saat perintah masih antre (di belakang
    // aksi internal panjang) membatalkannya sebelum sempat jalan,
    // bukan gagal lalu perintah tetap dieksekusi belakangan.
    private val terminalCancelRequested = AtomicBoolean(false)
    @Volatile
    private var terminalRunRegistered = false
    @Volatile
    private var terminalStarted = false

    suspend fun execTerminalSerialized(cmd: String): ShellResult? {
        terminalCancelRequested.set(false)
        terminalStarted = false
        terminalRunRegistered = true
        try {
            return serialized {
                if (terminalCancelRequested.get()) {
                    ShellResult("", -996, cancelled = true)
                } else {
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        execBlocking(cmd, checkCancelled = { terminalCancelRequested.get() })
                    }
                }
            }
        } finally {
            terminalRunRegistered = false
            terminalCancelRequested.set(false)
        }
    }

    /**
     * Jalankan perintah internal sebagai argv (tanpa shell): setiap
     * nilai adalah satu argumen utuh, metakarakter shell tidak berarti
     * apa-apa. HARUS dari background thread. Null bila belum siap.
     */
    fun execArgvBlocking(argv: List<String>, timeoutMs: Int = TIMEOUT_INTERNAL_MS): ShellResult? {
        val display = argv.joinToString(" ") { shellQuote(it) }
        val startedAt = System.currentTimeMillis()
        return execLock.withReentrantLock {
            val s = service
            if ((s == null || !bound) && fallbackReady) {
                // argv langsung ke newProcess: tanpa shell, nilai
                // tidak pernah ditafsirkan sebagai kode.
                if (argv.isEmpty() || argv.any { it.contains('\u0000') || it.length > 16 * 1024 }) {
                    val res = ShellResult(L10n.s(R.string.ui_error_argv_rejected), -997)
                    logExec(display, res.exitCode, res.output, startedAt)
                    return@withReentrantLock res
                }
                val res = runRemote(argv.toTypedArray(), timeoutMs, cancellable = false)
                logExec(display, res.exitCode, res.output, startedAt)
                return@withReentrantLock res
            }
            if (s == null || !bound) {
                logExec(display, null, "", startedAt)
                null
            } else {
                var failure: ShellResult? = null
                val raw: String? = try {
                    s.execArgv(argv.toTypedArray(), timeoutMs)
                } catch (e: DeadObjectException) {
                    failure = binderDeadResult(display, s, e, startedAt)
                    null
                } catch (e: RemoteException) {
                    failure = binderDeadResult(display, s, e, startedAt)
                    null
                } catch (e: Exception) {
                    val res = ShellResult("ERROR: ${e.message}", -1)
                    logExec(display, res.exitCode, res.output, startedAt)
                    failure = res
                    null
                }
                if (raw != null) {
                    val res = parseResult(raw)
                    logExec(display, res.exitCode, res.output, startedAt)
                    res
                } else {
                    failure
                }
            }
        }
    }

    /**
     * Tombol Berhenti Terminal: minta service membunuh pohon proses
     * shell bebas yang sedang jalan. False bila tidak ada yang jalan
     * atau service versi lama belum mengenal transaksi ini (hasil
     * perintah yang jalan tetap kembali lewat execBlocking).
     * Panggil dari background thread.
     */
    fun cancelTerminal(): Boolean {
        // Perintah terdaftar tapi belum jalan (antre): tandai token,
        // itu pembatalan yang sah — perintah tidak akan dimulai.
        if (terminalRunRegistered && !terminalStarted) {
            terminalCancelRequested.set(true)
            return true
        }
        val remote = activeRemote.get()
        if (remote != null) {
            activeRemoteCancelled.set(true)
            return runCatching { remote.destroy(); true }.getOrDefault(false)
        }
        val s = service ?: return false
        if (!bound) return false
        return runCatching { s.cancelCurrent() }.getOrDefault(false)
    }

    // ---------- Fallback proses langsung (newProcess) ----------

    /**
     * Probe fallback: jalankan `id` lewat IShizukuService.newProcess
     * (AIDL server; fasad Shizuku 13.1.5 tidak mengeksposnya, binder
     * diambil dari Shizuku.getBinder()). Sukses hanya bila exit 0
     * dan uid shell/root terbaca — bukan siap palsu.
     */
    private fun probeFallback(): Boolean {
        stage("fallback: probe newProcess id")
        val res = runRemote(arrayOf("id"), 5_000, cancellable = false)
        val ok = res.exitCode == 0 &&
            (res.output.contains("uid=2000") || res.output.contains("uid=0"))
        stage(
            "fallback: probe exit=" + res.exitCode + " output=" +
                res.output.lineSequence().firstOrNull().orEmpty().take(80),
        )
        if (ok) {
            fallbackReady = true
            preferFallback = true
            mode = Mode.FALLBACK
            stage(L10n.s(R.string.ui_bind_ready_fallback))
        } else {
            clearFallback()
        }
        return ok
    }

    /**
     * Satu proses remote: stdin langsung EOF, stdout+stderr dikuras
     * dua thread dengan cap gabungan 256 KB (sisanya dibuang, pipe
     * tidak blokir), timeout/cancel menghancurkan proses remote,
     * exit code asli. Pemanggil memegang execLock.
     */
    private fun runRemote(
        argv: Array<String>,
        timeoutMs: Int,
        cancellable: Boolean,
    ): ShellResult {
        val timeout = timeoutMs.coerceIn(1_000, 600_000).toLong()
        val remote: IRemoteProcess = try {
            val binder = Shizuku.getBinder()
                ?: return ShellResult(L10n.s(R.string.ui_error_no_binder), -2, binderDead = true)
            val server = IShizukuService.Stub.asInterface(binder)
                ?: return ShellResult(L10n.s(R.string.ui_error_unknown_service), -2, binderDead = true)
            server.newProcess(argv, null, null)
                ?: return ShellResult(L10n.s(R.string.ui_error_newprocess_null), -1)
        } catch (e: DeadObjectException) {
            clearFallback()
            return ShellResult(L10n.s(R.string.ui_error_disconnected, e.message), -2, binderDead = true)
        } catch (e: RemoteException) {
            return ShellResult(L10n.s(R.string.ui_error_newprocess_failed, e.message), -1)
        } catch (e: Exception) {
            return ShellResult(L10n.s(R.string.ui_error_newprocess_failed, e.message), -1)
        }

        if (cancellable) {
            activeRemoteCancelled.set(false)
            activeRemote.set(remote)
        }
        val stored = ByteArrayOutputStream()
        val totalBytes = AtomicLong(0)
        fun reader(stream: InputStream?): Thread? {
            if (stream == null) return null
            return Thread {
                try {
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        synchronized(stored) {
                            totalBytes.addAndGet(n.toLong())
                            val room = OUTPUT_CAP_BYTES - stored.size()
                            if (room > 0) stored.write(buf, 0, minOf(n, room))
                        }
                    }
                } catch (_: Exception) {
                    // Pipe ditutup saat proses dihancurkan — wajar.
                }
            }.apply { isDaemon = true; start() }
        }
        var outThread: Thread? = null
        var errThread: Thread? = null
        try {
            // stdin EOF seketika: perintah pembaca stdin tidak menggantung.
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(remote.outputStream).close()
            }
            outThread = reader(
                runCatching {
                    ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream)
                }.getOrNull(),
            )
            errThread = reader(
                runCatching {
                    ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream)
                }.getOrNull(),
            )
            val deadline = System.currentTimeMillis() + timeout
            var timedOut = false
            var cancelled = false
            while (true) {
                val alive = runCatching { remote.alive() }.getOrDefault(false)
                if (!alive) break
                if (cancellable && activeRemoteCancelled.get()) {
                    cancelled = true
                    runCatching { remote.destroy() }
                    break
                }
                if (System.currentTimeMillis() >= deadline) {
                    timedOut = true
                    runCatching { remote.destroy() }
                    break
                }
                Thread.sleep(50)
            }
            // Beri proses yang dihancurkan waktu mati sebelum exitValue.
            val graceDeadline = System.currentTimeMillis() + 2_000
            while (runCatching { remote.alive() }.getOrDefault(false) &&
                System.currentTimeMillis() < graceDeadline
            ) {
                Thread.sleep(50)
            }
            outThread?.join(700)
            errThread?.join(700)
            val bytes = synchronized(stored) { stored.toByteArray() }
            val truncated = totalBytes.get() > bytes.size
            val text = String(bytes, Charsets.UTF_8).trim()
            return when {
                cancelled -> ShellResult(text, -996, truncated = truncated, cancelled = true)
                timedOut -> ShellResult(text, -998, truncated = truncated, timedOut = true)
                else -> ShellResult(
                    text,
                    runCatching { remote.exitValue() }.getOrDefault(-999),
                    truncated = truncated,
                )
            }
        } catch (e: DeadObjectException) {
            clearFallback()
            return ShellResult(L10n.s(R.string.ui_error_disconnected, e.message), -2, binderDead = true)
        } catch (e: Exception) {
            return ShellResult(L10n.s(R.string.ui_error_remote_failed, e.message), -1)
        } finally {
            if (cancellable) activeRemote.compareAndSet(remote, null)
        }
    }

    private fun binderDeadResult(
        display: String,
        svc: IShellService,
        e: Exception,
        startedAt: Long,
    ): ShellResult {
        // Binder mati: bersihkan state agar ensureBound berikutnya
        // benar-benar bind ulang (bukan READY palsu), dan laporkan
        // hasil tidak pasti — perintah mungkin sempat jalan.
        clearService(runCatching { svc.asBinder() }.getOrNull(), unbindOld = false)
        val res = ShellResult(
            L10n.s(R.string.shizuku_error_shizuku_terputus_di_f4fb54, e.message),
            -2,
            binderDead = true,
        )
        logExec(display, res.exitCode, res.output, startedAt)
        return res
    }

    private fun parseResult(raw: String): ShellResult {
        val marker = "<<<EXIT:"
        val idx = raw.lastIndexOf(marker)
        if (idx < 0) return ShellResult(raw.trim(), -1)
        val codeStr = raw.substring(idx + marker.length).removeSuffix(">>>").trim()
        var output = raw.substring(0, idx).trim()
        var truncated = false
        if (output.endsWith("<<<TRUNCATED>>>")) {
            truncated = true
            output = output.removeSuffix("<<<TRUNCATED>>>").trim()
        }
        val code = codeStr.toIntOrNull() ?: -1
        return ShellResult(
            output, code,
            truncated = truncated,
            timedOut = code == -998,
            cancelled = code == -996,
        )
    }
}
