# Model Conversion for Snapdragon (QNN)

## Current Model Status

**The Aura Launcher repository does NOT include any model files.** The Qwen VL model must be provided separately and converted for Snapdragon.

## Required Model Format

For local inference on Snapdragon 8 Elite (SM8850) with QNN delegate:

| Property | Requirement |
|----------|-------------|
| Format | TensorFlow Lite (.tflite) with FlatBuffers schema |
| Quantization | INT4 or INT8 (recommended: INT4 for 2B model) |
| Target | QNN HTP (Hexagon Tensor Processor) backend |
| Delegate | `com.google.ai.edge.litert.qnn.QnnDelegate` with `BackendType.HTP` |
| Architecture | Qwen2-VL-2B-Instruct (or compatible vision-language model) |

## What WILL NOT Work

| Model Type | Reason |
|------------|--------|
| MediaTek NeuroPilot compiled models (.neuropilot, .mtk) | Vendor-specific, MTK-only |
| MediaTek NeuronDelegate TFLite models | Requires `libneuron_delegate.so` (not present on Snapdragon) |
| NCC-TFLite compiled models | MediaTek-specific AOT compilation |
| PyTorch .pt/.pth files directly | Must convert to TFLite first |
| ONNX models directly | Must convert to TFLite first |

## Conversion Pipeline

### Option 1: Qwen2-VL → TFLite → QNN (Recommended)

```bash
# 1. Export from Hugging Face to ONNX
python -m transformers.onnx --model Qwen/Qwen2-VL-2B-Instruct --opset 17 onnx_model/

# 2. Convert ONNX to TFLite (with INT4 quantization)
# Using AI Edge Torch or ONNX-TF-TFLite pipeline
python convert_to_tflite.py \
  --input onnx_model/model.onnx \
  --output qwen2-vl-2b-int4.tflite \
  --quantize int4 \
  --target_arch arm64

# 3. Validate with LiteRT
python -m litert.validate qwen2-vl-2b-int4.tflite
```

### Option 2: Use Pre-quantized TFLite from Hugging Face

Check for community-provided QNN-ready models:
- `qwen2-vl-2b-int4-qnn.tflite` (if available)
- Must be compiled for QNN HTP backend

### Option 3: Qualcomm AI Hub

Upload model to [Qualcomm AI Hub](https://aihub.qualcomm.com/) for automated QNN compilation:
1. Upload PyTorch/ONNX/TFLite model
2. Target device: "Snapdragon 8 Elite (SM8850)" or "Hexagon NPU"
3. Download QNN-compiled model artifact

## Model Input/Output Specification

Qwen2-VL expects these inputs:

| Input | Shape | Type | Description |
|-------|-------|------|-------------|
| `input_ids` | [1, seq_len] | INT32 | Tokenized text prompt |
| `attention_mask` | [1, seq_len] | INT32 | Attention mask |
| `pixel_values` | [1, 3, 448, 448] | FLOAT32 | Preprocessed image (optional) |
| `position_ids` | [1, seq_len] | INT32 | Position embeddings |
| `image_grid_thw` | [1, 3] | INT32 | Image grid dimensions (if image) |

Outputs:
| Output | Shape | Type | Description |
|--------|-------|------|-------------|
| `logits` | [1, seq_len, vocab_size] | FLOAT32 | Next token logits |

## Placing the Model

Once converted, place the model file at:

```
app/src/main/assets/qwen2-vl-2b-int4.tflite
```

Or download at runtime to `context.filesDir` (preferred for updates).

## Verification Checklist

Before building, verify:

- [ ] Model is `.tflite` format (FlatBuffers)
- [ ] Model is INT4/INT8 quantized
- [ ] Model loads with `LiteRt.createInterpreter()` + QNN delegate
- [ ] Input/output tensor names match Qwen2-VL specification
- [ ] Model runs on device without `UNSUPPORTED_OP` errors

## Testing Conversion Locally (on device)

```bash
# Via adb shell
adb shell
cd /data/local/tmp
# Push your .tflite model
# Test with LiteRT benchmark tool
/path/to/litert_benchmark --model=qwen2-vl-2b-int4.tflite --delegate=qnn --backend=htp
```

## Blocker: No Model Provided

**The current repo has no model file.** You must:
1. Obtain Qwen2-VL-2B-Instruct (or compatible) weights
2. Convert to QNN-compatible TFLite (INT4)
3. Place in `app/src/main/assets/` or host for runtime download
4. Update `QwenVLInference.kt` with correct input/output tensor handling

Without a converted model, the app will fall back to remote Hermes (NIM) only.