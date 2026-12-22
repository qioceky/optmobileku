package id.optmobileku

import id.optmobileku.core.FeatureLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Logika murni gelombang fitur v1.0.0: rencana batch per tier,
 * keputusan urungkan jurnal, parser probe netpolicy/Game Mode/
 * AppOps, parser laporan kesehatan, pagar kenyamanan, preset DNS.
 */
class FeatureLogicTest {

    @Before
    fun installStringFallback() {
        // Label logika murni kini dari resources (v1.0.0 bahasa);
        // unit test JVM tanpa Context memasang teks Indonesia untuk
        // kunci yang diassert, agar pilihan kuncinya tetap teruji.
        val texts = mapOf(
            R.string.feat_30_detik_5455a1 to "30 detik",
            R.string.batt_tidak_diketahui_5f2c41 to "tidak diketahui",
            R.string.feat_kamera_cdb58b to "Kamera",
        )
        L10n.fallbackProvider = { res, _ -> texts[res] ?: "" }
    }

    private fun candidate(
        pkg: String,
        tier: String,
        isSystem: Boolean = true,
        installed: Boolean = true,
        protected: String? = null,
    ) = FeatureLogic.BatchCandidate(pkg, pkg, tier, isSystem, installed, protected)

    // ---------- Batch ----------

    @Test
    fun batchRejectsLockedAndProtected() {
        val plan = FeatureLogic.planBatch(
            listOf(
                candidate("com.a", FeatureLogic.TIER_AMAN),
                candidate("com.b", FeatureLogic.TIER_TERKUNCI, protected = "Launcher bawaan"),
                candidate("com.c", FeatureLogic.TIER_SEDANG, protected = "Keyboard bawaan"),
                candidate("com.d", FeatureLogic.TIER_AMAN, installed = false),
            ),
            FeatureLogic.BatchAction.BEKUKAN,
        )
        assertEquals(listOf("com.a"), plan.executable.map { it.pkg })
        assertEquals(3, plan.rejected.size)
        assertFalse(plan.needsTypedConfirm)
    }

    @Test
    fun batchUninstallOnlySystemApps() {
        val plan = FeatureLogic.planBatch(
            listOf(
                candidate("com.sys", FeatureLogic.TIER_SEDANG, isSystem = true),
                candidate("com.user", FeatureLogic.TIER_AMAN, isSystem = false),
            ),
            FeatureLogic.BatchAction.COPOT,
        )
        assertEquals(listOf("com.sys"), plan.executable.map { it.pkg })
        assertEquals(1, plan.rejected.size)
    }

    @Test
    fun batchHighTierNeedsTypedConfirmAndDedupes() {
        val plan = FeatureLogic.planBatch(
            listOf(
                candidate("com.a", FeatureLogic.TIER_TINGGI),
                candidate("com.a", FeatureLogic.TIER_TINGGI),
                candidate("com.b", FeatureLogic.TIER_AMAN),
            ),
            FeatureLogic.BatchAction.BATASI_DATA_LATAR,
        )
        assertEquals(2, plan.executable.size)
        assertTrue(plan.needsTypedConfirm)
        assertEquals(1, plan.countByTier(FeatureLogic.TIER_TINGGI))
    }

    // ---------- Jurnal / urungkan ----------

    private fun entry(
        before: String? = "1",
        beforeKnown: Boolean = true,
        after: String? = "0",
        undoable: Boolean = true,
        undone: Boolean = false,
    ) = FeatureLogic.JournalEntry(
        id = "1", timeMs = 1L, kind = FeatureLogic.JournalKind.SETTING,
        label = "Uji", target = "global/x",
        before = before, beforeKnown = beforeKnown, after = after,
        undoable = undoable, undone = undone,
    )

    @Test
    fun undoProceedsWhenCurrentMatchesAfter() {
        assertEquals(
            FeatureLogic.UndoDecision.Proceed,
            FeatureLogic.undoDecision(entry(), current = "0", currentKnown = true),
        )
        // Kesetaraan numerik: 0 == 0.0 bukan konflik.
        assertEquals(
            FeatureLogic.UndoDecision.Proceed,
            FeatureLogic.undoDecision(entry(), current = "0.0", currentKnown = true),
        )
    }

    @Test
    fun undoConflictsWhenChangedAgain() {
        val decision = FeatureLogic.undoDecision(entry(), current = "1", currentKnown = true)
        assertTrue(decision is FeatureLogic.UndoDecision.Conflict)
        // Gagal baca sekarang juga konflik, bukan timpa diam-diam.
        assertTrue(
            FeatureLogic.undoDecision(entry(), current = null, currentKnown = false)
                is FeatureLogic.UndoDecision.Conflict,
        )
    }

    @Test
    fun undoRefusesUndoneNonUndoableUnknownBefore() {
        assertEquals(
            FeatureLogic.UndoDecision.AlreadyUndone,
            FeatureLogic.undoDecision(entry(undone = true), "0", true),
        )
        assertEquals(
            FeatureLogic.UndoDecision.NotUndoable,
            FeatureLogic.undoDecision(entry(undoable = false), "0", true),
        )
        assertEquals(
            FeatureLogic.UndoDecision.BeforeUnknown,
            FeatureLogic.undoDecision(entry(beforeKnown = false), "0", true),
        )
    }

    // ---------- Probe netpolicy ----------

    @Test
    fun netpolicyBlacklistFormats() {
        assertEquals(setOf(10123, 10456), FeatureLogic.parseNetpolicyBlacklist("10123 10456"))
        assertEquals(
            setOf(10123, 10456),
            FeatureLogic.parseNetpolicyBlacklist("Blacklist: [10123, 10456]"),
        )
        assertEquals(
            setOf(10123),
            FeatureLogic.parseNetpolicyBlacklist(
                "Restrict background: true\n" +
                    "Restrict background blacklist UIDs: [10123]\n" +
                    "Restrict background whitelist UIDs: [1000]",
            ),
        )
        assertEquals(emptySet<Int>(), FeatureLogic.parseNetpolicyBlacklist(""))
        assertEquals(emptySet<Int>(), FeatureLogic.parseNetpolicyBlacklist("Blacklist: []"))
    }

    @Test
    fun netpolicyUnknownCommandIsNullNotEmpty() {
        assertNull(FeatureLogic.parseNetpolicyBlacklist("Unknown command: list"))
        assertNull(FeatureLogic.parseNetpolicyBlacklist("Error: unknown option"))
        assertNull(
            FeatureLogic.parseNetpolicyBlacklist("baris satu\nbaris dua tanpa blacklist"),
        )
    }

    // ---------- Probe Game Mode / AppOps ----------

    @Test
    fun gameModeFormats() {
        assertEquals(
            "performance",
            FeatureLogic.parseGameMode("com.example.game: performance", "com.example.game"),
        )
        assertEquals(
            "battery",
            FeatureLogic.parseGameMode("com.example.game: mode=3", "com.example.game"),
        )
        assertEquals(
            "standard",
            FeatureLogic.parseGameMode("com.example.game: STANDARD (1)", "com.example.game"),
        )
        assertEquals(
            "unsupported",
            FeatureLogic.parseGameMode("com.example.game: 0", "com.example.game"),
        )
        assertNull(FeatureLogic.parseGameMode("Unknown command", "com.example.game"))
        assertNull(FeatureLogic.parseGameMode("com.lain: performance", "com.example.game"))
    }

    @Test
    fun appOpModeFormats() {
        assertEquals("default", FeatureLogic.parseAppOpMode("No operations.", "WAKE_LOCK"))
        assertEquals(
            "ignore",
            FeatureLogic.parseAppOpMode("WAKE_LOCK: ignore; time=+1h", "WAKE_LOCK"),
        )
        assertEquals("allow", FeatureLogic.parseAppOpMode("WAKE_LOCK: allow", "WAKE_LOCK"))
        assertNull(FeatureLogic.parseAppOpMode("Error: unknown op", "WAKE_LOCK"))
        assertNull(FeatureLogic.parseAppOpMode("", "WAKE_LOCK"))
    }

    @Test
    fun cacheOnlyProbe() {
        assertTrue(FeatureLogic.pmSupportsCacheOnly("clear [--cache-only] PACKAGE"))
        assertFalse(FeatureLogic.pmSupportsCacheOnly("clear PACKAGE"))
    }

    // ---------- Kenyamanan + DNS ----------

    @Test
    fun comfortRangesEnforced() {
        assertTrue(
            FeatureLogic.comfortValueAllowed(FeatureLogic.COMFORT_SCREEN_OFF, "30000"),
        )
        assertFalse(
            FeatureLogic.comfortValueAllowed(FeatureLogic.COMFORT_SCREEN_OFF, "1000"),
        )
        assertFalse(
            FeatureLogic.comfortValueAllowed(FeatureLogic.COMFORT_SCREEN_OFF, "99999999"),
        )
        assertTrue(FeatureLogic.comfortValueAllowed(FeatureLogic.COMFORT_STAY_ON, "7"))
        assertFalse(FeatureLogic.comfortValueAllowed(FeatureLogic.COMFORT_STAY_ON, "8"))
        assertTrue(FeatureLogic.comfortValueAllowed(FeatureLogic.COMFORT_HEADS_UP, "0"))
        assertFalse(FeatureLogic.comfortValueAllowed(FeatureLogic.COMFORT_HEADS_UP, "2"))
        assertEquals("30 detik", FeatureLogic.screenOffLabel("30000"))
        assertEquals("tidak diketahui", FeatureLogic.screenOffLabel(null))
    }

    @Test
    fun dnsPresetsAreNeutralHostnames() {
        // Tanpa hostname penyaring iklan/konten sebagai preset.
        val hosts = FeatureLogic.DNS_PRESETS.map { it.second }
        assertEquals(listOf("dns.google", "one.one.one.one"), hosts)
    }

    @Test
    fun privacyPermissionCatalog() {
        assertTrue(FeatureLogic.isPrivacyPermission("android.permission.CAMERA"))
        assertFalse(FeatureLogic.isPrivacyPermission("android.permission.INTERNET"))
        assertEquals(
            "Kamera",
            FeatureLogic.privacyPermissionLabel("android.permission.CAMERA"),
        )
    }

    // ---------- Laporan kesehatan ----------

    @Test
    fun wakelockParsing() {
        val dump = """
            Wake Locks: size=3
              PARTIAL_WAKE_LOCK              'AudioMix' ACQ=-10s LONG (uid=10123 pid=456 ws=WorkSource{10123 com.example.musik})
              PARTIAL_WAKE_LOCK              'Sync' ACQ=-5s (uid=10124 pid=457 ws=WorkSource{10124 com.example.chat})
              PARTIAL_WAKE_LOCK              'AudioMix' ACQ=-2s (uid=10123 pid=456 ws=WorkSource{10123 com.example.musik})
              SCREEN_DIM_WAKE_LOCK           'TanpaPemilik' ACQ=-1s (uid=1000 pid=1)
        """.trimIndent()
        val hits = FeatureLogic.parseWakelocks(dump)
        assertEquals(2, hits.size)
        assertEquals("com.example.musik", hits[0].pkg)
        assertEquals(2, hits[0].count)
        assertEquals("AudioMix", hits[0].example)
    }

    @Test
    fun alarmParsing() {
        val dump = """
            RTC_WAKEUP #1: Alarm{abc type 0 origWhen 123 com.example.chat}
              tag=*walarm*:com.example.chat/com.example.chat.Sync
            RTC #2: Alarm{def type 1 origWhen 456 com.example.musik}
              tag=*alarm*:com.example.musik/com.example.musik.Play
              tag=*walarm*:com.example.chat/com.example.chat.Ping
        """.trimIndent()
        val hits = FeatureLogic.parseAlarms(dump)
        assertEquals("com.example.chat", hits[0].pkg)
        assertEquals(2, hits[0].count)
    }

    @Test
    fun jobParsing() {
        val dump = """
            JOB #u0a123/456: com.example.chat/.SyncJob
            JOB #u0a124/457: com.example.musik/com.example.musik.UploadJob
            Baris lain com.example.bukanjob/.Service
        """.trimIndent()
        val hits = FeatureLogic.parseJobs(dump)
        assertEquals(2, hits.size)
        assertTrue(hits.any { it.pkg == "com.example.chat" })
    }

    @Test
    fun healthParsersEmptyOnForeignFormat() {
        assertTrue(FeatureLogic.parseWakelocks("format asing sama sekali").isEmpty())
        assertTrue(FeatureLogic.parseAlarms("format asing").isEmpty())
        assertTrue(FeatureLogic.parseJobs("format asing").isEmpty())
    }
}
