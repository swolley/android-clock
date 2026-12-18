package it.sveglialuoghi.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationGuardTest {
    @Test fun secondStartIsRefusedUntilReset() {
        val g = OperationGuard()
        assertTrue(g.tryStart())
        assertFalse(g.tryStart())
        g.reset()
        assertTrue(g.tryStart())
    }
}
