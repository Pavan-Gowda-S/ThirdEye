# End-to-End Integration Test Report — ThirdEye (`ai.secondsense.app`)

| Workflow ID | End-to-End Flow | Verified On | Actual Result | Status |
|---|---|---|---|---|
| **INT-A** | Launch -> CameraX -> `yolo11n` + `ss-depth` -> `ObjectPriorityEngine` -> `CueEngine` + `HapticOutput` + `DashboardServer` | `V2506` + `live_state.json` + `device_logcat.txt` | `person` (`0.45`) detected, `inferMs=816ms`, `pulse book az=0.44 prox=0.49`, `state.json` live | **PASS** |
| **INT-B** | Launch -> Camera -> `readTextNow` -> `MlKitPerception.readBlocksNow` -> `ReadingSession` -> `ReadingHelper` -> TTS | Code + `Phase4OcrTest` | Ordered block sorting & domain formatting pass in JVM; live camera OCR not tested on 30 cards | **PARTIAL** |
| **INT-C** | Tap -> `SpeechCoordinator` -> `AndroidSpeechRecognizer` -> `IntentInterpreter` -> `SceneQuestionAnswerer` / `Describe` / `Find` -> TTS | `V2506` (`device_logcat.txt`) | `"What's in front of me"` -> `narrateScene`, `"Find my laptop"` -> `Find(laptop)`, `"What's on my left"` -> `SceneQuery(LEFT)` | **PASS** (with `en-US` fallback; accent mishearings remain) |
| **INT-D** | Drop-off / Camera Block -> `HazardFusion` -> `SafetyGate` / `HapticOutput` | `V2506` + Unit tests | `SAFE`, `POSSIBLE_DROP`, `SENSOR_BLOCKED` observed in `state.json`; physical stair drop-off not field-tested | **PARTIAL** |
| **INT-E** | Offline Mode -> Vision + Priority + SafetyGate + SpatialMemory | `V2506` + `Phase5MemoryTest` | Core vision/priority/memory/ML Kit OCR work 100% offline; `en-IN` STT & `yamnet.tflite` fail offline | **PARTIAL** |
| **INT-F** | Activity Contexts (`WALKING`, `STANDING`, `HOME`, `SITTING`, `TRANSIT`, `CONVERSATION`) | `ContextManagerTest` + `V2506` | `ContextAutoDetector` + `effective ctx=walking` verified in `device_logcat.txt` | **PASS** |
| **INT-G** | Emergency Panic (2s both volume keys) -> Earcon + Battery + Voice Call | Code inspection | Logic wired in `MainActivity.triggerPanic`; physical key press not triggered on `V2506` | **NOT TESTED** (physical device) |
