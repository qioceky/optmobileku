package id.optmobileku

import id.optmobileku.core.DeviceMatrix
import id.optmobileku.core.DeviceMatrix.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parser/klasifikasi murni matriks kompatibilitas: inti kejujuran
 * tiga keadaan — gagal probe tidak pernah jadi "tidak didukung".
 */
class DeviceMatrixTest {

    private fun classify(
        exitCode: Int? = 0,
        output: String = "",
        truncated: Boolean = false,
        timedOut: Boolean = false,
        binderDead: Boolean = false,
        recognized: Boolean = false,
        cleanAnswerMeansUnsupported: Boolean = false,
    ): Verdict = DeviceMatrix.classifyProbe(
        exitCode, output, truncated, timedOut, binderDead,
        recognized, cleanAnswerMeansUnsupported,
    )

    @Test
    fun recognizedAnswerIsSupported() {
        assertEquals(Verdict.SUPPORTED, classify(output = "standard", recognized = true))
    }

    @Test
    fun shizukuNotReadyIsUnknownNotUnsupported() {
        // exitCode null = perintah tidak pernah jalan (Shizuku mati).
        assertEquals(Verdict.UNKNOWN, classify(exitCode = null))
        assertEquals(
            Verdict.UNKNOWN,
            classify(exitCode = null, cleanAnswerMeansUnsupported = true),
        )
    }

    @Test
    fun timeoutAndBinderDeathAreUnknown() {
        assertEquals(Verdict.UNKNOWN, classify(timedOut = true, recognized = true))
        assertEquals(Verdict.UNKNOWN, classify(binderDead = true, recognized = true))
        assertEquals(Verdict.UNKNOWN, classify(exitCode = -998, timedOut = true))
    }

    @Test
    fun missingCommandIsUnsupported() {
        assertEquals(
            Verdict.UNSUPPORTED,
            classify(exitCode = 1, output = "Unknown command: list-modes"),
        )
        assertEquals(
            Verdict.UNSUPPORTED,
            classify(exitCode = 1, output = "Can't find service: game"),
        )
        assertEquals(
            Verdict.UNSUPPORTED,
            classify(exitCode = 1, output = "No shell command implementation."),
        )
    }

    @Test
    fun foreignFormatIsUnknown() {
        // Jawaban bersih tapi bentuknya tidak dikenal: bukan bukti
        // fitur tidak ada, kecuali probe bantuan pm.
        assertEquals(Verdict.UNKNOWN, classify(output = "sesuatu yang asing"))
        assertEquals(Verdict.UNKNOWN, classify(exitCode = 1, output = ""))
        assertEquals(Verdict.UNKNOWN, classify(output = ""))
    }

    @Test
    fun cleanHelpWithoutFlagIsUnsupported() {
        val help = "usage: pm clear [--user USER_ID] PACKAGE"
        assertEquals(
            Verdict.UNSUPPORTED,
            classify(output = help, cleanAnswerMeansUnsupported = true),
        )
        // Bantuan terpotong bisa saja menyembunyikan flag-nya.
        assertEquals(
            Verdict.UNKNOWN,
            classify(output = help, truncated = true, cleanAnswerMeansUnsupported = true),
        )
        // Bantuan gagal (exit bukan 0) bukan bukti apa-apa.
        assertEquals(
            Verdict.UNKNOWN,
            classify(exitCode = 1, output = help, cleanAnswerMeansUnsupported = true),
        )
    }

    @Test
    fun standbyBucketParsing() {
        assertEquals(10, DeviceMatrix.parseStandbyBucket("10\n"))
        assertEquals(45, DeviceMatrix.parseStandbyBucket("\n 45 \n"))
        assertNull(DeviceMatrix.parseStandbyBucket("active"))
        assertNull(DeviceMatrix.parseStandbyBucket(""))
        assertNull(DeviceMatrix.parseStandbyBucket("999"))
    }

    @Test
    fun vendorKeysClassification() {
        assertEquals(Verdict.SUPPORTED, DeviceMatrix.classifyVendorKeys(1, 3, 0))
        assertEquals(Verdict.SUPPORTED, DeviceMatrix.classifyVendorKeys(1, 0, 3))
        assertEquals(Verdict.UNSUPPORTED, DeviceMatrix.classifyVendorKeys(0, 4, 0))
        assertEquals(Verdict.UNKNOWN, DeviceMatrix.classifyVendorKeys(0, 3, 1))
        assertEquals(Verdict.UNKNOWN, DeviceMatrix.classifyVendorKeys(0, 0, 4))
    }

    @Test
    fun usageAccessClassification() {
        assertEquals(Verdict.SUPPORTED, DeviceMatrix.classifyUsageAccess(true))
        assertEquals(Verdict.UNSUPPORTED, DeviceMatrix.classifyUsageAccess(false))
        assertEquals(Verdict.UNKNOWN, DeviceMatrix.classifyUsageAccess(null))
    }

    @Test
    fun ratesFormatting() {
        assertEquals("60, 90, 120", DeviceMatrix.formatRates(listOf(120f, 60f, 90.0f, 60f)))
        assertEquals("60", DeviceMatrix.formatRates(listOf(59.94f)))
        assertEquals("", DeviceMatrix.formatRates(emptyList()))
        assertEquals("", DeviceMatrix.formatRates(listOf(0f, -1f)))
    }

    @Test
    fun reportShapeContainsOnlyGivenRows() {
        val text = DeviceMatrix.formatReport(
            title = "Judul",
            meta = listOf("Versi: 1", "Dibuat: sekarang"),
            rows = listOf(
                Triple("Perangkat", "Didukung", "Merek Model"),
                Triple("Game Mode", "Tidak diketahui", "belum bisa diperiksa"),
            ),
            note = "Catatan akhir",
        )
        assertTrue(text.startsWith("Judul\nVersi: 1\nDibuat: sekarang\n\n"))
        assertTrue("- Perangkat: Didukung — Merek Model" in text)
        assertTrue("- Game Mode: Tidak diketahui — belum bisa diperiksa" in text)
        assertTrue(text.endsWith("Catatan akhir"))
    }
}
