package com.aetheria.aura

import com.aetheria.aura.agent.AgentLoop
import com.aetheria.aura.agent.AgentLoopController
import com.aetheria.aura.agent.LoopStepResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Unit tests for AgentLoopController lifecycle (JVM, no Android deps). */
class AgentLoopControllerTest {

    private fun testScope() = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test
    fun `start emits Started then Finished and clears isRunning`() = runBlocking {
        val scope = testScope()
        val events = mutableListOf<AgentLoopController.LoopEvent>()
        var safetyShown = 0
        var safetyHidden = 0
        val c = AgentLoopController(
            scope,
            { events.add(it) },
            { safetyShown++ },
            { safetyHidden++ }
        ) { LoopStepResult.Success("ok") }

        c.start("open settings")
        while (c.isRunning) delay(10)

        assertFalse(c.isRunning)
        assertEquals(1, safetyShown)
        assertEquals(1, safetyHidden)
        assertTrue(events.first() is AgentLoopController.LoopEvent.Started)
        assertTrue(events.last() is AgentLoopController.LoopEvent.Finished)
        val finished = events.last() as AgentLoopController.LoopEvent.Finished
        assertTrue(finished.result is LoopStepResult.Success)
        scope.cancel()
    }

    @Test
    fun `blank command is ignored`() {
        val scope = testScope()
        var ran = false
        val c = AgentLoopController(scope, {}, {}, {}) {
            ran = true
            LoopStepResult.Success("x")
        }
        c.start("   ")
        assertFalse(c.isRunning)
        assertFalse(ran)
        scope.cancel()
    }

    @Test
    fun `stop aborts a suspended loop and sets abortRequested`() = runBlocking {
        val scope = testScope()
        val started = AtomicInteger(0)
        AgentLoop.abortRequested = false
        val c = AgentLoopController(scope, {}, {}, {}) {
            started.incrementAndGet()
            suspendCancellableCoroutine<LoopStepResult> { }
        }
        c.start("do something long")
        while (started.get() == 0) delay(10)
        assertTrue(c.isRunning)

        c.stop()
        assertTrue(AgentLoop.abortRequested)
        while (c.isRunning) delay(10)
        assertFalse(c.isRunning)
        scope.cancel()
    }

    @Test
    fun `second start while running is a no-op`() = runBlocking {
        val scope = testScope()
        val calls = AtomicInteger(0)
        val c = AgentLoopController(scope, {}, {}, {}) {
            calls.incrementAndGet()
            suspendCancellableCoroutine<LoopStepResult> { }
        }
        c.start("one")
        while (calls.get() == 0) delay(10)
        c.start("two")
        assertEquals(1, calls.get())
        c.stop()
        while (c.isRunning) delay(10)
        scope.cancel()
    }

    @Test
    fun `runner exception becomes Finished Error`() = runBlocking {
        val scope = testScope()
        val events = mutableListOf<AgentLoopController.LoopEvent>()
        val c = AgentLoopController(scope, { events.add(it) }, {}, {}) {
            throw RuntimeException("boom")
        }
        c.start("explode")
        while (c.isRunning) delay(10)
        val finished = events.last() as AgentLoopController.LoopEvent.Finished
        assertTrue(finished.result is LoopStepResult.Error)
        assertTrue((finished.result as LoopStepResult.Error).reason.contains("boom"))
        scope.cancel()
    }
}
