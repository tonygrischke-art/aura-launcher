package com.aetheria.aura

import com.aetheria.aura.models.ModelCatalog
import org.junit.Test
import org.junit.Assert.*

/** Tests for ModelCatalog invariants. */
class CatalogInvariantsTest {

    @Test fun `all tiers have at least one entry`() {
        val fast = ModelCatalog.fastCandidates.size
        val smart = ModelCatalog.smartCandidates.size
        val vision = ModelCatalog.visionCandidates.size
        assertTrue("FAST must have at least 1 model, has $fast", fast > 0)
        assertTrue("SMART must have at least 1 model, has $smart", smart > 0)
        assertTrue("VISION must have at least 1 model, has $vision", vision > 0)
    }

    @Test fun `VISION entries have mmproj`() {
        for (model in ModelCatalog.visionCandidates) {
            assertNotNull("VISION model ${model.name} must have mmprojFile", model.mmprojFile)
            assertTrue("VISION model ${model.name} mmprojFile must reference an mmproj file", model.mmprojFile!!.contains("mmproj", ignoreCase = true))
        }
    }

    @Test fun `no model has empty ggufFile`() {
        for (list in listOf(ModelCatalog.fastCandidates, ModelCatalog.smartCandidates, ModelCatalog.visionCandidates)) {
            for (model in list) {
                assertNotNull("model ${model.name} ggufFile must not be null", model.ggufFile)
                assertTrue("model ${model.name} ggufFile must not be empty", model.ggufFile.isNotEmpty())
            }
        }
    }

    @Test fun `all models are abliterated or heretic variants`() {
        for (list in listOf(ModelCatalog.fastCandidates, ModelCatalog.smartCandidates, ModelCatalog.visionCandidates)) {
            for (model in list) {
                assertTrue("model ${model.name} must be an abliterated/heretic variant",
                    model.name.contains("abliterated", ignoreCase = true) || model.name.contains("heretic", ignoreCase = true))
            }
        }
    }
}
