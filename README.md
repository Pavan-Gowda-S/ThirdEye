<div align="center">

<img src="docs/assets/hero.svg" alt="Third Eye Pro Max: a second pair of eyes for blind and low-vision travellers" width="100%" />

<br/>

[![Android](https://img.shields.io/badge/Android-11%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](android/)
[![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](android/)
[![Offline](https://img.shields.io/badge/Perception-100%25%20Offline-0EA5E9?style=for-the-badge)](#-how-it-works)
[![Safety](https://img.shields.io/badge/Safety%20Gate-Deterministic-EF4444?style=for-the-badge)](#%EF%B8%8F-the-6-layer-safety-gate)
[![Tests](https://img.shields.io/badge/Unit%20Tests-193%20passing-22C55E?style=for-the-badge)](#-quick-start)

### *It watches the world, decides what matters most, and speaks through **3D spatial sound**, **graded vibration**, and **natural voice**, never the screen.*

[**Why**](#-why-it-exists) · [**Features**](#-what-it-does) · [**What's new**](#-whats-new) · [**Say this**](#%EF%B8%8F-things-you-can-say) · [**Architecture**](#-how-it-works) · [**Quick start**](#-quick-start)

</div>

---

<div align="center">

| 🔊 **3 audio channels** | 🫨 **Graded haptics** | 🧠 **Offline AI** | 🛡️ **6-layer safety gate** | 🎛️ **6 adaptive modes** |
|:---:|:---:|:---:|:---:|:---:|
| Direction · distance · identity | Primary feedback, not just an alarm | Camera, OCR, depth, and voice run on the phone | The AI never gives a green light to cross | Reconfigures itself to your context |

</div>

---

## 🌍 Why it exists

A white cane feels what touches the ground at your feet. It **cannot** warn you about a branch at head height, a car coming from the side, a step down before your foot slips, a shopkeeper handing you the wrong rupee note, or what a bus board says.

Camera-lens wearables such as **OrCam MyEye**, **Envision Glasses**, and **eSight Go** cost **₹1.6 lakh to ₹4.1 lakh+**. **Third Eye Pro Max** turns a standard Android phone into an offline, eyes-free assistant, at **₹0 extra hardware cost**.

<div align="center">

| The problem | Third Eye |
|:---:|:---:|
| ![Who needs Third Eye](docs/slides/Slide1_Who_Needs_ThirdEye.png) | ![Market research and competitors](docs/slides/Slide2_Market_Research_Competitors.png) |

</div>

---

## 🔄 How it works

Every camera frame flows through five stages, all on the phone. The core perception loop needs no network.

```mermaid
flowchart LR
    A["📷 1. INPUT<br/>CameraX · Mic<br/>IMU · Barometer"] --> B["🧠 2. ON-DEVICE AI<br/>YOLO · GPU depth<br/>OCR · Currency"]
    B --> C["🛡️ 3. SAFETY<br/>Drop-off & specular vetoes<br/>6-layer safety gate<br/>6 modes"]
    C --> D["🎯 4. PRIORITY<br/>Hazards > your goal<br/>> nearest obstacle"]
    D --> E["🎧 5. OUTPUT<br/>3D stereo pan · pulse rate<br/>graded haptics · voice"]
    style A fill:#0E7490,color:#fff,stroke:#22D3EE
    style B fill:#4338CA,color:#fff,stroke:#A5B4FC
    style C fill:#B91C1C,color:#fff,stroke:#FCA5A5
    style D fill:#B45309,color:#fff,stroke:#FCD34D
    style E fill:#047857,color:#fff,stroke:#6EE7B7
```

<div align="center">
  <img src="docs/slides/Slide5_Architecture_Pipeline.png" alt="End-to-end architecture" width="92%" />
</div>

---

## 🎯 What it does

<table>
<tr>
<td width="50%" valign="top">

### 👁️ Obstacle awareness
Names what is ahead (`person`, `chair`, `bottle`, `vehicle`), its direction, its distance, and whether it is approaching. Heard as **continuous 3D stereo sound**.
<sub>`TfliteInferenceEngine` · `CueEngine`</sub>

### 💵 Indian currency
Hold a note up to the camera and hear the denomination. Protects against shopkeeper short-changing.
<sub>`IndianCurrencyAnalyzer`</sub>

### 📖 Sign reading
Reads English, Hindi (Devanagari), and Kannada signs offline, with Hindi-English translation.
<sub>`MlKitPerception` · `OcrTranslator` · Tesseract Kannada</sub>

### 🪜 Drop-offs & stairs
Spots steps down before your foot reaches the edge. Tells step-ups apart from real drops.
<sub>`DropOffDetector` · `StairsDetector` · `HazardFusion`</sub>

</td>
<td width="50%" valign="top">

### 💸 Voice UPI payments *(new)*
Point at a shop's UPI QR, say **"pay 50 rupees"**, and the app opens your UPI app with the amount filled in. It warns you and cancels if the QR amount differs from what you said.
<sub>`UpiPaymentParser` · `UpiQrScanner`</sub>

### 🆘 Fall detection & SOS *(new)*
A fall is detected from the accelerometer. A 20-second countdown starts. **Any tap cancels it.** If you don't respond, the phone calls your emergency contact and texts your exact GPS location.
<sub>`FallDetector` · `FallSos`</sub>

### 🧭 Object finder & memory
**"Find my bottle"** gives directional audio. **"Where did I leave my bottle?"** recalls its position using dead-reckoning motion memory.
<sub>`GoalGrounding` · `ObjectMemory` · `DeadReckoner`</sub>

### 🖥️ Spectator dashboard
Live telemetry, event log, and camera frames on a laptop, over the same Wi-Fi. Runs as a foreground service, so it keeps working with the screen off.
<sub>`DashboardService` · `DashboardServer` (`:8085`)</sub>

</td>
</tr>
</table>

---

## 🆕 What's new

| | Feature | What it means for the user |
|:---:|---|---|
| 💸 | **Voice UPI payment** | Say **"pay 50 rupees"** with the shop's QR in view. The phone says who you're paying and how much, then opens your UPI app with the amount filled in. **You approve the payment inside your UPI app. The app never moves money itself.** |
| 🆘 | **Fall detection + SOS** | Alert at impact, a 20-second countdown, and any tap cancels. If you don't respond, the phone calls your emergency contact and sends an SMS with your coordinates, e.g. `https://maps.google.com/?q=12.971600,77.594600`. |
| 🌐 | **Dashboard over Wi-Fi** | No USB cable needed. The phone's notification shows the address, e.g. `http://192.168.x.x:8085/`. Works with the screen off. |
| 🔇 | **Voice-controlled fall detection** | Say **"fall detection on"** or **"off"**. |

<details>
<summary><b>🔀 Payment flow (sequence diagram)</b></summary>

```mermaid
sequenceDiagram
    participant U as User
    participant A as Third Eye
    participant Q as UPI QR code
    participant P as UPI app
    U->>A: "Pay 50 rupees"
    A->>Q: Scan with camera (offline ML Kit)
    Q-->>A: Payee and amount from upi://pay
    A->>A: Compare spoken amount with QR amount
    alt Amounts differ
        A-->>U: Warning, payment cancelled
    else Amounts match
        A-->>U: "Sending 50 rupees to payee, opening app"
        A->>P: Open with amount filled in
        U->>P: Approve the payment
        P-->>A: Result returned
        A-->>U: Spoken status
    end
```

</details>

<details>
<summary><b>🔀 Fall detection states (flowchart)</b></summary>

```mermaid
flowchart LR
    I["🚶 Normal motion"] --> F["🪂 Free fall<br/>0.1 to 0.8 s"]
    F --> M["💥 Impact spike"]
    M --> C["⏱️ 20 s countdown<br/>any tap = I am okay"]
    C -->|No response| S["📞 Call + SMS<br/>with GPS coordinates"]
    C -->|Tap or back| X["✅ Cancelled<br/>10 s cooldown"]
    style S fill:#B91C1C,color:#fff
    style X fill:#047857,color:#fff
```

</details>

> ⚠️ **Honest limits:** the fall detector is an aid, not a medical alert device. It can miss a fall or false-alarm. It is only as reliable as the phone's motion sensor and how the phone is carried. The SOS call and SMS use the phone's cellular network, which is the one exception to the offline design.

---

## 🗣️ Things you can say

| You say | What happens |
|---|---|
| `"Pay 50 rupees"` / `"Scan and pay"` | Scans a UPI QR and prepares payment |
| `"Last payment"` | Reads back your most recent UPI attempt |
| `"Read that sign"` / `"Read Kannada sign"` | Reads text in view, offline |
| `"Find my bottle"` | Directional audio toward the object |
| `"Where did I leave my bottle?"` | Recalls the last place it was seen |
| `"What's around?"` | Spoken scene summary |
| `"Call my emergency contact"` / `"Call mom"` | Dials a saved contact |
| `"Fall detection on"` / `"off"` | Turns fall detection on or off |
| 🔔 *Hold both volume keys for 2 s* | Panic alarm with a spoken battery and status report |
| `"Is it safe to cross?"` | Always answered by the deterministic safety gate, never by an AI guess |
| `"Dashboard address"` | Speaks the spectator-dashboard URL |

---

## 🛡️ The 6-layer safety gate

> A blind person asking **"Is it safe to cross?"** is the highest-stakes moment in the app. Language models are trained to be agreeable and can hallucinate *"yes, go ahead"* over a live hazard. **So the AI is never allowed to answer that question.**

| # | Layer | Role |
|:---:|---|---|
| 1 | 🌐 **Multilingual n-gram classifier** (`NgramSafetyGate`) | A 37 KB model trained on English, Hindi, and Kannada catches safety questions before any LLM runs |
| 2 | ⚡ **Fast rule backstop** (`SafetyGate`) | Catches obvious phrasing in microseconds |
| 3 | 🧠 **1.5 s hazard memory** (`mostSevere`) | A drop-off warning that flickered mid-question still counts |
| 4 | 🧾 **Deterministic sensor-grounded template** | *"I cannot decide whether it is safe to move. Rely on your white cane, traffic sounds, and your own judgement."* |
| 5 | 🚫 **Post-LLM output filter** (`looksLikeMovementGreenLight`) | Discards any green-light wording an LLM produces |
| 6 | 🧱 **System-prompt refusal** | The optional on-device LLM is told to refuse crossing advice |

---

## 🎛️ 6 adaptive modes

The app reconfigures camera rate, audio verbosity, and hazard checks for each `AppContext` mode. **Close-range collision haptics stay on in every mode.**

<div align="center">
  <img src="docs/slides/Slide7_App_Modes_Table.png" alt="The six adaptive modes" width="92%" />
</div>

---

## 🧱 Tech stack

<div align="center">

| 🧠 Perception & AI | 🎧 Audio, voice & safety |
|:---:|:---:|
| ![Tech stack part 1](docs/slides/Slide3_TechStack_Part1.png) | ![Tech stack part 2](docs/slides/Slide4_TechStack_Part2.png) |

</div>

<div align="center">

![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![CameraX](https://img.shields.io/badge/CameraX-4285F4?style=flat-square&logo=android&logoColor=white)
![TensorFlow Lite](https://img.shields.io/badge/TFLite-FF6F00?style=flat-square&logo=tensorflow&logoColor=white)
![ML Kit](https://img.shields.io/badge/ML%20Kit-4285F4?style=flat-square&logo=google&logoColor=white)
![MediaPipe](https://img.shields.io/badge/MediaPipe-0097A7?style=flat-square&logo=google&logoColor=white)
![NanoHTTPD](https://img.shields.io/badge/NanoHTTPD-222222?style=flat-square)

</div>

---

## 📐 Design rules (do not regress)

1. 📴 **Zero network dependency for perception.** Verified with Airplane Mode on. (SOS call/SMS are the one exception.)
2. 🎚️ **Three orthogonal audio channels.** Direction is stereo pan. Distance is pulse rate. Identity is timbre. No channel carries two dimensions.
3. 🫨 **Graded haptics as a primary channel**, not only an emergency backstop.
4. 🎯 **Honest confidence tiers** (`WHITE` / `BLUE` / `RED`). On `RED`, identity labels are withheld rather than guessed.
5. 🚨 **Collision haptic floor.** Pause, mute, context, or thermal throttling never disables close-range protection.
6. 🛑 **Safety gate supremacy.** No model ever gives a green light to walk or cross.

---

## 🚀 Quick start

**You need:** Android Studio (Koala 2024.1+) or Gradle 8.7, **JDK 17**, and an **Android 11+** phone with USB debugging on.

```powershell
cd secondsense\android

# Run all JVM unit tests (193 passing; no device needed)
gradle :app:testDebugUnitTest

# Build the debug APK
gradle :app:assembleDebug
```

> 💡 Prefer a UI? Open `secondsense/android` in Android Studio, let it sync, and press **Run ▶**.

> 📦 **Models:** the on-device models (`yolov11_det.tflite`, `depth_anything_v2.tflite`, and the Kannada OCR data) are committed under `android/app/src/main/assets/`. The optional Gemma-3-1B LLM (about 530 MB) is **not** included and is side-loaded if you enable it. If a model is missing, `EngineConfig` falls back to `MockInferenceEngine`, so the app never crashes.

### 🧩 Optional build flags

| Flag | Enables |
|---|---|
| `-PenableQnnNative=true` | Qualcomm Hexagon NPU bridge (`QnnInferenceEngine`) |
| `-PenableLlm=true` | MediaPipe on-device `Gemma-3-1B-IT` fallback |
| `-PenableSherpa=true` | `sherpa-onnx` offline keyword-spotting scaffold |

---

## 📂 Repository layout

```text
secondsense/
├── android/app/src/main/java/ai/secondsense/app/
│   ├── ar/            🏠 Room scan & occupancy routing
│   ├── audio/         🔈 Hazard sound detection, mel-spectrogram pipeline
│   ├── camera/        📷 CameraX FrameAnalyzer
│   ├── context/       🎛️ AppContext (6 modes), auto-detection
│   ├── dashboard/     🖥️ NanoHTTPD spectator dashboard + foreground service
│   ├── inference/     🧠 EngineConfig (QNN → TFLite → MOCK), decoding, vetoes
│   ├── memory/        🧭 DeadReckoner & ObjectMemory
│   ├── output/        🎧 Stereo audio, haptics, alarm beeper
│   ├── perception/    👁️ ML Kit, OCR, currency, UPI QR scanner, classroom scene
│   ├── sensors/       📡 IMU, barometer, pedometer, fall detector, SOS
│   ├── sonification/  🎶 Cue engine, tiering, degradation ladder
│   ├── ui/            🖐️ MainActivity (blind-first gestures), ClassicActivity
│   └── voice/         🗣️ IntentInterpreter, SafetyGate, UPI parser & history
├── docs/
│   ├── assets/        🎨 Hero banner
│   └── slides/        📊 Pitch and architecture slides
├── laptop/            🧊 3D room reconstruction & safety-gate trainer
└── scripts/           🔧 Device deployment & toolchain checks
```

---

<div align="center">

**Built for blind and low-vision independence.**
*Third Eye Pro Max: the second pair of eyes is already in your pocket.*

</div>
