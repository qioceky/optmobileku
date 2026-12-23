package id.optmobileku

import id.optmobileku.core.CacheTrim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Logika murni pangkas cache terpilih: urutan terbesar, total
 * terpilih, pagar pilih-semua (terlindungi/baru dipakai dilewati),
 * batas batch, dan ruang kembali dari ukur ulang — bukan pratinjau.
 */
class CacheTrimTest {

    private fun row(
        pkg: String,
        cache: Long,
        label: String = pkg,
        protected: String? = null,
        active: Boolean = false,
    ) = CacheTrim.Row(pkg, label, cache, protected, active)

    private fun outcome(
        cleared: Boolean,
        before: Long?,
        after: Long?,
    ) = CacheTrim.Outcome("com.x", "X", cleared, before, after, "")

    @Test
    fun sortLargestFirstStableTies() {
        val rows = listOf(
            row("com.b", 100, label = "Beta"),
            row("com.a", 300, label = "Alpha"),
            row("com.c", 100, label = "Alpha"),
            row("com.d", 50, label = "Delta"),
        )
        assertEquals(
            listOf("com.a", "com.c", "com.b", "com.d"),
            CacheTrim.sortRows(rows).map { it.pkg },
        )
    }

    @Test
    fun totalSelectedCountsOnlyChecked() {
        val rows = listOf(row("com.a", 300), row("com.b", 200), row("com.c", 100))
        assertEquals(400L, CacheTrim.totalSelected(rows, setOf("com.a", "com.c")))
        assertEquals(0L, CacheTrim.totalSelected(rows, emptySet()))
        // Pilihan hantu (aplikasi sudah tidak tampil) tidak ikut total.
        assertEquals(300L, CacheTrim.totalSelected(rows, setOf("com.a", "com.hilang")))
    }

    @Test
    fun selectAllSkipsProtectedAndActive() {
        val rows = listOf(
            row("com.a", 300),
            row("com.b", 200, protected = "Launcher bawaan"),
            row("com.c", 100, active = true),
            row("com.d", 50),
        )
        assertEquals(setOf("com.a", "com.d"), CacheTrim.selectAllShown(rows))
    }

    @Test
    fun selectAllLimitedToShownAndBatchCap() {
        val many = (1..80).map { row("com.app$it", (1000 - it).toLong()) }
        val picked = CacheTrim.selectAllShown(many)
        // Hanya baris tampil yang bisa terpilih lewat pilih-semua.
        assertEquals(CacheTrim.MAX_SHOWN, picked.size)
        assertTrue(picked.all { pkg -> many.take(CacheTrim.MAX_SHOWN).any { it.pkg == pkg } })
        assertTrue(picked.size <= CacheTrim.MAX_SELECT)
    }

    @Test
    fun toggleRespectsBatchCap() {
        var selected = (1..CacheTrim.MAX_SELECT).map { "com.app$it" }.toSet()
        selected = CacheTrim.toggle(selected, "com.baru")
        assertEquals(CacheTrim.MAX_SELECT, selected.size)
        assertTrue("com.baru" !in selected)
        // Melepas centang selalu boleh, lalu tempat kosong bisa diisi.
        selected = CacheTrim.toggle(selected, "com.app1")
        selected = CacheTrim.toggle(selected, "com.baru")
        assertTrue("com.baru" in selected)
        assertTrue("com.app1" !in selected)
    }

    @Test
    fun freedBytesIsMeasuredNetNotPreview() {
        val outcomes = listOf(
            outcome(cleared = true, before = 800, after = 50),
            outcome(cleared = true, before = 200, after = 200),
            // Gagal tidak ikut walau ukurannya terbaca.
            outcome(cleared = false, before = 500, after = 0),
            // Berhasil tapi tidak terukur tidak dikarang dari pratinjau.
            outcome(cleared = true, before = null, after = null),
            outcome(cleared = true, before = 100, after = null),
        )
        assertEquals(750L, CacheTrim.freedBytes(outcomes))
    }

    @Test
    fun freedBytesNullWhenNothingMeasured() {
        assertNull(CacheTrim.freedBytes(emptyList()))
        assertNull(
            CacheTrim.freedBytes(
                listOf(
                    outcome(cleared = false, before = 500, after = 0),
                    outcome(cleared = true, before = null, after = 0),
                ),
            ),
        )
    }

    @Test
    fun freedBytesCanBeZeroOrNegativeNet() {
        // Aplikasi langsung membuat cache baru: net apa adanya.
        assertEquals(
            -20L,
            CacheTrim.freedBytes(listOf(outcome(cleared = true, before = 100, after = 120))),
        )
        assertEquals(
            0L,
            CacheTrim.freedBytes(listOf(outcome(cleared = true, before = 100, after = 100))),
        )
    }

    @Test
    fun reportCountsClearedAndFailed() {
        val report = CacheTrim.Report(
            outcomes = listOf(
                outcome(cleared = true, before = 10, after = 0),
                outcome(cleared = false, before = 10, after = null),
                outcome(cleared = true, before = null, after = null),
            ),
            freedBytes = 10L,
            measuredCount = 1,
        )
        assertEquals(2, report.clearedCount)
        assertEquals(1, report.failedCount)
    }
}
