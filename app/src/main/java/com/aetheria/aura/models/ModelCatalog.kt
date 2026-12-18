package com.aetheria.aura.models

/** ModelCatalog verified against on-device files.
 *  HF raw .gguf URLs: ChiKoi-3B=401, Mistral-7B=401, Qwen3-VL-2B .gguf=404.
 *  On-device source of truth used for non-200 entries.
 */
object ModelCatalog {
    // // Sizes are exact byte counts of the on-device files (never N / GB * GB:
    // // Long integer division truncates every size to a whole GB).

    // // On-device fast model: Qwen3-1.7B heretic Q4_K_M = 1107408576 bytes (1.03 GiB)
    // // HF repo TheRaven535/ChiKoi-3B-Abliterated-Q4_K_M returns 401 (auth required)

    val fastCandidates = listOf(
        ModelInfo(ModelTier.FAST, "Qwen3-1.7B-heretic", 1107408576L, "Qwen3-1.7B-heretic-Q4_K_M.gguf")
    )

    // // On-device smart model: Qwen3-4B heretic Q4_K_M = 2497279424 bytes (2.33 GiB)
    // // HF repo returns 401; phone file p-e-w_Qwen3-4B-Instruct-2507-heretic-Q4_K_M.gguf used

    val smartCandidates = listOf(
        ModelInfo(ModelTier.SMART, "Qwen3-4B-heretic", 2497279424L, "p-e-w_Qwen3-4B-Instruct-2507-heretic-Q4_K_M.gguf")
    )

    // // On-device vision model: Qwen3-VL-2B heretic Q4_K_M = 1107410528 bytes
    // //   + mmproj-F16.gguf = 819395168 bytes (781 MiB — MB, not KB)
    // // HF repo ChiKoi7/Qwen3-VL-2B-Instruct-Heretic: API 200, raw .gguf 404
    // // On-device files: Huihui-Qwen3-VL-2B-Instruct-abliterated-Q4_K_M.gguf + mmproj-F16.gguf

    val visionCandidates = listOf(
        ModelInfo(
            ModelTier.VISION, "Qwen3-VL-2B-heretic", 1107410528L,
            "Huihui-Qwen3-VL-2B-Instruct-abliterated-Q4_K_M.gguf",
            mmprojFile = "mmproj-F16.gguf"
        )
    )

    val allCandidates = fastCandidates + smartCandidates + visionCandidates
}
