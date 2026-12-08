package com.aetheria.aura

import com.aetheria.aura.models.TierRouter
import org.junit.Test
import org.junit.Assert.*

/** Tests for TierRouter tier selection logic. */
class TierRouterTest {

    @Test fun `FAST for simple commands`() {
        val result = TierRouter.selectTierForCommand("open calculator")
        assertEquals("FAST", result.name)
    }

    @Test fun `SMART for multi-step commands`() {
        val result = TierRouter.selectTierForCommand("plan a trip to Etsy")
        assertEquals("SMART", result.name)
    }

    @Test fun `SMART for application forms`() {
        val result = TierRouter.selectTierForCommand("fill out job application")
        assertEquals("SMART", result.name)
    }

    @Test fun `VISION needed for sparse tree with visual command`() {
        val sparse = "{\"node\": {\"clickable\": true}}"
        assertTrue(TierRouter.needsVision(sparse, "describe this photo"))
    }

    @Test fun `VISION not needed for dense tree`() {
        val dense = "\"clickable\" \"clickable\" \"clickable\" \"clickable\" \"clickable\""
        assertFalse(TierRouter.needsVision(dense, "describe this photo"))
    }
}
