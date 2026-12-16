package br.com.jarvis.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionLogTest {
    @Test fun keepsNewestFirstAndRespectsCapacity() {
        val log = ActionLog(capacity = 3)
        (1..5).forEach { log.add("ação $it", it % 2 == 0, it.toLong()) }
        val items = log.snapshot()
        assertEquals(listOf("ação 5", "ação 4", "ação 3"), items.map { it.description })
        assertTrue(items[1].success)
        log.clear()
        assertTrue(log.snapshot().isEmpty())
    }

    @Test fun onlyActiveSessionAllowsActions() {
        assertTrue(SessionState.ACTIVE.allowsActions)
        assertFalse(SessionState.PAUSED.allowsActions)
        assertFalse(SessionState.INACTIVE.allowsActions)
    }
}
