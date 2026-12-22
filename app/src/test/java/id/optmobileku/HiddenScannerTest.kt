package id.optmobileku

import id.optmobileku.core.HiddenScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pagar nilai kunci + kelompok vendor. */
class HiddenScannerTest {

    @Test
    fun knownRangeEnforced() {
        assertTrue(HiddenScanner.validateValue("screen_off_timeout", "30000", "5000").allowed)
        // Nilai asal sah perangkat tidak boleh ditolak pulihkan:
        // "tidak pernah" = Int.MAX_VALUE, animasi pengembang 10x,
        // refresh 0 = otomatis sebagian OEM.
        assertTrue(HiddenScanner.validateValue("screen_off_timeout", "30000", "2147483647").allowed)
        assertFalse(HiddenScanner.validateValue("screen_off_timeout", "30000", "2147483648").allowed)
        assertTrue(HiddenScanner.validateValue("window_animation_scale", "1", "10").allowed)
        assertTrue(HiddenScanner.validateValue("peak_refresh_rate", "120", "0").allowed)
        assertTrue(HiddenScanner.validateValue("min_refresh_rate", "60", "0").allowed)
        assertFalse(HiddenScanner.validateValue("font_scale", "1.0", "9").allowed)
    }

    @Test
    fun unknownKeyNeedsExtraConfirm() {
        val verdict = HiddenScanner.validateValue("kunci_asing_xyz", null, "999999")
        assertTrue(verdict.allowed)
        assertTrue(verdict.needsExtraConfirm)
    }

    @Test
    fun switchStaysBinary() {
        assertFalse(HiddenScanner.validateValue("saklar_asing", "1", "7").allowed)
        assertTrue(HiddenScanner.validateValue("saklar_asing", "1", "0").allowed)
    }

    @Test
    fun vendorGroupsRecognized() {
        assertEquals("transsion", HiddenScanner.vendorGroupOfKey("tran_refresh_mode")?.first)
        assertEquals("xiaomi", HiddenScanner.vendorGroupOfKey("miui_optimization")?.first)
        assertEquals("samsung", HiddenScanner.vendorGroupOfKey("samsung_refresh")?.first)
        assertEquals("oppo", HiddenScanner.vendorGroupOfKey("oplus_display")?.first)
        assertEquals("vivo", HiddenScanner.vendorGroupOfKey("vivo_power")?.first)
        assertEquals(null, HiddenScanner.vendorGroupOfKey("screen_off_timeout"))
    }

    @Test
    fun vendorModeRangeEnforced() {
        assertFalse(HiddenScanner.validateValue("miui_refresh_mode", "1", "99").allowed)
        val verdict = HiddenScanner.validateValue("miui_refresh_mode", "1", "2")
        assertTrue(verdict.allowed)
        assertTrue(verdict.needsExtraConfirm)
    }
}
