package me.djyx.modularime.core
import org.junit.Test
import org.junit.Assert.assertTrue
class CoreTest {
    @Test fun portableSuite(){assertTrue(PortableChecks.runAll()>=39)}
}
