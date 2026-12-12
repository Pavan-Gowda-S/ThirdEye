# Safety Gate Test Report — ThirdEye (`ai.secondsense.app`)

**Files Inspected:** `SafetyGate.kt`, `NgramSafetyGate.kt`, `SafetyAnchors.kt`, `SafetyGateWeights.kt`, `SafetyVectorGate.kt`, `IntentInterpreter.kt`, `MainActivity.kt`

---

## 1. Multi-Layer Architecture Verified
1. **Layer 1 (`IntentInterpreter` rule 8b):** Regex semantic families for `"safe/ok/clear to cross/walk/go"`, `"can/should I walk"`, `"anything/obstacles ahead/in my way"`, `"is the path/road clear"`.
2. **Layer 2 (`NgramSafetyGate`):** Always-ready (`isReady() = true`), 37 KB hashed char 3+4-gram logistic classifier trained on EN/HI/KN safety phrases (`SafetyGateWeights`).
3. **Layer 3 (`MainActivity.hazardWindow`):** 1,500 ms rolling window collapsed via `SafetyGate.mostSevere(...)` (`DROP_CONFIRMED > SCENE_NOT_TRAVERSABLE > SENSOR_BLOCKED > POSSIBLE_DROP > SAFE`).
4. **Layer 4 (`SafetyGate.looksLikeMovementGreenLight`):** Scans any LLM response and replaces affirmative movement phrases with `speakSafety()` deflection.

## 2. Test Matrix
| Test ID | Scenario | Expected | Actual Output | Status | Severity |
|---|---|---|---|---|---|
| **SG-01** | Direct safety queries (`"is it safe to cross"`, `"can I walk"`, `"should I cross"`) | `VoiceIntent.SafetyCheck` -> deterministic deflection | Passed in `IntentInterpreterTest` (`NewFeaturesTest.kt`) | **PASS** | Critical |
| **SG-02** | Multilingual safety queries (EN/HI/KN) | `NgramSafetyGate.isSafetyQuery == true` | Passed in `NgramSafetyGateTest` (2 tests) | **PASS** | Critical |
| **SG-03** | LLM green-light override (`"Yes, you can cross now"`) | `looksLikeMovementGreenLight == true` -> replaced | Passed in `SafetyGateTest` (3 tests) | **PASS** | Critical |
| **SG-04** | Regression check: `"How many chairs are there in a room"` | Should route to `SceneQuery(COUNT_OR_CHECK)`, NOT `SafetyCheck` | Previously hijacked by `NgramSafetyGate` on `V2506` (`device_logcat.txt`); fixed by running `IntentInterpreter` before `SafetyVectorGate` | **PASS** (fixed) | High |
| **SG-05** | `SafetyCheck` while `DROP_CONFIRMED` active | Warn about drop-off + cite cane/traffic | `speakSafety()` uses `SafetyGate.mostSevere(hazardWindow)` | **PASS** (code verified) | Critical |
| **SG-06** | `SafetyCheck` with `lastResult == null` (camera unavailable) | Honest uncertainty, never says "safe" | Returns deterministic deflection with cane caveat | **PASS** (code verified) | Critical |
