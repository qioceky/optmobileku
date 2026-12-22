package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.R

/**
 * Klasifikator perintah Terminal berbasis token (bukan substring).
 *
 * Perintah dipecah per segmen shell (`;`, `&&`, `||`, `|`, `&`,
 * baris baru) dengan menghormati kutip, lalu kata kerja + flag +
 * target tiap segmen dinilai. Karena itu `echo reboot` dan
 * `grep wipe berkas` tidak salah alarm, sedangkan `rm -r -f`,
 * `rm  -Rf`, `cmd package uninstall`, dan `curl … | sh` tertangkap.
 *
 * Tingkat: 0 = jalan langsung, 1 = konfirmasi biasa,
 * 2 = konfirmasi kuat (ketik JALANKAN di UI). Klasifikator hanya
 * menambah konfirmasi, tidak pernah memblokir perintah user.
 * Indireksi yang tidak bisa dinilai pasti (`$()`, backtick, `eval`,
 * kata kerja dari variabel) naik tingkat, bukan lolos diam-diam.
 */
object CommandGuard {

    data class Verdict(val level: Int, val reasons: List<String>) {
        val needsConfirm: Boolean get() = level > 0
        val strong: Boolean get() = level >= 2
    }

    private data class Segment(val operatorBefore: String, val tokens: List<String>)

    fun classify(cmd: String): Verdict {
        var level = 0
        val reasons = mutableListOf<String>()
        fun raise(l: Int, reason: String) {
            if (l > level) level = l
            if (reason !in reasons) reasons += reason
        }

        // Substitusi perintah: nilai isinya juga, dan tandai indireksinya.
        val substitution = Regex("""\$\(([^()]*)\)|`([^`]*)`""").findAll(cmd)
        var hasSubstitution = false
        for (m in substitution) {
            hasSubstitution = true
            val inner = m.groupValues[1].ifEmpty { m.groupValues[2] }
            if (inner.isNotBlank()) {
                val innerVerdict = classify(inner)
                innerVerdict.reasons.forEach { raise(innerVerdict.level, it) }
            }
        }
        if (hasSubstitution) {
            raise(1, L10n.s(R.string.guard_mengandung_substitusi_perintah_backtick_69e5b8))
        }

        // Normalisasi akalan pemisah: rm${IFS}-rf / rm$IFS-rf harus
        // terbaca sebagai dua token, bukan kata kerja tak dikenal.
        val normalizedCmd = cmd
            .replace("\${IFS}", " ")
            .replace(Regex("\\\$IFS(?![A-Za-z0-9_])"), " ")
        val segments = splitSegments(normalizedCmd)
        var previousVerb: String? = null
        for (segment in segments) {
            val tokens = segment.tokens
            if (tokens.isEmpty()) continue

            // Redireksi penimpa berkas: `> berkas` memotong isi lama.
            for ((i, tok) in tokens.withIndex()) {
                if (tok == ">" || tok == ">>") {
                    val target = tokens.getOrNull(i + 1)
                    if (target != null && target != "/dev/null" && !target.startsWith("&")) {
                        if (tok == ">") {
                            raise(1, L10n.s(R.string.guard_menimpa_memotong_berkas_9aa1c5, target))
                        } else {
                            raise(1, L10n.s(R.string.guard_menambah_isi_berkas_c60403, target))
                        }
                    }
                }
            }

            var idx = 0
            // Lewati penugasan env dan pembungkus umum. `env` hanya
            // pembungkus bila diikuti perintah lain (env rm ...);
            // `env` sendirian / env -i tetap baca-saja di bawah.
            // Opsi env yang membawa nilai (-u NAMA, -C DIR) dilewati
            // beserta nilainya agar kata kerja aslinya yang dinilai.
            while (idx < tokens.size) {
                val tok = tokens[idx]
                when {
                    Regex("""^[A-Za-z_][A-Za-z0-9_]*=""").containsMatchIn(tok) -> idx++
                    tok in setOf("command", "exec", "nohup", "time", "busybox", "toybox") -> idx++
                    tok.substringAfterLast('/').lowercase() == "env" -> {
                        var j = idx + 1
                        while (j < tokens.size) {
                            val o = tokens[j]
                            when {
                                o == "--" -> { j++; break }
                                o in setOf("-u", "--unset", "-C", "--chdir", "-S", "--split-string") -> j += 2
                                o.startsWith("-") && o.length > 1 -> j++
                                Regex("""^[A-Za-z_][A-Za-z0-9_]*=""").containsMatchIn(o) -> j++
                                else -> break
                            }
                        }
                        if (j < tokens.size) {
                            raise(1, L10n.s(R.string.guard_menjalankan_perintah_lewat_pembungkus_396590))
                            idx = j
                        } else {
                            break // env tanpa perintah: baca-saja
                        }
                    }
                    else -> break
                }
            }
            if (idx >= tokens.size) continue
            val rawVerb = tokens[idx]
            val verb = rawVerb.substringAfterLast('/').lowercase()
            val args = tokens.drop(idx + 1)
            val flags = args.filter { it.startsWith("-") && it.length > 1 }
            val flagLetters = flags
                .filter { !it.startsWith("--") }
                .joinToString("") { it.removePrefix("-") }
                .lowercase()
            val longFlags = flags.filter { it.startsWith("--") }.map { it.lowercase() }
            val targets = args.filter { !it.startsWith("-") }

            // Unduh-lalu-jalankan: curl/wget dipipa ke shell.
            if (segment.operatorBefore == "|" && verb in setOf("sh", "bash", "ash", "zsh") &&
                previousVerb in setOf("curl", "wget")
            ) {
                raise(2, L10n.s(R.string.guard_mengunduh_lalu_langsung_menjalankan_6af3ee))
            }
            previousVerb = verb

            if (rawVerb.startsWith("$") || '$' in rawVerb || '{' in rawVerb) {
                val recursiveForce = ('r' in flagLetters && 'f' in flagLetters)
                raise(
                    if (recursiveForce) 2 else 1,
                    L10n.s(R.string.guard_kata_kerja_berasal_dari_60dcfe, rawVerb),
                )
                continue
            }

            when (verb) {
                // Baca-saja: kata berbahaya sebagai argumen bukan aksi.
                "echo", "printf", "grep", "egrep", "fgrep", "ls", "cat", "head",
                "tail", "getprop", "dumpsys", "ps", "df", "du", "id", "whoami",
                "pwd", "date", "uname", "which", "type", "printenv", "env",
                "logcat", "top", "ping", "ip", "ifconfig", "netstat", "ss",
                "stat", "file", "wc", "sort", "uniq", "cut",
                "tr", "less", "more", "true", "false", "test", "[", "cd",
                "export", "alias", "history", "clear", "sleep", "seq", "yes",
                "md5sum", "sha1sum", "sha256sum", "base64", "xxd", "hexdump",
                "od", "strings", "readlink", "realpath", "basename", "dirname",
                -> Unit

                "rm" -> {
                    val recursive = 'r' in flagLetters || "--recursive" in longFlags
                    val force = 'f' in flagLetters || "--force" in longFlags
                    val wideTarget = targets.any {
                        it in setOf("/", "/sdcard", "/sdcard/", "~", ".", "..", "*") ||
                            it.endsWith("/*") || it == "/data" || it == "/system"
                    }
                    val targetText = targets.joinToString(" ").ifEmpty { L10n.s(R.string.guard_tanpa_target_terbaca_4bae9c) }
                    if (recursive || wideTarget) {
                        raise(2, L10n.s(R.string.guard_menghapus_rekursif_ed3637, if (force) L10n.s(R.string.misc_paksa_b8d655) else "", targetText))
                    } else {
                        raise(1, L10n.s(R.string.guard_menghapus_berkas_permanen_7f35e6, targetText))
                    }
                }
                "rmdir", "unlink", "shred", "truncate" ->
                    raise(1, "Menghapus/memotong: ${targets.joinToString(" ")}")
                "dd" -> raise(2, L10n.s(R.string.guard_menulis_mentah_ke_perangkat_718975, args.joinToString(" ")))
                "mkfs", "mke2fs", "mkfs.ext4", "mkfs.f2fs", "mkfs.vfat", "format",
                "fdisk", "parted", "tune2fs", "resize2fs", "flash_image",
                "wipe", "blkdiscard",
                -> raise(2, L10n.s(R.string.guard_memformat_menghapus_partisi_atau_20db4c, verb))
                "reboot", "shutdown", "poweroff", "halt" ->
                    raise(2, L10n.s(R.string.guard_hp_akan_sekarang_d2b923, if (verb == "reboot") "restart" else L10n.s(R.string.misc_mati_b31b9b)))
                "setprop", "resetprop" -> {
                    val key = targets.firstOrNull().orEmpty()
                    val dangerous = key.startsWith("persist.") || key.startsWith("ro.") ||
                        key in setOf("sys.powerctl", "ctl.stop", "ctl.restart") ||
                        key.startsWith("dalvik.vm") || key.startsWith("debug.")
                    if (key == "sys.powerctl") {
                        raise(2, L10n.s(R.string.guard_memerintahkan_power_restart_lewat_f4ed0a))
                    } else if (dangerous) {
                        raise(2, L10n.s(R.string.guard_mengubah_properti_sistem_sensitif_665dfe, key))
                    } else {
                        raise(1, L10n.s(R.string.guard_mengubah_properti_sistem_943e20, key))
                    }
                }
                "pm" -> classifyPm(args, "pm") { l, r -> raise(l, r) }
                "cmd" -> classifyCmd(args) { l, r -> raise(l, r) }
                "am" -> {
                    when (targets.firstOrNull()?.lowercase()) {
                        "force-stop", "kill", "kill-all" ->
                            raise(1, L10n.s(R.string.guard_menghentikan_paksa_aplikasi_162b82, targets.getOrNull(1) ?: ""))
                        "broadcast", "start", "startservice", "start-activity" ->
                            raise(1, L10n.s(R.string.guard_memulai_komponen_broadcast_561348, args.joinToString(" ")))
                        else -> Unit
                    }
                }
                "settings" -> {
                    when (targets.firstOrNull()?.lowercase()) {
                        "put", "delete" -> {
                            val nsKey = targets.drop(1).take(2).joinToString("/")
                            if (targets.getOrNull(2) in setOf(
                                    "android_id", "enabled_accessibility_services",
                                    "default_input_method", "device_provisioned",
                                )
                            ) {
                                raise(2, L10n.s(R.string.guard_mengubah_kunci_pengaturan_sensitif_7af5a7, nsKey))
                            } else {
                                raise(1, L10n.s(R.string.guard_mengubah_pengaturan_7b0162, nsKey))
                            }
                        }
                        else -> Unit // get/list baca-saja
                    }
                }
                "svc" -> {
                    val what = targets.joinToString(" ").lowercase()
                    when {
                        what.contains("power") &&
                            (what.contains("shutdown") || what.contains("reboot")) ->
                            raise(2, L10n.s(R.string.guard_hp_akan_mati_restart_6681cb))
                        targets.any { it.lowercase() in setOf("disable", "enable") } ->
                            raise(1, L10n.s(R.string.guard_mengubah_layanan_svc_f05229, what))
                        else -> Unit
                    }
                }
                "chmod", "chown", "chgrp" -> {
                    val recursive = 'r' in flagLetters || "--recursive" in longFlags
                    if (recursive) {
                        raise(2, L10n.s(R.string.guard_mengubah_izin_kepemilikan_rekursif_093bcb, targets.joinToString(" ")))
                    } else {
                        raise(1, L10n.s(R.string.guard_mengubah_izin_kepemilikan_22fb32, targets.joinToString(" ")))
                    }
                }
                "mv" -> raise(1, "Memindah/menimpa: ${targets.joinToString(" → ")}")
                "tee" -> {
                    val files = targets.filter { it != "/dev/null" }
                    if (files.isNotEmpty()) {
                        raise(1, L10n.s(R.string.guard_menulis_menimpa_berkas_lewat_1202a1, files.joinToString(" ")))
                    }
                }
                "cp", "install", "ln" -> {
                    if (targets.firstOrNull() == "/dev/null" && targets.size > 1) {
                        raise(1, L10n.s(R.string.guard_menimpa_berkas_dengan_isi_b53f0d, targets.drop(1).joinToString(" ")))
                    } else if (targets.any { it.startsWith("/system") || it.startsWith("/data/") }) {
                        raise(1, L10n.s(R.string.guard_menyalin_ke_lokasi_sistem_bdaef5, targets.joinToString(" ")))
                    }
                }
                "find" -> {
                    when {
                        "-delete" in args -> raise(2, L10n.s(R.string.guard_menghapus_semua_hasil_find_e169b9, targets.firstOrNull() ?: ""))
                        args.any { it in setOf("-exec", "-execdir", "-ok", "-okdir") } -> {
                            val at = args.indexOfFirst {
                                it in setOf("-exec", "-execdir", "-ok", "-okdir")
                            }
                            val execVerb = args.getOrNull(at + 1)
                                ?.substringAfterLast('/')?.lowercase()
                            val execArgs = args.drop(at + 2)
                            val recursiveForce = execArgs.any {
                                it.startsWith("-") && 'r' in it.lowercase() && 'f' in it.lowercase()
                            }
                            if (execVerb == "rm") {
                                raise(
                                    if (recursiveForce) 2 else 2,
                                    L10n.s(R.string.guard_menghapus_lewat_find_rm_2beaab, args[at]),
                                )
                            } else {
                                raise(1, L10n.s(R.string.guard_menjalankan_perintah_per_hasil_91ac32, args[at]))
                            }
                        }
                        else -> Unit
                    }
                }
                "curl", "wget" -> raise(1, L10n.s(R.string.guard_mengunduh_dari_jaringan_periksa_dc2de5, verb))
                "sh", "bash", "ash", "zsh", "source", "." -> {
                    val cIdx = args.indexOf("-c")
                    if (cIdx >= 0 && args.getOrNull(cIdx + 1) != null) {
                        val inner = classify(args[cIdx + 1])
                        inner.reasons.forEach { raise(inner.level, it) }
                        raise(1, L10n.s(R.string.guard_menjalankan_shell_bersarang_c_29b94a, verb))
                    } else if (targets.isNotEmpty()) {
                        raise(1, L10n.s(R.string.guard_menjalankan_skrip_d218f9, targets.joinToString(" ")))
                    } else {
                        raise(1, L10n.s(R.string.guard_membuka_shell_interaktif_bisa_396c00, verb))
                    }
                }
                "eval" -> {
                    val inner = classify(args.joinToString(" "))
                    inner.reasons.forEach { raise(inner.level, it) }
                    raise(1, L10n.s(R.string.guard_eval_menjalankan_teks_sebagai_f01525))
                }
                "sed" -> {
                    if ('i' in flagLetters) {
                        raise(1, L10n.s(R.string.guard_mengubah_berkas_di_tempat_5c48b9, targets.joinToString(" ")))
                    }
                }
                "awk", "gawk", "mawk" -> {
                    if (args.any { it.contains("system(") }) {
                        raise(1, "awk menjalankan perintah lewat system()")
                    }
                }
                "xargs" -> {
                    // Lewati opsi xargs (yang membawa nilai dilewati
                    // berpasangan) lalu nilai perintah tujuannya.
                    var j = 0
                    while (j < args.size && args[j].startsWith("-") && args[j].length > 1) {
                        j += if (args[j] in setOf("-I", "-n", "-P", "-L", "-s", "-E", "-a", "-d")) 2 else 1
                    }
                    val inner = args.drop(j)
                    if (inner.isEmpty()) {
                        raise(1, L10n.s(R.string.guard_xargs_input))
                    } else {
                        val innerVerdict = classify(inner.joinToString(" "))
                        innerVerdict.reasons.forEach { raise(innerVerdict.level, it) }
                        raise(1, L10n.s(R.string.guard_xargs_input_cmd, inner.joinToString(" ")))
                    }
                }
                "kill", "killall", "pkill" ->
                    raise(1, L10n.s(R.string.guard_membunuh_proses_e52f74, targets.joinToString(" ")))
                "stop", "start", "restart" ->
                    raise(1, L10n.s(R.string.guard_mengubah_layanan_init_ffabc0, verb, targets.joinToString(" ")))
                "mount", "umount", "insmod", "rmmod", "losetup", "iptables",
                "ip6tables", "setenforce", "load_policy",
                -> raise(2, L10n.s(R.string.guard_mengubah_keadaan_sistem_tingkat_0ec70e, verb))
                "wm" -> {
                    val sub = targets.firstOrNull()?.lowercase()
                    if (sub in setOf("size", "density", "overscan") &&
                        targets.getOrNull(1)?.lowercase() != "reset"
                    ) {
                        raise(1, L10n.s(R.string.guard_mengubah_ukuran_kepadatan_layar_26c8aa, sub))
                    }
                }
                "locksettings", "dpm" ->
                    raise(2, L10n.s(R.string.guard_mengubah_kunci_layar_admin_72d44d, verb))
                "service" -> {
                    if (targets.firstOrNull()?.lowercase() == "call") {
                        raise(1, L10n.s(R.string.guard_memanggil_layanan_sistem_mentah_3c3397))
                    }
                }
                "monkey" -> raise(1, L10n.s(R.string.guard_mengirim_input_acak_ke_2aa898))
                "input" -> Unit
                "appops" -> {
                    if (targets.firstOrNull()?.lowercase() == "set") {
                        raise(1, L10n.s(R.string.guard_mengubah_appops_43fcc8, targets.drop(1).joinToString(" ")))
                    }
                }
                "su" -> raise(1, L10n.s(R.string.guard_mencoba_beralih_pengguna_su_7d95ea))
                else -> Unit
            }
        }
        return Verdict(level, reasons)
    }

    private fun classifyPm(args: List<String>, label: String, raise: (Int, String) -> Unit) {
        val targets = args.filter { !it.startsWith("-") }
        val sub = targets.firstOrNull()?.lowercase() ?: return
        val pkg = targets.lastOrNull()?.takeIf { it != sub } ?: ""
        when (sub) {
            "uninstall" -> raise(2, L10n.s(R.string.guard_mencopot_aplikasi_uninstall_677455, label, pkg))
            "clear" -> raise(2, L10n.s(R.string.guard_menghapus_semua_data_aplikasi_f3038c, label, pkg))
            "disable", "disable-user", "disable-until-used", "suspend", "hide" ->
                raise(1, L10n.s(R.string.guard_menonaktifkan_membekukan_aplikasi_8bb46d, label, sub, pkg))
            "revoke", "grant", "set-permission-flags" ->
                raise(1, L10n.s(R.string.guard_mengubah_izin_aplikasi_51d847, label, sub, pkg))
            "trim-caches" -> raise(1, L10n.s(R.string.guard_memangkas_cache_semua_aplikasi_c82c48))
            "install", "install-existing", "enable", "unsuspend", "unhide" ->
                raise(1, L10n.s(R.string.guard_mengubah_keadaan_aplikasi_ad947d, label, sub, pkg))
            else -> Unit // list/path/dump/get-* baca-saja
        }
    }

    private fun classifyCmd(args: List<String>, raise: (Int, String) -> Unit) {
        val targets = args.filter { !it.startsWith("-") }
        val service = targets.firstOrNull()?.lowercase() ?: return
        val sub = targets.getOrNull(1)?.lowercase()
        when (service) {
            "package" -> classifyPm(targets.drop(1), "cmd package", raise)
            "appops" -> {
                if (sub == "set" || sub == "reset") {
                    raise(1, L10n.s(R.string.guard_mengubah_appops_ed353e, targets.drop(2).joinToString(" ")))
                }
            }
            "deviceidle" -> {
                if (args.any { it.startsWith("+") || it.startsWith("-") }) {
                    raise(1, L10n.s(R.string.guard_mengubah_pengecualian_doze_05bdfb, args.joinToString(" ")))
                }
            }
            "netpolicy", "wifi", "data", "bluetooth", "nfc", "location",
            "role", "shortcut", "notification", "display", "power",
            "lock_settings", "device_policy", "user", "account",
            -> {
                val readOnly = sub in setOf(
                    "list", "get", "dump", "show", "status", "help", null,
                )
                if (!readOnly) {
                    raise(1, L10n.s(R.string.guard_mengubah_layanan_sistem_cmd_71e6a3, targets.joinToString(" ")))
                }
            }
            else -> Unit
        }
    }

    /**
     * Pecah perintah jadi segmen + token, menghormati kutip tunggal/
     * ganda dan escape. Operator di dalam kutip bukan pemisah.
     * Redireksi `>`/`>>` jadi token tersendiri agar bisa dinilai.
     */
    private fun splitSegments(cmd: String): List<Segment> {
        val segments = mutableListOf<Segment>()
        var tokens = mutableListOf<String>()
        var token = StringBuilder()
        var hasToken = false
        var operatorBefore = ""
        var quote: Char? = null
        var i = 0

        fun flushToken() {
            if (hasToken) tokens += token.toString()
            token = StringBuilder()
            hasToken = false
        }
        fun flushSegment(nextOperator: String) {
            flushToken()
            if (tokens.isNotEmpty()) segments += Segment(operatorBefore, tokens)
            tokens = mutableListOf()
            operatorBefore = nextOperator
        }

        while (i < cmd.length) {
            val c = cmd[i]
            when {
                quote == '\'' -> {
                    if (c == '\'') quote = null else token.append(c)
                    hasToken = true
                    i++
                }
                quote == '"' -> {
                    when {
                        c == '"' -> { quote = null; i++ }
                        c == '\\' && i + 1 < cmd.length -> { token.append(cmd[i + 1]); i += 2 }
                        else -> { token.append(c); i++ }
                    }
                    hasToken = true
                }
                c == '\'' || c == '"' -> { quote = c; hasToken = true; i++ }
                c == '\\' && i + 1 < cmd.length -> {
                    token.append(cmd[i + 1]); hasToken = true; i += 2
                }
                c == ';' || c == '\n' -> { flushSegment(";"); i++ }
                c == '&' && cmd.getOrNull(i + 1) == '&' -> { flushSegment("&&"); i += 2 }
                c == '|' && cmd.getOrNull(i + 1) == '|' -> { flushSegment("||"); i += 2 }
                c == '|' -> { flushSegment("|"); i++ }
                c == '&' -> { flushSegment("&"); i++ }
                c == '>' -> {
                    flushToken()
                    if (cmd.getOrNull(i + 1) == '>') {
                        tokens += ">>"; i += 2
                    } else {
                        tokens += ">"; i++
                    }
                }
                c.isWhitespace() -> { flushToken(); i++ }
                else -> { token.append(c); hasToken = true; i++ }
            }
        }
        flushSegment("")
        return segments
    }
}
