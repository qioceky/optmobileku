package id.optmobileku

import id.optmobileku.data.OptStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Redaksi log + id snapshot kanonis. */
class OptStoreRedactTest {

    @Test
    fun quotedPhraseRedacted() {
        val out = OptStore.redactSecrets("password: \"frasa rahasia panjang\" selesai")
        assertFalse(out.contains("frasa"))
        assertFalse(out.contains("panjang"))
    }

    @Test
    fun cookieHeaderFullyRedacted() {
        val out = OptStore.redactSecrets("Cookie: sesi=abc; tema=gelap\nbaris lain")
        assertFalse(out.contains("abc"))
        assertFalse(out.contains("gelap"))
    }

    @Test
    fun pemBlockRedacted() {
        val pem = "-----BEGIN PRIVATE KEY-----\nMIIBcontoh\n-----END PRIVATE KEY-----"
        val out = OptStore.redactSecrets("kunci: $pem")
        assertFalse(out.contains("MIIBcontoh"))
    }

    @Test
    fun canonicalSnapshotIdMapsLegacy() {
        assertEquals(
            "system/peak_refresh_rate",
            OptStore.canonicalSnapshotId("hidden:system:peak_refresh_rate"),
        )
        assertEquals(
            "global/low_power",
            OptStore.canonicalSnapshotId("global/low_power"),
        )
    }
}
