package com.aetheria.aura.inference

import android.content.Context
import android.util.Log
import com.google.ai.edge.litert.InterpreterApi
import com.google.ai.edge.litert.LiteRt
import com.google.ai.edge.litert.gpu.GpuDelegate
import com.google.ai.edge.litert.qnn.QnnDelegate
import timber.log.Timber

/**
 * Local inference engine with Qualcomm QNN NPU → GPU → CPU fallback.
 * Logs which backend is active at runtime.
 */
class LocalInferenceEngine private constructor(
    private val context: Context,
    private val modelPath: String,
    private val activeBackend: Backend
) {

    private var interpreter: InterpreterApi? = null

    companion object {
        private const val TAG = "LocalInferenceEngine"

        enum class Backend(val priority: Int, val name: String) {
            QNN_NPU(3, "QNN_NPU"),
            GPU_OPENCL(2, "GPU_OPENCL"),
            CPU(1, "CPU")
        }

        @Volatile
        private var INSTANCE: LocalInferenceEngine? = null

        /**
         * Initialize the inference engine with automatic backend fallback.
         * Tries QNN NPU first, then GPU, then CPU.
         */
        suspend fun initialize(
            context: Context,
            modelPath: String
        ): LocalInferenceEngine {
            return withContext(kotlinx.coroutines.Dispatchers.IO) {
                val backends = Backend.values().sortedByDescending { it.priority }
                var lastError: Exception? = null

                for (backend in backends) {
                    Timber.tag(TAG).i("Attempting to initialize with backend: ${backend.name}")
                    try {
                        val engine = tryCreateEngine(context, modelPath, backend)
                        Timber.tag(TAG).i("Successfully initialized with backend: ${backend.name}")
                        INSTANCE = engine
                        return@withContext engine
                    } catch (e: Exception) {
                        Timber.tag(TAG).w(e, "Backend ${backend.name} failed to initialize, trying next...")
                        lastError = e
                    }
                }

                throw IllegalStateException("All backends failed to initialize", lastError)
            }
        }

        private fun tryCreateEngine(
            context: Context,
            modelPath: String,
            backend: Backend
        ): LocalInferenceEngine {
            val options = InterpreterApi.Options().apply {
                when (backend) {
                    Backend.QNN_NPU -> {
                        // QNN delegate for Hexagon NPU
                        val qnnDelegate = QnnDelegate.Builder()
                            .setBackendType(QnnDelegate.BackendType.HTP)
                            .setLogLevel(QnnDelegate.LogLevel.INFO)
                            .build()
                        addDelegate(qnnDelegate)
                    }
                    Backend.GPU_OPENCL -> {
                        // GPU delegate via OpenCL on Adreno
                        val gpuDelegate = GpuDelegate.Builder(context)
                            .setPrecisionLossAllowed(true)
                            .setInferencePreference(GpuDelegate.InferencePreference.SUSTAINED_SPEED)
                            .build()
                        addDelegate(gpuDelegate)
                    }
                    Backend.CPU -> {
                        // No delegate = CPU fallback
                    }
                }
            }

            val interpreter = LiteRt.createInterpreter(context, modelPath, options)
            return LocalInferenceEngine(context, modelPath, backend)
        }

        fun getInstance(): LocalInferenceEngine? = INSTANCE

        fun shutdown() {
            INSTANCE?.interpreter?.close()
            INSTANCE = null
        }
    }

    init {
        val options = InterpreterApi.Options()
        interpreter = LiteRt.createInterpreter(context, modelPath, options)
    }

    fun getActiveBackend(): Backend = activeBackend

    fun getInputShape(): IntArray = interpreter?.getInputTensor(0)?.shape?.toIntArray() ?: intArrayOf()

    fun getOutputShape(): IntArray = interpreter?.getOutputTensor(0)?.shape?.toIntArray() ?: intArrayOf()

    /**
     * Run inference with the active backend.
     * Input/Output handling depends on the specific model format.
     */
    suspend fun runInference(input: FloatArray): FloatArray {
        return withContext(kotlinx.coroutines.Dispatchers.IO) {
            val interp = interpreter ?: throw IllegalStateException("Interpreter not initialized")
            val inputTensor = interp.getInputTensor(0)
            val outputTensor = interp.getOutputTensor(0)

            inputTensor.loadBuffer(input)
            interp.run()
            val output = FloatArray(outputTensor.shape.fold(1) { acc, dim -> acc * dim })
            outputTensor.readBuffer(output)
            output
        }
    }

    /**
     * Run inference with generic input/output objects for flexibility.
     */
    suspend fun runInferenceGeneric(input: Any): Any {
        return withContext(kotlinx.coroutines.Dispatchers.IO) {
            val interp = interpreter ?: throw IllegalStateException("Interpreter not initialized")
            // Generic implementation - override in subclass for specific models
            throw UnsupportedOperationException("Use model-specific inference method")
        }
    }
}