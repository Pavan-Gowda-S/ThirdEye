# Performance & Resource Audit Report — ThirdEye (`ai.secondsense.app`)

**Target Device:** `V2506` (Android 15, `arm64-v8a`, CPU/XNNPACK)
**Evidence:** `device_logcat.txt`, `live_state.json`, `dumpsys meminfo ai.secondsense.app`

---

## 1. Measured Benchmarks
| Metric | Before Optimization (`yolo11s` 640px + sync depth) | Current Build (`yolo11n` 320px + async `ss-depth`) | Status |
|---|---|---|---|
| **YOLO Warmup Time** | `8,299 ms` | **`2,063 ms`** | **PASS** |
| **Combined Loop Warmup** | `33,500 ms` | **`2,063 ms`** (depth runs async) | **PASS** |
| **YOLO + SceneAnalyzer Frame Latency** | `2,119 - 5,487 ms` | **`317 - 816 ms`** (`~1.2-3.1 FPS`) | **PASS** (CPU) |
| **Depth (`depth_anything_v2` 518x686 FP32)** | `22,689 - 40,517 ms` | **`22,689 - 40,517 ms`** (async, 2 threads) | **FAIL (Too slow)** |
| **Total Memory (`dumpsys meminfo`)** | — | `TOTAL PSS: 589,263 KB` (`~575 MB`), `Native Heap Alloc: 548 MB`, `Dalvik Heap: 14.9 MB` | **PARTIAL** (high native heap from FP32 depth + YOLO) |
| **Battery Temp & Thermal Tier** | `32-33 C` | `35-36 C`, `thermalHeadroom = 0.81-0.97` (`WARM`/`CRITICAL`) | **PASS** (stays responsive) |
| **Main Thread Blocking** | Depth blocked `analysisExecutor` | Zero main-thread TFLite inference; `FrameAnalyzer` uses `KEEP_ONLY_LATEST` | **PASS** |

---

## 2. Bottlenecks & Recommendations
1. **Depth Inference Latency (`22-40s` on CPU):** `depth_anything_v2_small.tflite` (`1x3x518x686` FP32) consumes ~22-40s per frame and ~548 MB native heap/swap. **Recommendation:** Export a `252x252` or `224x224` Depth-Anything-V2-Small model or enable the TFLite GPU delegate (`tensorflow-lite-gpu`).
2. **USB Charging Thermal False-Trigger:** Plugging in USB raises `thermalHeadroom` near `1.0`, triggering `ThermalGovernor` `CRITICAL` (`critical-idle`) at only `35-36 C` battery temp.
