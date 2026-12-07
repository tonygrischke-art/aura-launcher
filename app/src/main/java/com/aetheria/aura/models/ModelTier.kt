package com.aetheria.aura.models

/** Three-tier model architecture, GGUF via llama.cpp. NPU is not default. */
enum class ModelTier(val id: String) {
    FAST("fast"), SMART("smart"), VISION("vision");

    val displayName: String
        get() = when (this) {
            FAST -> "Fast (100-500M)"
            SMART -> "Smart (2-4B)"
            VISION -> "Vision (Qwen3-VL)"
        }

    val computeUnit: String get() = "gpu"

    val description: String
        get() = when (this) {
            FAST -> "Small GGUF for instant response"
            SMART -> "2-4B GGUF for planning and reasoning"
            VISION -> "Qwen3-VL-2B VLM with mmproj"
        }
}

data class ModelInfo(
    val tier: ModelTier,
    val name: String,
    val sizeBytes: Long,
    val ggufFile: String,
    val mmprojFile: String? = null,
    val tokensPerSecond: Double = 0.0,
    val isLoaded: Boolean = false,
    val isDefault: Boolean = false
) {
    val sizeDisplay: String
        get() = when {
            sizeBytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(sizeBytes / (1024.0 * 1024 * 1024))
            sizeBytes >= 1024L * 1024 -> "%.0f MB".format(sizeBytes / (1024.0 * 1024))
            else -> "${sizeBytes / 1024} KB"
        }
}
