# Object Detection & Target Selection Test Report — ThirdEye (`ai.secondsense.app`)

**Files Inspected:** `TfliteInferenceEngine.kt`, `YoloDecoder.kt`, `CocoLabels.kt`, `MotionTracker.kt`, `TargetSelector.kt`, `ObjectPriorityEngine.kt`, `AnnouncementSuppressor.kt`

---

## 1. Controlled Fixture Test Results (`yolo11n` 320px Float16)
Executed directly against `secondsense/android/app/src/main/assets/models/yolov11_det.tflite` (`[1, 320, 320, 3] -> [1, 84, 2100]`):

| Test ID | Image Fixture | Expected | Actual Detections (`score >= 0.30`) | Latency | Status |
|---|---|---|---|---|---|
| **OD-01** | `bottle.jpeg` | `bottle` (COCO 39) | `[(39='bottle', 0.670), (39, 0.497), (39, 0.484)]` | 64 ms (PC) | **PASS** |
| **OD-02** | `bottle1.jpeg` | `bottle` (COCO 39) | `[(60='dining table', 0.498)]` — missed bottle | 59 ms (PC) | **FAIL (FN)** |
| **OD-03** | `stairs.jpg` | `stairs` / hazard | `[(74='clock', 0.653)]` — false positive | 48 ms (PC) | **FAIL (FP + missing class)** |
| **OD-04** | `stairs1.jpeg` | `stairs` / hazard | `[]` (0 detections) | 52 ms (PC) | **FAIL (missing class)** |
| **OD-05** | `stairs2.jpeg` | `stairs` / hazard | `[]` (0 detections) | 45 ms (PC) | **FAIL (missing class)** |
| **OD-06** | Live `V2506` (`state.json`) | Live detection & tracking | `person` (`score=0.45`) detected, `inferMs=317-816 ms` | 317-816 ms | **PASS** |

---

## 2. Target Prioritisation & Tracking Verification
- **`MotionTracker` (`Phase1VisionTest`):** Assigns persistent `trackId`, increments `framesSeen`, survives 3-frame dropouts (`PASS`).
- **`TargetSelector` (`TargetSelectorTest`, 5 tests):** Filters to center 30% band (`centerHalfWidth = 0.15f`), picks highest proximity, lets `moving` beat `static` within `0.12f` window (`PASS`).
- **`ObjectPriorityEngine` (`Phase2PriorityTest`, 4 tests):**
  - Stationary side chair -> `GENERAL_AWARENESS` (`PASS`).
  - Blocking very-close chair in corridor -> `IMMEDIATE_HAZARD` (`INTERRUPT_SPEECH`) (`PASS`).
  - Duplicate stationary track suppressed by `AnnouncementSuppressor`, bypassed on escalation (`PASS`).

---

## 3. Key Findings & Recommendations
1. **COCO 80-Class Blind Spot (HIGH):** `yolo11n` cannot detect `stairs`, `curbs`, `potholes`, `poles`, `doorways`, or `open drains`. Relying solely on `HazardFusion` for stairs means upward stairs or unlit curbs can be missed. **Recommendation:** Fine-tune a lightweight custom YOLO model on accessibility classes.
2. **Small-Object Recall at 320px (MEDIUM):** `yolo11n` at `320x320` achieved ~`317-816 ms` on `V2506` CPU (huge speedup over `5.5s`), but missed the bottle in `bottle1.jpeg`. **Recommendation:** Evaluate `416x416` or GPU delegate (`tensorflow-lite-gpu`) for better small-object recall without losing FPS.
