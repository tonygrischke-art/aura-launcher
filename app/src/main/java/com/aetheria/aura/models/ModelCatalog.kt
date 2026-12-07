package com.aetheria.aura.models

/** UNVERIFIED placeholder entries. Real HF filenames get checked later. */
object ModelCatalog {
    private const val GB = 1024L * 1024 * 1024

    val fastCandidates = listOf(
        ModelInfo(ModelTier.FAST, "ChiKoi-3B-Abliterated-Q4_K_M", 2 * GB, "chikoi-3b-abliterated-q4_k_m.gguf"),
        ModelInfo(ModelTier.FAST, "Mistral-7B-Abliterated-Q3_K_L", 4 * GB, "mistral-7b-abliterated-q3_k_l.gguf")
    )

    val smartCandidates = listOf(
        ModelInfo(ModelTier.SMART, "Llama-3-8B-Abliterated-Q4_K_M", 4 * GB, "llama-3-8b-abliterated-q4_k_m.gguf"),
        ModelInfo(ModelTier.SMART, "Nemotron-12B-Abliterated-Q5_K_M", 8 * GB, "nemotron-12b-abliterated-q5_k_m.gguf")
    )

    val visionCandidates = listOf(
        ModelInfo(
            ModelTier.VISION, "ChiKoi7/Qwen3-VL-2B-Instruct-Heretic", 2 * GB,
            "qwen3-vl-2b-instruct-heretic-q4_k_m.gguf",
            mmprojFile = "qwen3-vl-2b-instruct-heretic-mmproj.f16.gguf"
        )
    )

    val allCandidates = fastCandidates + smartCandidates + visionCandidates
}
