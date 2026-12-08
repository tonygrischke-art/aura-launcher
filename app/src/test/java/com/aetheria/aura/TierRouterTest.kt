package com.aetheria.aura

import com.aetheria.aura.models.TierRouter
import org.junit.Test
import org.junit.Assert.*

/** Tests for TierRouter tier selection logic. */
class TierRouterTest {

    @Test fun `FAST for simple commands`() {
        val router = TierRouter()
        val result = router.selectTierForCommand("open calculator")
        assertEquals("FAST", result.name)
    }

    @Test fun `SMART for multi-step commands`() {
        val router = TierRouter()
        val result = router.selectTierForCommand("plan a trip to Etsy")
        assertEquals("SMART", result.name)
    }

    @Test fun `SMART for application forms`() {
        val router = TierRouter()
        val result = router.selectTierForCommand("fill out job application")
        assertEquals("SMART", result.name)
    }

    @Test fun `VISION for describe/photo commands`() {
        val router = TierRouter()
        val result = router.selectTierForCommand("describe this photo")
        assertEquals("VISION", result.name)
    }
}
