package id.optmobileku

import id.optmobileku.core.ApkVerifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkVerifierTest {

    private fun result(
        packageName: String?,
        signers: List<String>,
    ) = ApkVerifier.Result(
        packageName = packageName,
        versionName = "1.0.0",
        versionCode = 14,
        signerSha256 = signers,
        fileSha256 = "00",
        fileBytes = 1,
    )

    @Test
    fun officialPackageAndSignerMatch() {
        val r = result(
            BuildConfig.APPLICATION_ID,
            listOf(ApkVerifier.SIGNER_PIN_SHA256),
        )
        assertTrue(r.packageMatches)
        assertTrue(r.signerMatches)
        assertTrue(r.isOfficialUpdate)
    }

    @Test
    fun wrongSignerIsRejected() {
        val r = result(BuildConfig.APPLICATION_ID, listOf("FF".repeat(32)))
        assertTrue(r.packageMatches)
        assertFalse(r.signerMatches)
        assertFalse(r.isOfficialUpdate)
    }

    @Test
    fun wrongPackageIsRejected() {
        val r = result(
            "com.example.other",
            listOf(ApkVerifier.SIGNER_PIN_SHA256),
        )
        assertFalse(r.packageMatches)
        assertFalse(r.isOfficialUpdate)
    }

    @Test
    fun missingSignerIsRejected() {
        val r = result(BuildConfig.APPLICATION_ID, emptyList())
        assertFalse(r.signerMatches)
        assertFalse(r.isOfficialUpdate)
    }
}
