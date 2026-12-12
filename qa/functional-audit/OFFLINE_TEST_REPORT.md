# Offline Operation Test Report — ThirdEye (`ai.secondsense.app`)

**Goal:** Distinguish capabilities that truly work 100% offline from those that fail or require one-time/live connectivity.

| Test ID | Feature | Offline Capability | Evidence / Finding | Status |
|---|---|---|---|---|
| **OFF-01** | Object Detection (`yolov11_det.tflite`) | **100% Offline** | Bundled in APK assets; verified running in `TfliteInferenceEngine` | **PASS** |
| **OFF-02** | Depth Estimation (`depth_anything_v2.tflite`) | **100% Offline** | Bundled in APK assets; runs on CPU/XNNPACK (slow: 22-40s/frame) | **PASS** (slow) |
| **OFF-03** | Priority Engine, Sonification, Haptics, Drop-off, SafetyGate | **100% Offline** | Pure Kotlin + on-device IMU/barometer | **PASS** |
| **OFF-04** | Latin & Devanagari OCR (`MlKitPerception`) | **100% Offline** | Bundled ML Kit models (`libmlkit_google_ocr_pipeline.so`) | **PASS** |
| **OFF-05** | Hindi<->English Translation (`OcrTranslator`) | **Offline after 1st Wi-Fi fetch** | `device_logcat.txt` confirms `hi->en model ready` & `en->hi model ready` cached on `V2506` | **PASS** (cached) |
| **OFF-06** | Kannada OCR (`StubKannadaOcrEngine`) | **Not functional offline** | Reports missing `kan.traineddata` / Tesseract | **FAIL** |
| **OFF-07** | Voice Recognition (`AndroidSpeechRecognizer`) | **Partial Offline** | `en-US` works offline on `V2506`; `en-IN` returned `ERROR_LANGUAGE_UNAVAILABLE (13)` | **PARTIAL** |
| **OFF-08** | Hazard Sound (`HazardSoundDetector`) | **Not functional** | `models/yamnet.tflite` missing from APK assets | **FAIL** |
| **OFF-09** | Spatial Memory (`SpatialMemoryStore`) | **100% Offline** | Persists to `filesDir/memory/spatial_memory.json` | **PASS** |
| **OFF-10** | Family Connect (`PhoneActions` / `FamilyConnectStore`) | **Cellular / Local** | Store & timers offline; `ACTION_CALL` / SMS require cellular signal | **PASS** (with caveat) |
