package id.optmobileku

import id.optmobileku.core.FeatureLogic
import id.optmobileku.core.SpecialAccess
import id.optmobileku.data.RestrictionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Logika murni audit izin khusus (v1.4.0): parser mode AppOps untuk
 * op khusus, target izinkan-lagi (default vs allow eksplisit),
 * urutan tampil, dan parser daftar komponen secure baca-saja.
 */
class SpecialAccessTest {

    @Test
    fun opAllowlistMatchesStore() {
        assertEquals(
            RestrictionStore.SPECIAL_OPS,
            SpecialAccess.OPS.map { it.op }.toSet(),
        )
        assertEquals(5, SpecialAccess.OPS.size)
    }

    @Test
    fun parseSpecialOpModes() {
        assertEquals(
            "allow",
            FeatureLogic.parseAppOpMode(
                "SYSTEM_ALERT_WINDOW: allow; time=+1h", "SYSTEM_ALERT_WINDOW",
            ),
        )
        assertEquals(
            "ignore",
            FeatureLogic.parseAppOpMode(
                "SCHEDULE_EXACT_ALARM: ignore", "SCHEDULE_EXACT_ALARM",
            ),
        )
        assertEquals(
            "default",
            FeatureLogic.parseAppOpMode("No operations.", "REQUEST_INSTALL_PACKAGES"),
        )
        assertEquals(
            "foreground",
            FeatureLogic.parseAppOpMode(
                "USE_FULL_SCREEN_INTENT: foreground", "USE_FULL_SCREEN_INTENT",
            ),
        )
        assertEquals(
            "deny",
            FeatureLogic.parseAppOpMode("READ_CLIPBOARD: deny", "READ_CLIPBOARD"),
        )
    }

    @Test
    fun unknownOpIsUnknownNotDefault() {
        // Op tak dikenal perangkat: tidak diketahui, bukan "default"/aman.
        assertNull(
            FeatureLogic.parseAppOpMode(
                "Error: unknown operation READ_CLIPBOARD", "READ_CLIPBOARD",
            ),
        )
        assertNull(FeatureLogic.parseAppOpMode("", "SYSTEM_ALERT_WINDOW"))
        assertNull(
            FeatureLogic.parseAppOpMode(
                "WAKE_LOCK: allow", "SYSTEM_ALERT_WINDOW",
            ),
        )
    }

    @Test
    fun allowTargetRestoresOriginalExactly() {
        // Asal default kembali default, bukan allow eksplisit.
        assertEquals("default", SpecialAccess.allowTarget("ignore", "default"))
        assertEquals("allow", SpecialAccess.allowTarget("ignore", "allow"))
        assertEquals(
            "foreground", SpecialAccess.allowTarget("deny", "foreground"),
        )
        // Tanpa catatan / asal membatasi: allow eksplisit.
        assertEquals("allow", SpecialAccess.allowTarget("ignore", null))
        assertEquals("allow", SpecialAccess.allowTarget("ignore", "ignore"))
        // Tidak membatasi: tidak ada target izinkan.
        assertNull(SpecialAccess.allowTarget("allow", "default"))
        assertNull(SpecialAccess.allowTarget("default", null))
        assertNull(SpecialAccess.allowTarget(null, "allow"))
    }

    @Test
    fun revokeOnlyFromPotentiallyActiveModes() {
        assertTrue(SpecialAccess.canRevoke("allow"))
        assertTrue(SpecialAccess.canRevoke("default"))
        assertTrue(SpecialAccess.canRevoke("foreground"))
        assertFalse(SpecialAccess.canRevoke("ignore"))
        assertFalse(SpecialAccess.canRevoke("deny"))
        assertFalse(SpecialAccess.canRevoke(null))
        assertTrue(SpecialAccess.isRestricting("ignore"))
        assertTrue(SpecialAccess.isRestricting("deny"))
        assertFalse(SpecialAccess.isRestricting("default"))
    }

    @Test
    fun holdersSortHoldersFirstUnknownLast() {
        val modes = listOf(null, "deny", "default", "allow", "ignore", "foreground")
        assertEquals(
            listOf("allow", "foreground", "default", "ignore", "deny", null),
            modes.sortedBy { SpecialAccess.modeSortRank(it) },
        )
    }

    @Test
    fun parseComponentPackages() {
        assertEquals(
            listOf("com.a.app", "com.b.app"),
            SpecialAccess.parseComponentPackages(
                "com.a.app/com.a.app.Listener:com.b.app/.Service:com.a.app/.Other",
            ),
        )
        assertEquals(
            listOf("com.a.app"),
            SpecialAccess.parseComponentPackages("com.a.app"),
        )
        assertEquals(emptyList<String>(), SpecialAccess.parseComponentPackages(null))
        assertEquals(emptyList<String>(), SpecialAccess.parseComponentPackages(""))
        assertEquals(
            emptyList<String>(),
            SpecialAccess.parseComponentPackages("bukan komponen: :/rusak"),
        )
    }
}
