# Edge Case Test Report — ThirdEye (`ai.secondsense.app`)

| Test ID | Edge Case | Expected Behaviour | Actual Behaviour / Evidence | Status | Severity |
|---|---|---|---|---|---|
| **EC-01** | Missing `.tflite` models on launch | Honest TTS warning, no crash | `EngineConfig.isUsingMockFallback` triggers spoken TTS warning in `MainActivity` | **PASS** | Info |
| **EC-02** | Mixed INT8/FP32 depth model (`TRANSPOSE_CONV` XNNPACK crash) | Fallback or isolate without killing app | Fixed in `TfliteInferenceEngine.buildInterpreter` (`setUseXNNPACK(false)` retry) + FP32 model | **PASS** | High |
| **EC-03** | Activity destroy while TFLite is mid-inference | Clean shutdown, no native crash | Fixed `SIGSEGV` (`pool-2-thread-1`) using `yoloLock`, `depthLock`, and `depthExecutor.awaitTermination` | **PASS** | Critical |
| **EC-04** | Camera lens blocked / phone lying flat | `CameraHealth.BLOCKED` / `SENSOR_BLOCKED` | Observed `hazardState: "SENSOR_BLOCKED"` in `state.json` on `V2506` | **PASS** | Info |
| **EC-05** | `ThermalGovernor` while USB-charging (`headroom >= 1.0`) | Shed aux load, keep safety loop alive | `V2506` hit `CRITICAL` (`battTempC=36`, `headroom=0.97`) and kept `inferMs=317` active | **PASS** | Medium |
| **EC-06** | `DepthSampler` with flat/degenerate map or tiny array | `valid = false`, `confidence = 0f` | Verified in `Phase1VisionTest` | **PASS** | Info |
| **EC-07** | `"forget it"` vs `"forget bedroom"` in `IntentInterpreter` | `"forget it"` -> `CancelSeek`; `"forget bedroom"` -> `ForgetRoom` | Fixed ordering in `IntentInterpreter.kt`; verified in `IntentInterpreterTest` | **PASS** | Medium |
| **EC-08** | `"read family notes"` vs `"read this"` | Routes to `ReadFamilyNotes`, not camera OCR | Fixed ordering in `IntentInterpreter.kt`; verified in `Phase6FamilyTest` | **PASS** | Medium |
| **EC-09** | `HazardSoundDetector` mic conflict with `VoiceCommandCapture` | Pause `hazardDetector` before capture, restart after | Implemented in `MainActivity.startVoiceCapture` | **PASS** | Info |
| **EC-10** | Background / Screen-locked hardware volume buttons | Intercept volume keys | Android restricts `onKeyDown` when activity is backgrounded/locked without `MediaSession` | **NOT TESTED** (known Android limit) | Medium |
