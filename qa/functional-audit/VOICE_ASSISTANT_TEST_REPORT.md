# Voice Assistant & Command Processing Report — ThirdEye (`ai.secondsense.app`)

**Files Inspected:** `AndroidSpeechRecognizer.kt`, `VoiceCommandCapture.kt`, `VoicePipeline.kt`, `VoiceRecognizers.kt`, `IntentInterpreter.kt`, `SceneQuestionAnswerer.kt`, `SpeechCoordinator.kt`, `LlmAssistant.kt`, `MainActivity.kt`

---

## 1. Pipeline Verification (`Mic -> STT -> Intent -> Execution -> TTS`)
| Test ID | Scenario / Input | Expected | Actual Output / Evidence | Status | Severity |
|---|---|---|---|---|---|
| **V-01** | `AndroidSpeechRecognizer` on `V2506` (`en-IN`) | Recognize Indian English offline | `onError 13` (`ERROR_LANGUAGE_UNAVAILABLE`) for `en-IN`; auto-falls back to `en-US` | **PARTIAL** | **High** |
| **V-02** | `"What's in front of me"` on `V2506` | `VoiceIntent.Describe` -> narrate scene | `heard="What's in front of me" -> Describe` -> spoken scene (`device_logcat.txt`) | **PASS** | Info |
| **V-03** | `"Find my laptop"` on `V2506` | `Find(target=laptop)` | `heard="Find my laptop" -> Find(target=laptop)` (`device_logcat.txt`) | **PASS** | Info |
| **V-04** | `"What's on my left"` / `"On my left"` | `SceneQuery(LEFT)` -> answer left objects | `heard="What's on my left" -> SceneQuery(LEFT)` (`device_logcat.txt`) | **PASS** | Info |
| **V-05** | Indian-accented `"How many chairs..."` | Count chairs via `SceneQuery(COUNT_OR_CHECK)` | `en-US` STT misheard `"chairs"` as `"chase"` / `"tx"`; `"chase"` alias added in `SceneQuestionAnswerer` | **PARTIAL** | **High** |
| **V-06** | `"What's the nearest obstacle"` | `SceneQuery(NEAREST)` | `en-US` STT misheard `"obstacle"` as `"StopSticker"`; fixed via `startsAny("what's the nearest")` | **PARTIAL** | Medium |
| **V-07** | `IntentInterpreter` 26-intent sweep | Deterministic routing | `IntentInterpreterTest` (11 tests), `Phase3VoiceTest` (4 tests), `Phase5MemoryTest`, `Phase6FamilyTest`: **0 failures** | **PASS** | Info |
| **V-08** | `SpeechCoordinator` ordering | Drop passive chatter during listening & 3s hold | `Phase3VoiceTest` passed; eliminates overlapping chatter | **PASS** | Medium |
| **V-09** | `SherpaKwsRecognizer` & `MediaPipeLlmAssistant` | Optional offline KWS & Gemma-3-1B | Disabled by default (`-PenableSherpa`, `-PenableLlm` not set) | **NOT TESTED** | Medium |
| **V-10** | Hindi & Kannada voice commands | Recognize HI/KN speech offline | `hi-IN` requires GMS Hindi offline pack; Kannada STT not wired | **FAIL / NOT TESTED** | **High** |

## 2. Recommended Corrections
1. **Prompt user or bundle offline ASR:** Because `V2506` lacks `en-IN` and `hi-IN` GMS offline packs (`err 13`), `en-US` mishears Indian English words (`chairs` -> `chase`). Prompting the user to download Google's `English (India)` / `Hindi (India)` offline speech packs—or building with `-PenableSherpa=true` / Whisper—solves this permanently.
2. **Add more phonetic STT tolerances** in `SceneQuestionAnswerer` until `en-IN` / Sherpa is active.
