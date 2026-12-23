package id.optmobileku

import id.optmobileku.core.AppManager
import id.optmobileku.core.RarelyUsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Logika murni rekomendasi jarang dipakai: pemetaan kode bucket
 * Android, kandidat rare/restricted/never saja, yang tidak terbaca
 * tidak pernah dihitung jarang, daftar lindung menang, dan urutan
 * bucket paling jarang lalu ukuran terbesar.
 */
class RarelyUsedTest {

    private fun input(
        pkg: String,
        bucketCode: Int?,
        label: String = pkg,
        isSystem: Boolean = false,
        enabled: Boolean = true,
        installed: Boolean = true,
        protectedReason: String? = null,
        tier: AppManager.RiskTier = AppManager.RiskTier.AMAN,
        apkBytes: Long? = null,
        dataBytes: Long? = null,
        cacheBytes: Long? = null,
        profile: String? = null,
    ) = RarelyUsed.Input(
        pkg = pkg,
        label = label,
        isSystem = isSystem,
        enabled = enabled,
        installedForUser0 = installed,
        protectedReason = protectedReason,
        tier = tier,
        bucketCode = bucketCode,
        apkBytes = apkBytes,
        dataBytes = dataBytes,
        cacheBytes = cacheBytes,
        profile = profile,
    )

    @Test
    fun bucketCodesMapToAndroidStandbyBuckets() {
        assertEquals(RarelyUsed.Bucket.EXEMPTED, RarelyUsed.bucketFromCode(5))
        assertEquals(RarelyUsed.Bucket.ACTIVE, RarelyUsed.bucketFromCode(10))
        assertEquals(
            RarelyUsed.Bucket.WORKING_SET, RarelyUsed.bucketFromCode(20),
        )
        assertEquals(RarelyUsed.Bucket.FREQUENT, RarelyUsed.bucketFromCode(30))
        assertEquals(RarelyUsed.Bucket.RARE, RarelyUsed.bucketFromCode(40))
        assertEquals(
            RarelyUsed.Bucket.RESTRICTED, RarelyUsed.bucketFromCode(45),
        )
        assertEquals(RarelyUsed.Bucket.NEVER, RarelyUsed.bucketFromCode(50))
        assertNull(RarelyUsed.bucketFromCode(null))
        assertNull(RarelyUsed.bucketFromCode(0))
        assertNull(RarelyUsed.bucketFromCode(999))
    }

    @Test
    fun parseBucketOutputRejectsAnythingButKnownCode() {
        assertEquals(RarelyUsed.Bucket.RARE, RarelyUsed.parseBucketOutput("40"))
        assertEquals(
            RarelyUsed.Bucket.NEVER, RarelyUsed.parseBucketOutput(" 50\n"),
        )
        assertNull(RarelyUsed.parseBucketOutput(null))
        assertNull(RarelyUsed.parseBucketOutput(""))
        assertNull(RarelyUsed.parseBucketOutput("rare"))
        assertNull(RarelyUsed.parseBucketOutput("Error: unknown package"))
        assertNull(RarelyUsed.parseBucketOutput("999"))
    }

    @Test
    fun onlyRareRestrictedNeverAreCandidates() {
        val result = RarelyUsed.evaluate(
            listOf(
                input("com.exempted", 5),
                input("com.active", 10),
                input("com.working", 20),
                input("com.frequent", 30),
                input("com.rare", 40),
                input("com.restricted", 45),
                input("com.never", 50),
            ),
        )
        assertEquals(
            listOf("com.never", "com.restricted", "com.rare"),
            result.recommendations.map { it.pkg },
        )
        assertEquals(0, result.unknownCount)
        assertEquals(7, result.assessedCount)
    }

    @Test
    fun unknownBucketIsNotCountedAsRarelyUsed() {
        val result = RarelyUsed.evaluate(
            listOf(
                input("com.unknown", null),
                input("com.foreign", 999),
                input("com.rare", 40),
            ),
        )
        assertEquals(listOf("com.rare"), result.recommendations.map { it.pkg })
        assertEquals(2, result.unknownCount)
    }

    @Test
    fun protectedAndLockedAppsAreNeverRecommended() {
        val result = RarelyUsed.evaluate(
            listOf(
                input("com.launcher", 50, protectedReason = "Launcher bawaan"),
                input(
                    "com.keyboard", 50,
                    tier = AppManager.RiskTier.TERKUNCI,
                    protectedReason = "Keyboard bawaan",
                ),
                input("com.rare", 40),
            ),
        )
        assertEquals(listOf("com.rare"), result.recommendations.map { it.pkg })
        assertEquals(2, result.protectedSkippedCount)
        assertEquals(1, result.assessedCount)
    }

    @Test
    fun removedAndDisabledAppsAreSkipped() {
        val result = RarelyUsed.evaluate(
            listOf(
                input("com.removed", 50, installed = false),
                input("com.disabled", 50, enabled = false),
            ),
        )
        assertTrue(result.recommendations.isEmpty())
        assertEquals(0, result.assessedCount)
        assertEquals(0, result.unknownCount)
    }

    @Test
    fun orderIsRarestBucketThenLargestKnownSize() {
        val result = RarelyUsed.evaluate(
            listOf(
                input("com.rare.big", 40, apkBytes = 900),
                input("com.never.small", 50, apkBytes = 10),
                input("com.rare.small", 40, apkBytes = 100, cacheBytes = 50),
                input("com.rare.unknown", 40),
                input("com.restricted", 45, apkBytes = 5_000),
            ),
        )
        assertEquals(
            listOf(
                "com.never.small",
                "com.restricted",
                "com.rare.big",
                "com.rare.small",
                "com.rare.unknown",
            ),
            result.recommendations.map { it.pkg },
        )
        assertEquals(150L, result.recommendations[3].knownBytes)
        assertNull(result.recommendations[4].knownBytes)
    }

    @Test
    fun actionsFollowExistingSafePaths() {
        val user = RarelyUsed.evaluate(
            listOf(input("com.user", 40, isSystem = false)),
        ).recommendations.single()
        assertEquals(
            listOf(
                RarelyUsed.Action.SLEEP,
                RarelyUsed.Action.FREEZE,
                RarelyUsed.Action.TRIM_CACHE,
            ),
            user.actions,
        )

        val system = RarelyUsed.evaluate(
            listOf(
                input(
                    "com.system", 40, isSystem = true,
                    tier = AppManager.RiskTier.SEDANG,
                ),
            ),
        ).recommendations.single()
        assertTrue(RarelyUsed.Action.UNINSTALL_USER0 in system.actions)

        // Profil Tidur yang sudah aktif tidak ditawarkan ulang.
        val sleeping = RarelyUsed.evaluate(
            listOf(input("com.sleeping", 45, profile = AppManager.PROFILE_TIDUR)),
        ).recommendations.single()
        assertFalse(RarelyUsed.Action.SLEEP in sleeping.actions)
        assertTrue(RarelyUsed.Action.FREEZE in sleeping.actions)
    }

    @Test
    fun uncertainProtectionOnlyOffersCacheTrim() {
        val result = RarelyUsed.evaluate(
            listOf(input("com.system", 50, isSystem = true)),
            protectionUncertain = true,
        )
        assertEquals(
            listOf(RarelyUsed.Action.TRIM_CACHE),
            result.recommendations.single().actions,
        )
    }
}
