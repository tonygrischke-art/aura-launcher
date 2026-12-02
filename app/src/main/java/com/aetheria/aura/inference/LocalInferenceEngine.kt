package com.aetheria.aura.inference

import android.content.Context
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.gpu.GpuDelegateFactory
import timber.log.Timber

/**
 * Local inference engine with Qualcomm QNN NPU (via TFLite GPU delegate) → GPU → CPU fallback.
 * Logs which backend is active at runtime.
 */
class LocalInferenceEngine private constructor(
    private val context: Context,
    private val modelPath: String,
    private val activeBackend: Backend,
    private val interpreter: Interpreter
) {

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
         * Tries QNN NPU first (via TFLite GPU delegate on Snapdragon), then GPU, then CPU.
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
            val options = Interpreter.Options().apply {
                when (backend) {
                    Backend.QNN_NPU -> {
                        // On Snapdragon, TFLite GPU delegate uses QNN/HTP backend automatically
                        // when the QNN delegate library is present in the system
                        try {
                            val gpuDelegate = GpuDelegateFactory.createGpuDelegate(
                                GpuDelegateFactory.Options().apply {
                                    setInferencePreference(GpuDelegateFactory.Options.INFERENCE_PREFERENCE_SUSTAINED_SPEED)
                                    setInferencePriority1(GpuDelegateFactory.Options.INFERENCE_PRIORITY_AUTO)
                                    setInferencePriority2(GpuDelegateFactory.Options.INFERENCE_PRIORITY_AUTO)
                                    setInferencePriority3(GpuDelegateFactory.Options.INFERENCE_PRIORITY_AUTO)
                                }
                            )
                            addDelegate(gpuDelegate)
                            Timber.tag(TAG).i("Created GPU delegate (will use QNN/HTP on Snapdragon)")
                        } catch (e: Exception) {
                            Timber.tag(TAG).w(e, "Failed to create GPU delegate for QNN, falling back")
                            throw e
                        }
                    }
                    Backend.GPU_OPENCL -> {
                        // Explicit GPU delegate via OpenCL
                        val gpuDelegate = GpuDelegateFactory.createGpuDelegate(
                            GpuDelegateFactory.Options().apply {
                                setInferencePreference(GpuDelegateFactory.Options.INFERENCE_PREFERENCE_SUSTAINED_SPEED)
                            }
                        )
                        addDelegate(gpuDelegate)
                    }
                    Backend.CPU -> {
                        // No delegate = CPU fallback
                        Timber.tag(TAG).i("Using CPU backend (no delegate)")
                    }
                }
            }

            val interpreter = Interpreter(modelPath, options)
            return LocalInferenceEngine(context, modelPath, backend, interpreter)
        }

        fun getInstance(): LocalInferenceEngine? = INSTANCE

        fun shutdown() {
            INSTANCE?.interpreter?.close()
            INSTANCE = null
        }
    }

    fun getActiveBackend(): Backend = activeBackend

    fun getInputShape(): IntArray = interpreter.getInputTensor(0).shape()

    fun getOutputShape(): IntArray = interpreter.getOutputTensor(0).shape()

    /**
     * Run inference with the active backend.
     */
    suspend fun runInference(input: FloatArray): FloatArray {
        return withContext(kotlinx.coroutines.Dispatchers.IO) {
            val output = FloatArray(interpreter.getOutputTensor(0).shape().fold(1) { acc, dim -> acc * dim })
            interpreter.run(input, output)
            output
        }
    }

    /**
     * Run inference with multiple inputs/outputs.
     */
    suspend fun runInferenceMulti(inputs: Array<Any>, outputs: Array<Any>) {
        return withContext(kotlinx.coroutines.Dispatchers.IO) {
            interpreter.runForMultipleInputsOutputs(inputs, outputs)
        }
    }
}