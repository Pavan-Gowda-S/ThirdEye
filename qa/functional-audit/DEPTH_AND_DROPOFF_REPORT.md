# Depth Estimation & Drop-off Detection Report — ThirdEye (`ai.secondsense.app`)

**Files Inspected:** `DepthSampler.kt`, `DepthTemporalSmoother.kt`, `MetricDepthScaler.kt`, `DropOffDetector.kt`, `EdgeLattice.kt`, `GroundPlaneAnalyzer.kt`, `GroundFlowConsistency.kt`, `ShadowChromaticity.kt`, `HazardFusion.kt`, `TraversableCorridor.kt`

---

## 1. Depth Pipeline Findings
1. **Model & Shapes:** `depth_anything_v2.tflite` (`[1, 3, 518, 686] FLOAT32 -> [1, 518, 686] FLOAT32`).
2. **Fixture Dynamic Range (`vision_fixture_results.txt`):**
   - `bottle.jpeg`: `min=0.55, max=5.43, span=4.89` (`2,890 ms` PC)
   - `bottle1.jpeg`: `min=0.01, max=8.94, span=8.93` (`2,864 ms` PC)
   - `stairs.jpg`: `min=0.25, max=8.41, span=8.16` (`2,806 ms` PC)
   - `stairs1.jpeg`: `min=0.50, max=5.65, span=5.15` (`2,890 ms` PC)
   - `stairs2.jpeg`: `min=0.11, max=8.01, span=7.90` (`2,840 ms` PC)
3. **CRITICAL PERFORMANCE DEFECT ON `V2506` (`device_logcat.txt`):**
   - On `V2506` (`arm64-v8a`, CPU/XNNPACK), `depth_anything_v2` (`518x686` FP32) took **`22,689 ms` to `40,517 ms` per frame**!
   - **Impact:** Although async `ss-depth` prevents `YOLO` from freezing, the depth map is **22-40 seconds stale** during walking, and for the first 22+ seconds after launch `depthAvailable = false` (`DistanceCategory.UNKNOWN` -> `"at uncertain distance"`).
   - **Relative vs Metric Honesty:** `DepthSampler` normalizes per-frame percentiles (`0.02..0.98`) into `0..1` relative proximity and `DistanceCategory` (`PASS`). No fake metric distance is spoken.

---

## 2. Drop-Off & Specular-Trap Pipeline Verification
- **State Machine (`HazardFusion.kt`):** `SAFE`, `POSSIBLE_DROP`, `DROP_CONFIRMED`, `SCENE_NOT_TRAVERSABLE`, `SENSOR_BLOCKED`.
- **Unit Tests Passing:**
  - `CameraHealthMonitorTest` (8 tests): **PASS**
  - `SpecularCoplanarVetoTest` (2 tests): **PASS**
  - `SpecularShadowVetoTest` (2 tests): **PASS**
- **Live Device Observations (`V2506`):**
  - Observed `hazardState: "SAFE"`, `hazardState: "POSSIBLE_DROP"` (`hazardConfidence=0.7`), and `hazardState: "SENSOR_BLOCKED"` when phone lay flat on desk (**PASS** for state transitions).
  - **Not Field-Tested on Real Drop-offs:** Physical curb/stair walking validation is **NOT TESTED** (safety rule: never walk toward unprotected drop-offs without sighted supervision).

---

## 3. Recommended Corrections
1. **Fix Depth Latency (CRITICAL):** Replace `[1, 3, 518, 686]` FP32 depth with a smaller input export (e.g. `252x252` or `224x224`, ~10-15x faster) or enable GPU delegate (`tensorflow-lite-gpu`) so depth updates in `< 1s` instead of `40s`.
2. **Staleness Guard:** Attach a `depthTimestampMs` to `lastDepthFrame` and degrade `depthConfidence` if the cached depth map is older than `3,000 ms` while walking.
