# Complete Function Inventory — ThirdEye (`ai.secondsense.app`)

**Audit Date:** 2026-12-09
**Source Root:** `secondsense/android/app/src/main/`
**Installed Package Verified:** `ai.secondsense.app` (`versionCode=1`, `versionName=0.2-tflite-testpath`, `minSdk=30`, `targetSdk=34`) on `V2506` (Android 15, `arm64-v8a`).

---

## 1. UI & Lifecycle Layer (`ui/`)
| # | Class / Function | Source File | Purpose | Input | Output | Dependencies | Status |
|---|---|---|---|---|---|---|---|
| 1 | `MainActivity.onCreate` | `ui/MainActivity.kt` | Initialize engine, audio, haptics, TTS, sensors, gestures, dashboard, CameraX | `Bundle?` | Running foreground activity | CameraX, TFLite, ML Kit, Audio, Sensors | **PASS** |
| 2 | `MainActivity.tapToTalk` | `ui/MainActivity.kt` | Stop passive TTS, play ready tone/buzz, start voice capture after 200ms | Touch tap | Mic capture session | `AudioOutput`, `HapticOutput`, `SpeechCoordinator` | **PASS** |
| 3 | `MainActivity.startVoiceCapture` | `ui/MainActivity.kt` | Pause `HazardSoundDetector`, capture speech, route via `IntentInterpreter` & `SafetyVectorGate` | Mic audio | `VoiceIntent` execution | `VoiceCommandCapture`, `IntentInterpreter`, `SafetyVectorGate` | **PARTIAL** |
| 4 | `MainActivity.handleVoiceIntent` | `ui/MainActivity.kt` | Dispatch 26 `VoiceIntent` variants to app subsystems | `VoiceIntent`, `recognizerReady` | Spoken/action output | `PhoneActions`, `MlKitPerception`, `SpatialMemoryStore`, `FamilyConnectStore` | **PARTIAL** |
| 5 | `MainActivity.maybeWalkingChatter` | `ui/MainActivity.kt` | Rate-limited hazard speech, `ObjectPriorityEngine` alerts, directional haptics | `FrameResult`, `CueTarget?`, `HazardState?` | TTS + `HapticOutput` | `ObjectPriorityEngine`, `AnnouncementSuppressor`, `SpeechCoordinator` | **PASS** |
| 6 | `MainActivity.narrateScene` | `ui/MainActivity.kt` | Offline prioritized scene description on top-1/3 or double tap | `lastResult`, `lastAssessment` | Spoken scene summary | `SceneNarrator`, `OcrTranslator` | **PASS** |
| 7 | `MainActivity.onKeyDown` / `onKeyUp` | `ui/MainActivity.kt` | Vol-Up repeat, Vol-Down cue volume, 2s both-hold Panic | `KeyEvent` | Repeat / volume / panic | `Earcons`, `HapticOutput` | **NOT TESTED** (physical key press) |
| 8 | `DebugActivity`, `ClassicActivity` | `ui/DebugActivity.kt`, `ui/ClassicActivity.kt` | Isolated bring-up and pre-AI baseline activities | Intent launch | Debug / Classic UI | `InferenceEngine` | **NOT TESTED** |

## 2. Camera & Perception Layer (`camera/`, `inference/`, `inference/decode/`, `perception/`)
| # | Class / Function | Source File | Purpose | Input | Output | Dependencies | Status |
|---|---|---|---|---|---|---|---|
| 9 | `FrameAnalyzer.analyze` | `camera/FrameAnalyzer.kt` | Drop stale frames, rotate upright, invoke `engine.infer` and `frameSink` | `ImageProxy` | `FrameResult` callback | CameraX, `InferenceEngine` | **PASS** |
| 10 | `EngineConfig.create` | `inference/EngineConfig.kt` | Select `QNN` -> `TFLITE` -> `MOCK` with `lastFallbackReason` | `Context` | `InferenceEngine` | `TfliteInferenceEngine`, `MockInferenceEngine` | **PASS** |
| 11 | `TfliteInferenceEngine.initialize` | `inference/TfliteInferenceEngine.kt` | Load YOLO & Depth `.tflite`, allocate buffers, warm up YOLO | Asset paths | `ready = true` | TFLite `2.16.1` | **PASS** |
| 12 | `TfliteInferenceEngine.infer` | `inference/TfliteInferenceEngine.kt` | Run YOLO sync + Depth async (`ss-depth`) + `SceneAnalyzer` | Upright `Bitmap`, `centerCrop` | `FrameResult` | `Preprocess`, `YoloDecoder`, `DepthSampler`, `SceneAnalyzer` | **PASS** |
| 13 | `Preprocess.letterboxRect` | `inference/decode/Preprocess.kt` | Aspect-preserving resize/pad, NHWC/NCHW + optional ImageNet norm | `Bitmap`, target W/H | `Letterbox` + `ByteBuffer` | Android `Canvas` | **PASS** |
| 14 | `YoloDecoder.decode` | `inference/decode/YoloDecoder.kt` | Sniff `[1,N,4]+[1,N]+[1,N]` or `[1,84,N]` and run class NMS | `List<RawTensor>`, `Letterbox` | `List<RawDet>` | Pure Kotlin | **PASS** |
| 15 | `DepthSampler.parse` / `proximityFor` / `confidenceOf` | `inference/decode/DepthSampler.kt` | Robust percentile norm, median box proximity, dynamic range confidence | `RawTensor`, `BBox` | `Frame`, `Float` | Pure Kotlin | **PASS** |
| 16 | `MotionTracker.annotate` | `inference/decode/MotionTracker.kt` | Persistent multi-frame `trackId`, `framesSeen`, ego-compensated `moving` & `approaching` | `List<Detection>`, `egoMotion` | Annotated `List<Detection>` | Pure Kotlin | **PASS** |
| 17 | `SceneAnalyzer.analyze` | `inference/decode/SceneAnalyzer.kt` | Optical flow, `CameraHealthMonitor`, `EdgeLattice`, `GroundPlaneAnalyzer`, Specular vetoes, `HazardStateMachine` | `Bitmap`, `DepthSampler.Frame`, `detections` | `SceneAnalyzer.Result` | `ImuTracker`, `OpticalFlow` | **PARTIAL** |
| 18 | `MlKitPerception.offer` / `readBlocksNow` | `perception/MlKitPerception.kt` | Bundled Latin + Devanagari OCR + Face Detection | `Bitmap` | Ordered paragraphs / face cue | ML Kit `16.0.1` / `16.1.7` | **PARTIAL** |
| 19 | `ReadingSession.orderBlocks` | `perception/ReadingSession.kt` | Sort OCR blocks top-to-bottom, left-to-right; paragraph nav | `List<OcrBlock>` | Ordered `List<String>` | Pure Kotlin | **PASS** |
| 20 | `ReadingHelper.classifyAndFormat` | `perception/ReadingHelper.kt` | Tag medicine labels, currency text, signboards, Kannada script | `String` | `FormattedReading` | Pure Kotlin | **PASS** |
| 21 | `StubKannadaOcrEngine` | `perception/KannadaOcr.kt` | Honest seam for offline Kannada OCR | `Bitmap` | `null` + status message | None (stub) | **FAIL** (model not bundled) |
| 22 | `OcrTranslator.localize` | `perception/OcrTranslator.kt` | On-device Hindi<->English translation via ML Kit | `String`, flags | Translated string | `mlkit:translate:17.0.3` | **PASS** (models ready on device) |

## 3. Priority, Sonification, Audio & Haptics (`priority/`, `sonification/`, `output/`, `audio/`)
| # | Class / Function | Source File | Purpose | Input | Output | Dependencies | Status |
|---|---|---|---|---|---|---|---|
| 23 | `ObjectPriorityEngine.assess` | `priority/ObjectPriorityEngine.kt` | Dynamic P1-P4 ranking + deterministic scene relationships | `FrameResult`, `AppContext`, IMU | `PriorityAssessment` | `WalkingCorridorAnalyzer` | **PASS** |
| 24 | `AnnouncementSuppressor.selectForSpeech` | `priority/AnnouncementSuppressor.kt` | Per-`trackId` cooldowns with priority/distance escalation bypass | `PriorityAssessment`, `nowMs` | `PrioritizedObject?` | Pure Kotlin | **PASS** |
| 25 | `TargetSelector.selectWithTier` | `sonification/TargetSelector.kt` | Single centered target selection + `WHITE`/`BLUE`/`RED` tier | `FrameResult`, `TierClassifier` | `CueTarget?` | Pure Kotlin | **PASS** |
| 26 | `CueEngine.start` / `update` | `sonification/CueEngine.kt` | 3-channel stereo audio pan + pulse rate + timbre + `proximityPulse` | `CueTarget?` | Audio + Haptic | `AudioOutput`, `HapticOutput` | **PASS** |
| 27 | `HapticOutput.precautionaryDirectional` | `output/HapticOutput.kt` | 1-pulse Front, 2-pulse Left, 3-pulse Right distance-scaled vibration | `Direction`, `DistanceCategory` | `VibrationEffect` | Android `Vibrator` | **PARTIAL** (unit-tested; physical feel pending user confirmation) |
| 28 | `HazardSoundDetector` | `audio/HazardSoundDetector.kt` | Continuous horn/siren/speech detection via YAMNet | Mic PCM | `Hazard` / `ducked` | `models/yamnet.tflite` | **FAIL** (`yamnet.tflite` missing) |

## 4. Voice, Safety Gate, Memory, AR, Family & Infra (`voice/`, `memory/`, `ar/`, `family/`, `perf/`, `dashboard/`)
| # | Class / Function | Source File | Purpose | Input | Output | Dependencies | Status |
|---|---|---|---|---|---|---|---|
| 29 | `AndroidSpeechRecognizer.transcribeWithStatus` | `voice/AndroidSpeechRecognizer.kt` | On-device STT with `en-IN`->`en-US` fallback & partial recovery | `languageTag` | `RecognitionOutcome` | GMS `SpeechRecognizer` | **PARTIAL** |
| 30 | `IntentInterpreter.interpret` | `voice/IntentInterpreter.kt` | Deterministic 26-intent rule grammar | Transcript, `AppContext` | `VoiceIntent` | `TargetNoun` | **PASS** |
| 31 | `SceneQuestionAnswerer.answer` | `voice/SceneQuestionAnswerer.kt` | Direct answers for left/right/moving/nearest/path/count queries | `SceneQueryType`, `FrameResult` | Spoken answer | `PriorityAssessment` | **PASS** |
| 32 | `SpeechCoordinator.decide` | `voice/SpeechCoordinator.kt` | Priority ordering (`CRITICAL > USER > NAV > AUX`) | `SpeechPriority`, `isTtsSpeaking` | `FLUSH / QUEUE / DROP` | Pure Kotlin | **PASS** |
| 33 | `SafetyGate` + `NgramSafetyGate` | `voice/SafetyGate.kt`, `NgramSafetyGate.kt` | Block unsafe movement assurances deterministically | Transcript, `hazardWindow` | Safety deflection | Pure Kotlin | **PASS** |
| 34 | `SpatialMemoryStore` + `ObjectMemory` | `memory/SpatialMemoryStore.kt`, `ObjectMemory.kt` | RAM dead-reckoning + disk persistence for rooms/items | `SettledSighting`, room cmds | Recall with age caveat | `filesDir/memory/` | **PASS** |
| 35 | `OccupancyRouter.planRoute` | `ar/OccupancyRouter.kt` | A* pathfinding over `OccupancyGrid` | Grid, start, goal | `RoutePlan` | `OccupancyGrid` | **PASS** (unit-tested; not wired to live AR UI) |
| 36 | `FamilyConnectStore` + `PhoneActions` | `family/FamilyConnectStore.kt`, `voice/PhoneActions.kt` | Trusted contacts, Safe Arrival, family notes, `ACTION_CALL`, SMS draft | Contact / trip / note | Call / SMS intent | `ContactsContract` | **PARTIAL** (unit-tested; `CALL_PHONE`/`READ_CONTACTS` not granted yet) |
| 37 | `ThermalGovernor` + `ContextManager` + `DashboardServer` | `perf/`, `context/`, `dashboard/` | Thermal shedding, 6-mode profiles, NanoHTTPD `:8085` telemetry | SoC sensors, step cadence | `PerfPolicy`, JSON | `PowerManager`, `SensorManager` | **PASS** |
