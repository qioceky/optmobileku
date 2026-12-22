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
    fun compoundAndJsonKeysRedacted() {
        val cases = listOf(
            "access_token=rahasia123" to "rahasia123",
            "refresh_token: rahasia123" to "rahasia123",
            "client_secret=rahasia123" to "rahasia123",
            "apiKey=rahasia123" to "rahasia123",
            "{\"password\": \"rahasia123\"}" to "rahasia123",
            "{\"access_token\":\"rahasia123\"}" to "rahasia123",
            "psk=\"rahasia123\"" to "rahasia123",
        )
        for ((input, secret) in cases) {
            assertFalse(input, OptStore.redactSecrets(input).contains(secret))
        }
    }

    @Test
    fun cookieMidLineAndAuthTokenRedacted() {
        val cookie = OptStore.redactSecrets("curl -H \"Cookie: sesi=abc123; tema=gelap\" https://x")
        assertFalse(cookie.contains("abc123"))
        assertFalse(cookie.contains("gelap"))
        val auth = OptStore.redactSecrets("Authorization: Token abc123rahasia")
        assertFalse(auth.contains("abc123rahasia"))
    }

    @Test
    fun curlUserAndSshpassRedacted() {
        assertFalse(OptStore.redactSecrets("curl -u budi:rahasia123 https://x").contains("rahasia123"))
        assertFalse(OptStore.redactSecrets("curl --user budi:rahasia123 https://x").contains("rahasia123"))
        assertFalse(OptStore.redactSecrets("sshpass -p rahasia123 ssh host").contains("rahasia123"))
    }

    @Test
    fun jwtHexUuidEmailRedacted() {
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.tandatanganrahasia"
        assertFalse(OptStore.redactSecrets("token $jwt").contains("tandatanganrahasia"))
        assertFalse(OptStore.redactSecrets("kunci 0123456789abcdef0123456789abcdef").contains("0123456789abcdef"))
        assertFalse(
            OptStore.redactSecrets("id 123e4567-e89b-12d3-a456-426614174000")
                .contains("123e4567"),
        )
        assertFalse(OptStore.redactSecrets("hubungi budi@contoh.id").contains("budi@contoh.id"))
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
