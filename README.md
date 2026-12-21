<div align="center">

# AttendGate

### 100% Offline Biometric Face & Multi-Modal Attendance Terminal for Android

[![GitHub Repository](https://img.shields.io/badge/GitHub-tufaful%2FAttendGate-181717?style=for-the-badge&logo=github)](https://github.com/tufaful/AttendGate)
[![Latest Release](https://img.shields.io/github/v/release/tufaful/AttendGate?style=for-the-badge&color=10B981&label=Release)](https://github.com/tufaful/AttendGate/releases)
[![Android API 24+](https://img.shields.io/badge/Android-7.0%2B%20(API%2024%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/tufaful/AttendGate)
[![Kotlin 2.4](https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Offline First](https://img.shields.io/badge/Storage-100%25%20Offline%20Room-06B6D4?style=for-the-badge)](https://github.com/tufaful/AttendGate)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-F59E0B?style=for-the-badge)](https://github.com/tufaful/AttendGate/blob/main/LICENSE)

Turn any Android phone or tablet into a wall-mounted biometric timeclock—with **on-device FaceNet 512 recognition**, **anti-spoofing liveness**, **USB OTG fingerprint & Admin Assist fallbacks**, **full-screen dark-glow punch confirmation**, **encrypted backups**, and **ERP/ZKTeco payroll exports**.

*Zero cloud servers. Zero API keys. Zero recurring fees. Complete data ownership on-device.*

[Download Signed APK](https://github.com/tufaful/AttendGate/releases) · [Report a Bug](https://github.com/tufaful/AttendGate/issues) · [Request a Feature](https://github.com/tufaful/AttendGate/issues)

</div>

---

## At a Glance

| Pillar | What AttendGate Delivers |
| :--- | :--- |
| **On-Device Face AI** | Built-in `FaceNet 512` (`160×160 → 512-dim`) bundled permanently + multi-model `.tflite` library for importing and switching custom models. |
| **Multi-Modal Fallbacks** | USB OTG fingerprint reader, rate-limited employee credentials/security guards, and auditable Admin Assist corrections. |
| **Kiosk-Grade Confirmation** | Full-screen dark-glow confirmation overlays for Success & Duplicate punches; unobstructed compact HUD card for Failures. |
| **Smart Standby & Feedback** | Auto-sleep standby dashboard with motion/proximity wake, front ring-light fill boost, and bilingual **English & Bengali (বাংলা)** audio + haptics. |
| **Enterprise Controls** | Overnight & day shifts, immutable punch ledger, corrections queue, 4-role RBAC, Keystore AES encryption, and Android Lock Task Kiosk Mode. |
| **Payroll & Disaster Recovery** | 8 analytical reports, CSV/Excel/PDF, ZKTeco `1_attlog.dat`, ERP CSV feeds, and AES-GCM encrypted `.agmaster` full-terminal backups. |

---

## Terminal Experience

### Full-Screen Dark-Glow Post-Punch Confirmation
Designed to be read effortlessly from across a busy office lobby or factory floor:
- **Success Overlay (Full-Screen):** Edge-to-edge dark canvas with radial status glow (**Emerald** for Check-In / Break-In, **Amber** for Check-Out / Break-Out), glowing circular employee portrait, high-contrast `IN / OUT` pill, bold localized timestamp, verification method chip, Late/Early-Leave/OT/OUT-update/clock-drift notices, and a smooth auto-close countdown bar.
- **Duplicate Overlay (Full-Screen):** Warm **Amber** dark-glow overlay showing the employee portrait, department, exact duplicate policy reason (already checked IN/OUT or minimum OUT gap remaining), and retry wait duration.
- **Failure Feedback (Compact Bottom HUD):** Unknown face, liveness failure, inactive account, disabled/unmatched USB fingerprint, or model/device errors stay in a compact bottom card with clear dismiss hint so the live camera reticle remains completely unobstructed for immediate retry.
- **Adaptive & Zero-Flicker:** Automatically switches between a centered portrait layout on phones and a balanced 2-column kiosk layout on landscape tablets. Because the live camera stays mounted beneath the overlay, dismissals via auto-hide timer (`1–6s`), tap anywhere, or the next employee stepping into view happen instantaneously with zero camera rebind delay.

### Smart Standby, Low-Light Fill Boost & Bilingual Feedback
- **Power-Saving Standby Dashboard:** Automatically turns off the camera after an idle timeout (`5–30s` presets, `5–60s` range, default `10s`) and displays a high-contrast clock dashboard.
- **Hands-Free Wake:** Uses device motion and debounced proximity sensors (supporting both binary and analog ranges with sticky-near & flicker guards) to wake the camera as an employee approaches, or wakes immediately on screen tap.
- **Low-Light Ring Fill & Torch:** Toggling light boost activates a thick, soft warm-white ring-light border with automatic brightness boost for front-camera capture (both Terminal and Face Enrollment) or enables the rear LED torch.
- **Custom Backdrops:** Choose from 4 built-in themes (**Azure**, **Emerald**, **Slate**, **Amethyst**) or select a corporate wallpaper via the zero-permission Android Photo Picker.
- **Privacy-First Voice, Tone & Haptics:** Bilingual offline TTS (`0.8×–1.3×` speed) uses short status-only prompts (`"Thank you."` / `"ধন্যবাদ।"`, `"Duplicate punch."` / `"ডুপ্লিকেট পাঞ্চ।"`, `"Please try again."` / `"আবার চেষ্টা করুন।"`, spoken once per duplicate event), independent acoustic beep tones even when voice is muted, and distinct vibration patterns on failure and duplicate punches only.

---

## Biometric Pipeline & Multi-Model TFLite Library

AttendGate separates **face detection** (Google ML Kit) from **identity recognition** (TensorFlow Lite embeddings) inside a multi-stage verification pipeline:

```text
Live CameraX Frame
   │
   ├─▶ ML Kit Face Detection + Eye-Landmark Canonical Crop Alignment
   ├─▶ Adaptive Lighting Normalization (low-light & glare compensation)
   ├─▶ Image Quality Gate (distance, centering, head pose, sharpness, luma)
   ├─▶ Anti-Spoofing Liveness Check (natural blink & micro-motion)
   ├─▶ TensorFlow Lite Embedding Inference (L2-normalized cosine similarity)
   └─▶ Ambiguity Margin Filter + Attendance State Machine ──▶ Room Ledger
```

### Managing Recognition Models (`Admin → Settings → Face Recognition Model`)
1. **Permanent Default (`FaceNet 512`):** Bundled inside `assets/models/facenet_512.tflite` and marked **BUILT-IN**. It can never be deleted, ensuring face recognition works out of the box.
2. **Import Custom `.tflite` Models:** Add models (`100 KB – 150 MB`, input `[1, H, W, 3]`, output `[1, 64..2048]`) such as MobileFaceNet, ArcFace, or custom FaceNet weights. AttendGate validates `TFL3` headers, probes tensor shapes, computes SHA-256 fingerprints, and blocks duplicate imports.
3. **Safe Activation & Fallback:** Newly imported models stay inactive until you manually switch to them. If enrolled faces belong to a different model signature, AttendGate warns you with the exact count of affected employees before switching. Deleting an active custom model automatically reverts to **FaceNet 512**.
4. **Pixel Normalization:** Configure `[-1, 1]`, `[0, 1]`, or `FaceNet Whitening` under **Biometric & Liveness Policy**.

---

## Attendance Governance, Security & Exports

### Shifts, Punch Policies & Auditability
- **Flexible Shifts:** Day shifts and cross-midnight overnight shifts with configurable late grace, early-leave grace, overtime thresholds, and optional Break OUT/IN tracking.
- **Terminal Punch Modes:** Lock any terminal to `AUTO`, `IN_ONLY`, or `OUT_ONLY`, with First-In/Last-Out rules, minimum IN-to-OUT gap, and duplicate punch cooldowns.
- **Immutable Ledger & Corrections:** Every punch is stored with an idempotency key and never silently altered; admins submit and approve linked correction entries for full auditability.

### Role-Based Access Control (RBAC) & On-Device Security
| Role | Permissions |
| :--- | :--- |
| `SUPER_ADMIN` | Full system configuration, TFLite model library, admin accounts, encrypted backup/restore, shifts, employees, reports, and audit logs. |
| `HR_ADMIN` | Employee & biometric enrollment/revocation, shifts, correction approvals, fallback approvals, reports, and audit logs. |
| `SUPERVISOR` | Fallback punch approvals, correction requests, and report exports. |
| `AUDITOR` | Read-only analytical reports, exports, and audit log inspection. |

- **Hardware-Backed Protection:** Android Keystore AES encryption for face templates and rotating QR secrets, persistent brute-force PIN lockout across app restarts, bounded streaming imports/backups, `ClockIntegrityTracker` wall-clock drift detection, admin inactivity timeout, R8 release minification, and Android **Lock Task (Kiosk)** mode.

### Reports, ERP Integration & Encrypted Backups
- **8 Built-In Report Views:** Daily, Monthly, Employee, Department, Late, Absence, Overtime, and Attendance Exceptions.
- **Formatted & Machine-Readable Exports:**
  - **CSV** (UTF-8 BOM for Bengali Excel support + spreadsheet formula-injection sanitization), **Excel (`.xls`)**, and **PDF**.
  - **ZKTeco `1_attlog.dat`**, **ERP Raw CSV**, and **ERP Daily CSV** via Android Storage Access Framework or system share.
- **Encrypted Master Backup (`.agmaster`):** Password-protected (8+ chars, AES-GCM) full-terminal archive containing all Room tables, employee photos, terminal settings, and active custom `.tflite` model—supporting both **Merge** and **Replace All** restore modes, alongside lightweight SHA-256 verified JSON snapshots.

---

## Architecture & Tech Stack

```text
┌───────────────────────────────────────────────────────────────────────────┐
│                         Jetpack Compose UI (M3)                           │
│  TerminalScreen + FullScreenResultOverlays • AdminShell • FaceEnrollment  │
└─────────────────────────────────┬─────────────────────────────────────────┘
                                  │ StateFlow / UI Intents
                                  ▼
┌───────────────────────────────────────────────────────────────────────────┐
│                       ViewModels & Domain Engine                          │
│   TerminalViewModel • AdminViewModel • AttendanceStateMachine • Summary   │
└───────────────┬─────────────────────────────────────┬─────────────────────┘
                │                                     │
                ▼                                     ▼
┌───────────────────────────────────┐   ┌───────────────────────────────────┐
│    Biometric & Security Core      │   │   Offline Data, Reports & Audio   │
│  • ML Kit Face & Barcode          │   │  • AttendanceRepository           │
│  • TfliteFaceEmbeddingEngine      │   │  • Room SQLite (DAOs & Entities)  │
│  • Alignment / Lighting / Quality │   │  • DataStore (TerminalConfig)     │
│  • Liveness & Cosine Matcher      │   │  • ReportExportManager (CSV/XLS/  │
│  • UsbFingerprintDeviceManager    │   │    PDF / ZKTeco .dat / ERP CSV)   │
│  • Keystore AES & Rotating QR     │   │  • MasterBackupManager (.agmaster)│
└───────────────────────────────────┘   └───────────────────────────────────┘
```

- **Core Stack:** Kotlin `2.4` · AGP `9.1` · `compileSdk 36` · `targetSdk 36` · `minSdk 24` · Java 11 desugaring
- **UI & Media:** Jetpack Compose (Material 3) · Navigation Compose · Coil `2.7`
- **Vision & ML:** CameraX `1.5` · ML Kit Face Detection `16.1` · ML Kit Barcode `17.3` · ZXing `3.5` · LiteRT `1.4.0` (16 KB page-size aligned)
- **Data & Async:** Room `2.7` (KSP + exported schemas) · Jetpack DataStore `1.1` · Moshi `1.15` · Kotlin Coroutines & Flow
- **Hardening & Testing:** R8 release minification · JUnit 4 · `kotlinx-coroutines-test` · Robolectric `4.16`

```text
app/src/main/
├── assets/models/
│   └── facenet_512.tflite          # Permanent built-in FaceNet 512 model
└── java/com/example/
    ├── core/
    │   ├── audio/                  # Bilingual TTS, acoustic beep tones & failure/duplicate haptics
    │   ├── biometric/              # TFLite library, alignment, lighting, quality, liveness, matcher, USB FP
    │   ├── camera/                 # CameraX preview, live analyzer & ScreenFillLightOverlay ring light
    │   ├── common/                 # TimeProvider & wall-clock drift guard
    │   ├── database/               # Room database, entities, DAOs & enums
    │   ├── designsystem/           # Dark industrial M3 color tokens, theme & typography
    │   ├── localization/           # English & Bengali strings, digits & date/time formatters
    │   ├── security/               # Keystore AES crypto, PIN limiter, rotating QR & health checks
    │   └── settings/               # DataStore TerminalPreferencesStore
    ├── data/repository/            # Offline transactional AttendanceRepository
    ├── domain/usecase/attendance/  # AttendanceStateMachine & DailyAttendanceSummary
    └── feature/
        ├── terminal/               # TerminalScreen, full-screen dark-glow overlays, session & standby wake
        ├── enrollment/             # Guided multi-sample face enrollment
        ├── administration/         # Admin console, RBAC auth, model selector, staff/shift/settings tabs
        └── reports/                # Analytical reports, ERP/ZKTeco exporters & .agmaster backup engine
```

---

## Install, Build & Automated Releases

### Option 1: Download Pre-Built Signed APK
1. Open **[GitHub Releases](https://github.com/tufaful/AttendGate/releases)** and download the latest `AttendGate-vX.Y.Z-release.apk` (and optional `.sha256` checksum).
2. *(Optional)* Verify file integrity:
   ```bash
   sha256sum -c AttendGate-vX.Y.Z-release.apk.sha256
   ```
3. Install on any Android `7.0+` (`API 24+`) device. All future releases are signed with the same upload certificate for seamless in-place updates without losing local attendance data.

### Option 2: Build & Test Locally
**Prerequisites:** Android Studio supporting AGP 9.x and JDK 21 (or JDK 11+). No external API keys or backend services are required.

```bash
# Clone the repository
git clone https://github.com/tufaful/AttendGate.git
cd AttendGate

# Build Debug APK
./gradlew :app:assembleDebug

# Run release-vital lint checks
./gradlew :app:lintVitalRelease

# Run all JVM unit & Robolectric tests (no emulator required)
./gradlew :app:testDebugUnitTest
```

### Automated GitHub Actions CI & Signed Releases
The workflow in `.github/workflows/android-release.yml` handles continuous verification and one-click releases:
- **Every Push / PR to `main`:** Runs `:app:testDebugUnitTest`, `:app:lintVitalRelease`, builds `:app:assembleDebug`, verifies the debug signature via `apksigner` (`minSdk 24`), and uploads test reports and debug APK artifacts.
- **Production Release Tags (`vMAJOR.MINOR.PATCH`):** Publishing a GitHub Release with a semantic tag (e.g., `v1.0.2`) automatically resolves `versionName`/`versionCode`, decodes the production signing keystore from repository secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_PASSWORD`, alias `upload`), builds `:app:assembleRelease`, verifies the non-debug production signature via `apksigner`, generates a SHA-256 digest, and attaches `AttendGate-vX.Y.Z-release.apk` and `.sha256` to the GitHub Release.

### Test Coverage Highlights
`./gradlew :app:testDebugUnitTest` executes **9 test suites (59 passing tests)** covering `AttendanceStateMachineTest`, `BiometricAndSecurityTest` (including persistent PIN lockout and bounded streaming guards), `ContinuousFaceSessionTrackerTest`, `StandbyMotionWakeTest`, `MasterBackupTest`, `PunchModeAndErpExportTest`, `VoiceFeedbackTest`, `ExampleRobolectricTest`, and `ExampleUnitTest`.

---

## Contributing & License

- **Author & Maintainer:** **Tufaful Ambia** ([github.com/tufaful](https://github.com/tufaful))
- **Issues & Feature Requests:** [github.com/tufaful/AttendGate/issues](https://github.com/tufaful/AttendGate/issues)
- **Pull Requests:** Fork the repo, create a branch, verify `./gradlew :app:lintVitalRelease :app:testDebugUnitTest` passes, and open a PR at [github.com/tufaful/AttendGate/pulls](https://github.com/tufaful/AttendGate/pulls).
- **License:** Copyright &copy; 2026 **Tufaful Ambia**. Licensed under the **Apache License, Version 2.0**. See the [LICENSE](LICENSE) file for details.
