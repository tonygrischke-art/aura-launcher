package com.aetheria.aura.models

/** Three-tier model architecture, all Heretic/abliterated, GGUF via llama.cpp runtime.
 *  - FAST: ~100-500M class for instant intent parsing & simple commands
 *  - SMART: ~2-4B class for planning/multi-step reasoning
 *  - VISION: Qwen3-VL-class Heretic/abliterated VLM (GGUF + mmproj) for screens/photos
 *
 *  ComputeUnit: gpu (default) or cpu. NPU is optional later, NOT default.
 */
public enum class ModelTier : String {
    FAST("fast"), SMART("smart"), VISION("vision");

    val displayName: String
        get() = when (this) {
            ModelTier.FAST -> "Fast (100-500M)"
            ModelTier.SMART -> "Smart (2-4B)"
            ModelTier.VISION -> "Vision (Qwen3-VL)"
        }

    val computeUnit: String
        get() = when (this) {
            ModelTier.FAST -> "gpu"
            ModelTier.SMART -> "gpu"
            ModelTier.VISION -> "gpu"
        }

    val description: String
        get() = when (this) {
            ModelTier.FAST -> "Abliterated 100-500M GGUF for instant response"
            ModelTier.SMART -> "Abliterated 2-4B GGUF for planning & reasoning"
            ModelTier.VISION -> "Abliterated Qwen3-VL-2B Heretic VLM with mmproj"
        }
}

public data class ModelInfo(
    val tier: ModelTier,
    val name: String,
    val sizeBytes: Long,
    val ggufFile: String,       // filename of the .gguf model
    val mmprojFile: String? = null,  // multimodal projection file for VISION
    val tokensPerSecond: Double = 0.0,
    val isLoaded: Boolean = false,
    val isDefault: Boolean = false
) {
    val sizeDisplay: String
        get() {
            if (sizeBytes >= 1024L * 1024 * 1024) {
                "${(sizeBytes / (1024 * 1024 * 1024)).toFloat()} GB"
            } else if (sizeBytes >= 1024L * 1024) {
                "${(sizeBytes / (1024 * 1024)).toFloat()} MB"
            } else {
                "${sizeBytes} KB"
            }
        }
}

/** Companion with pre-defined model candidates. All are Heretic/abliterated. */
object ModelCatalog {

    /** FAST tier candidates: small abliterated models for instant parsing */
    val fastCandidates = listOf(
        ModelInfo(
            tier = ModelTier.FAST,
            name = "ChiKoi-3B-Abliterated-Q4_K_M",
            ggufFile = "chikoi-3b-abliterated-q4_k_m.gguf",
            sizeBytes = 2147483648L // 2GB approximate
        ),
        ModelInfo(
            tier = ModelTier.FAST,
            name = "Mistral-7B-Abliterated-Q3_K_L",
            ggufFile = "mistral-7b-abliterated-q3_k_l.gguf",
            sizeBytes = 4294967296L // 4GB approximate
        )
    )

    /** SMART tier candidates: medium abliterated models for planning/reasoning */
    val smartCandidates = listOf(
        ModelInfo(
            tier = ModelTier.SMART,
            name = "Llama-3-8B-Abliterated-Q4_K_M",
            ggufFile = "llama-3-8b-abliterated-q4_k_m.gguf",
            sizeBytes = 4294967296L // 4GB approximate
        ),
        ModelInfo(
            tier = ModelTier.SMART,
            name = "Nemotron-12B-Abliterated-Q5_K_M",
            ggufFile = "nemotron-12b-abliterated-q5_k_m.gguf",
            sizeBytes = 8589934592L // 8GB approximate
        )
    )

    /** VISION tier candidates: Qwen3-VL Heretic/abliterated with mmproj */
    val visionCandidates = listOf(
        ModelInfo(
            tier = ModelTier.VISION,
            name = "ChiKoi7/Qwen3-VL-2B-Instruct-Heretic",
            ggufFile = "qwen3-vl-2b-instruct-heretic-q4_k_m.gguf",
            mmprojFile = "qwen3-vl-2b-instruct-heretic-mmproj.f16.gguf",
            sizeBytes = 2147483648L // 2GB approximate
        )
    )

    /** All candidates across tiers, in default preference order */
    val allCandidates = fastCandidates + smartCandidates + visionCandidates
}