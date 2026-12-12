# OCR Deep Test Report — ThirdEye (`ai.secondsense.app`)

**Priority:** HIGHEST
**Primary Files Inspected:** `MlKitPerception.kt`, `ReadingSession.kt`, `ReadingHelper.kt`, `OcrTranslator.kt`, `KannadaOcr.kt`, `FrameAnalyzer.kt`, `LanguagePrefs.kt`

---

## 1. Pipeline Architecture Audit
1. **Engine:** Google ML Kit bundled `com.google.mlkit:text-recognition:16.0.1` (Latin) + `com.google.mlkit:text-recognition-devanagari:16.0.1` (Hindi/Devanagari). Both run offline.
2. **Kannada OCR:** `StubKannadaOcrEngine` (`isReady() == false`). ML Kit does **not** bundle Kannada; Tesseract + `kan.traineddata` is not bundled.
3. **Image Acquisition & Rotation:** `FrameAnalyzer.toBitmapUpright()` rotates CameraX `ImageProxy` by `imageInfo.rotationDegrees`.
4. **Preprocessing Gaps (CRITICAL FINDINGS):**
   - **No contrast enhancement / CLAHE / binarization.**
   - **No blur or glare detection.**
   - **No perspective / skew / curved-surface correction.**
   - **Aggressive Center Cropping:** `offer()` drops any text block outside `cx in 0.22..0.78, cy in 0.12..0.88`; `readBlocksNow()` drops blocks outside `cx in 0.10..0.90, cy in 0.05..0.95`. Text near page margins or boundaries is silently lost.
   - **No Confidence Filtering:** ML Kit block/line/element confidence scores are not inspected or filtered; garbled low-confidence hallucinations are spoken verbatim.
5. **Ordering, Merging & TTS:**
   - `ReadingSession.orderBlocks()` sorts blocks top-to-bottom (`rowTolerance = 0.04f`) and left-to-right within rows (`Phase4OcrTest`: **PASS**).
   - **Limitation:** Does not handle multi-column layouts (e.g., two-column menus/newspapers merge across columns on the same `top` coordinate).
   - **Deduplication:** `offer()` only compares `text != lastText` with a `4,000 ms` cooldown; slight framing jitter causes re-reading of the same sign.
   - **Voice Output:** `SpeechCoordinator` (`USER_RESPONSE`) protects `readTextNow()` from being interrupted by background chatter; `NextParagraph` / `PreviousParagraph` / `SpeechRate` / `StopSpeaking` work via `ReadingSession`.

---

## 2. 30-Scenario OCR Test Matrix & Accuracy (CER / WER)

> **Honest Verification Note:** ML Kit `TextRecognizer` requires Android GMS/ML Kit native binaries (`libmlkit_google_ocr_pipeline.so`) on-device and cannot run inside JVM unit tests. Because no controlled 30-card physical test bench was presented to the live phone camera during this USB audit, individual scenario CER/WER metrics are marked `NOT TESTED` rather than fabricated.

| ID | Scenario | Expected Behaviour | Actual Status | Defect / Finding |
|---|---|---|---|---|
| OCR-01..04 | Large/small/bold/thin English printed text | Ordered English readback | **NOT TESTED** (on-device camera) | `ReadingSession.orderBlocks` verified in JVM (`Phase4OcrTest` **PASS**) |
| OCR-05 | Handwritten text | Recognize or report unsupported | **NOT TESTED** | ML Kit Latin has limited handwriting accuracy; no confidence threshold |
| OCR-06 | **Kannada text** | Recognize Kannada offline | **FAIL** | `StubKannadaOcrEngine` returns `null` (`"Kannada offline OCR model is not installed yet."`) |
| OCR-07 | Hindi (Devanagari) text | Recognize Devanagari offline | **NOT TESTED** (on-device camera) | `textClientDevanagari` bundled; `hi->en` & `en->hi` translation models verified ready on `V2506` |
| OCR-08 | Mixed-language text (EN + HI) | Merge both scripts | **FAIL (Design)** | `readBlocksNow` picks *only* whichever script has more total characters (`devaLen > latinLen`), dropping the other script |
| OCR-09..10 | Multi-line / Multi-paragraph | Top-to-bottom order + `next paragraph` | **PASS (Logic)** | `Phase4OcrTest` verified row/column sorting & `ReadingSession` nav; multi-column pages will merge |
| OCR-11..13 | Rotated / tilted / curved text | Deskew & read | **NOT TESTED** | No deskew/perspective correction implemented |
| OCR-14..21 | Distance, low contrast, dark/bright, shadows, glare, blur, partial occlusion | Warn if unreadable or enhance | **FAIL (Design)** | No blur, glare, or contrast check; low-confidence garbage is passed to TTS |
| OCR-22 | Text near image boundaries | Read full page | **FAIL (Design)** | `cx in 0.10..0.90, cy in 0.05..0.95` silently discards edge text |
| OCR-23..26 | Multi-region, empty, no-text, diagrams+text | Empty -> `"I don't see any text."` | **PASS (Empty path)** | `MainActivity.readTextNow` handles empty list cleanly |
| OCR-27..30 | Signboards, product/medicine labels, screens | Faithful domain formatting | **PASS (Formatter)** | `ReadingHelper.classifyAndFormat` verified on medicine/currency/bus strings (`Phase4OcrTest`) |

**CER / WER Summary:** `CER = N/A (not measured on physical 30-card set)`, `WER = N/A`.

---

## 3. Recommended Corrections
1. **Bundle Kannada Offline OCR:** Integrate Tesseract (`tesseract4android`) + `kan.traineddata` behind `KannadaOcrEngine` if Kannada reading is a hard requirement.
2. **Fix Mixed-Script Merging:** Merge Latin + Devanagari non-overlapping blocks by bounding-box position instead of discarding the shorter-length script.
3. **Add Confidence & Blur Gate:** Filter ML Kit elements/lines below a minimum confidence and run a fast Laplacian variance blur check before reading.
4. **Widen Crop in `readBlocksNow`:** Remove the `0.10..0.90` margin crop for explicit `"read this"` requests so page edges are not clipped.
