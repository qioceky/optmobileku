package id.optmobileku

import id.optmobileku.core.CommandGuard
import org.junit.Assert.assertEquals
import org.junit.Test

/** Vektor regresi klasifikator Terminal, termasuk bentuk akalan. */
class CommandGuardTest {

    private fun level(cmd: String) = CommandGuard.classify(cmd).level

    @Test
    fun readOnlyStaysLevelZero() {
        assertEquals(0, level("echo reboot"))
        assertEquals(0, level("ls -la /sdcard"))
        assertEquals(0, level("grep wipe berkas.txt"))
        assertEquals(0, level("env"))
        assertEquals(0, level("printenv PATH"))
    }

    @Test
    fun wrapperBypassesAreClassified() {
        assertEquals(2, level("env rm -rf /sdcard/x"))
        assertEquals(1, level("env FOO=1 rm berkas.txt"))
        assertEquals(1, level("env -u HOME printenv"))
        assertEquals(2, level("xargs rm -rf"))
        assertEquals(1, level("echo x | xargs -I{} rm {}"))
    }

    @Test
    fun separatorTricksAreNormalized() {
        assertEquals(2, level("rm\${IFS}-rf /sdcard/x"))
        assertEquals(2, level("rm\$IFS-rf /sdcard/x"))
        assertEquals(2, level("r''m -rf /sdcard/x"))
    }

    @Test
    fun findAndWritersAreClassified() {
        assertEquals(2, level("find /sdcard -execdir rm -rf {} +"))
        assertEquals(2, level("find . -exec rm {} ;"))
        assertEquals(1, level("echo halo | tee /sdcard/x.txt"))
        assertEquals(1, level("cp /dev/null /sdcard/x.txt"))
    }
}
