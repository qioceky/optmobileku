package id.optmobileku

import id.optmobileku.core.TempSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Logika murni sesi sementara: durasi sah, batas waktu, sisa
 * waktu, keputusan kedaluwarsa, format hitung mundur, dan pagar
 * nilai pra-sesi yang boleh dipulihkan.
 */
class TempSessionTest {

    @Test
    fun onlyOfferedDurationsAreValid() {
        assertTrue(TempSession.isValidDuration(30))
        assertTrue(TempSession.isValidDuration(60))
        assertTrue(TempSession.isValidDuration(120))
        assertFalse(TempSession.isValidDuration(0))
        assertFalse(TempSession.isValidDuration(15))
        assertFalse(TempSession.isValidDuration(45))
        assertFalse(TempSession.isValidDuration(-30))
    }

    @Test
    fun deadlineIsStartPlusDuration() {
        val start = 1_700_000_000_000L
        assertEquals(start + 30 * 60_000L, TempSession.deadlineFor(start, 30))
        assertEquals(start + 120 * 60_000L, TempSession.deadlineFor(start, 120))
    }

    @Test
    fun remainingNeverNegative() {
        assertEquals(60_000L, TempSession.remainingMs(120_000L, 60_000L))
        assertEquals(0L, TempSession.remainingMs(120_000L, 120_000L))
        assertEquals(0L, TempSession.remainingMs(120_000L, 999_000L))
    }

    @Test
    fun phaseExpiresExactlyAtDeadline() {
        val deadline = 1_700_000_000_000L
        assertEquals(
            TempSession.Phase.RUNNING,
            TempSession.phaseAt(deadline, deadline - 1L),
        )
        assertEquals(
            TempSession.Phase.EXPIRED,
            TempSession.phaseAt(deadline, deadline),
        )
        assertEquals(
            TempSession.Phase.EXPIRED,
            TempSession.phaseAt(deadline, deadline + 15 * 60_000L),
        )
    }

    @Test
    fun countdownFormatsMinutesAndHours() {
        assertEquals("0:00", TempSession.formatCountdown(0L))
        assertEquals("0:01", TempSession.formatCountdown(1L))
        assertEquals("0:59", TempSession.formatCountdown(59_000L))
        assertEquals("1:00", TempSession.formatCountdown(60_000L))
        assertEquals("59:59", TempSession.formatCountdown(59 * 60_000L + 59_000L))
        assertEquals("1:00:00", TempSession.formatCountdown(60 * 60_000L))
        assertEquals("1:59:59", TempSession.formatCountdown(119 * 60_000L + 59_000L))
        assertEquals("2:00:00", TempSession.formatCountdown(120 * 60_000L))
    }

    @Test
    fun preValuesAreAllowlistedAndRangeChecked() {
        // Skala animasi: rentang opsi pengembang 0..10, atau absen.
        assertTrue(TempSession.isValidPreValue("global/window_animation_scale", "1.0"))
        assertTrue(TempSession.isValidPreValue("global/window_animation_scale", "0.5"))
        assertTrue(TempSession.isValidPreValue("global/animator_duration_scale", "0"))
        assertTrue(TempSession.isValidPreValue("global/transition_animation_scale", null))
        assertFalse(TempSession.isValidPreValue("global/window_animation_scale", "10.5"))
        assertFalse(TempSession.isValidPreValue("global/window_animation_scale", "-1"))
        assertFalse(TempSession.isValidPreValue("global/window_animation_scale", "abc"))
        // Saklar: persis 0/1 atau absen.
        assertTrue(TempSession.isValidPreValue("global/low_power", "1"))
        assertTrue(TempSession.isValidPreValue("global/low_power_sticky", "0"))
        assertTrue(
            TempSession.isValidPreValue(
                "global/adaptive_battery_management_enabled", null,
            ),
        )
        assertFalse(TempSession.isValidPreValue("global/low_power", "2"))
        assertFalse(TempSession.isValidPreValue("global/low_power", "true"))
        // Kunci di luar bundel preset tidak pernah dipulihkan sesi.
        assertFalse(TempSession.isValidPreValue("global/private_dns_mode", "off"))
        assertFalse(TempSession.isValidPreValue("secure/android_id", "x"))
    }
}
