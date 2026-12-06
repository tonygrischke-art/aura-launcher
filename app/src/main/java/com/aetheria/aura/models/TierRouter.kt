package com.aetheria.aura.models

import com.aetheria.aura.actions.AuraAction

/** TierRouter decides which ModelTier to use for a given command.
 *  Policy:
 *   - FAST by default
 *   - Escalate to SMART when command is multi-step OR FAST output fails to parse
 *   - VISION only when UI tree is too sparse to act on (Phase 4)
 */
object TierRouter {

    /** Select the initial tier for a user command.
     *  @param command the user's voice/typed command string
     *  @return the recommended ModelTier
     */
    fun selectTierForCommand(command: String): ModelTier {
        val lower = command.lowercase()

        // Heuristics for multi-step/complex commands
        val complexKeywords = listOf(
            "plan", "multi", "several", "then", "after that",
            "first", "second", "finally", "complete", "task",
            "application", "form", "application form",
            "job", "etsy", "listing", "poster",
            "research", "describe", "value",
            "benefits", "renew", "application"
        )

        for (kw in complexKeywords) {
            if (lower.contains(kw)) {
                return ModelTier.SMART
            }
        }

        // Default to FAST for simple commands
        return ModelTier.FAST
    }

    /** Escalate tier if the FAST output failed to parse/actionable.
     *  @param previousAction the AuraAction that was parsed (likely from FAST tier)
     *  @param parseSuccess whether the parse succeeded without fallback
     *  @return potentially upgraded tier
     */
    fun maybeEscalateTier(
        previousAction: AuraAction,
        parseSuccess: Boolean
    ): ModelTier {
        return if (!parseSuccess) {
            // FAST output was too messy/unparseable → try SMART
            ModelTier.SMART
        } else {
            // Parsed successfully, stay at current tier
            ModelTier.FAST
        }
    }

    /** Determine if VISION tier is needed based on UI tree sparsity.
     *  @param screenTree JSON dump of the current screen's accessibility tree
     *  @param command the original command
     *  @return true if VISION should be used
     */
    fun needsVision(
        screenTree: String?,
        command: String
    ): Boolean {
        // VISION when: very few nodes OR command involves visual description
        val isSparse = screenTree?.let { tree ->
            // Simple sparsity check: fewer than 5 interactive nodes
            tree.split("\"clickable\"").size < 5
        } ?: false

        val isVisualCommand = command.lowercase().contains("describe") ||
            command.lowercase().contains("photo") ||
            command.lowercase().contains("picture") ||
            command.lowercase().contains("value") ||
            command.lowercase().contains("price")

        return isSparse && isVisualCommand
    }
}