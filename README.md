# AttendGate — Offline Biometric Face & Multi-Modal Attendance Terminal

[![Repository](https://img.shields.io/badge/GitHub-tufaful%2FAttendGate-181717?logo=github)](https://github.com/tufaful/AttendGate)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024%2B)-3DDC84?logo=android&logoColor=white)](https://github.com/tufaful/AttendGate)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](https://github.com/tufaful/AttendGate)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](https://github.com/tufaful/AttendGate/blob/main/LICENSE)

AttendGate transforms any Android tablet or phone into a secure, **100% offline-first biometric attendance terminal**. Built with Kotlin, Jetpack Compose (Material 3), CameraX, Google ML Kit, TensorFlow Lite, and Room SQLite, it operates reliably in offices, factories, schools, and remote sites with zero cloud dependencies, zero API keys, and full data ownership on-device.

**Official Repository:** [https://github.com/tufaful/AttendGate](https://github.com/tufaful/AttendGate)

---

## Key Capabilities

### 1. On-Device Face Recognition & Multi-Modal Verification
- **Bundled FaceNet 512 Engine + Multi-Model TFLite Library:** Ships ready to use with a permanent, non-removable `facenet_512.tflite` model (`160×160 → 512-dim`) bundled in APK assets, alongside a multi-model selector for importing and switching custom `.tflite` models.
- **Full On-Device Face Pipeline:** Combines Google ML Kit face detection, canonical eye-landmark crop alignment, adaptive lighting normalization (for dim indoor rooms or bright glare), image quality checks (distance, centering, pose, sharpness, luma), anti-spoofing liveness detection (blink & natural micro-motion), L2-normalized cosine similarity matching, ambiguity margin rejection, and duplicate-face enrollment detection.
- **USB OTG Fingerprint Scanner Support:** Connects directly to USB fingerprint hardware for employee template enrollment and fallback verification.
- **Rotating HMAC-SHA256 QR Badges:** Generates time-limited rotating QR credentials (60-second window) scanned via ML Kit Barcode Scanning so static screenshots expire automatically.
- **Employee PIN & Admin-Assisted Fallbacks:** Rate-limited employee PIN verification with exponential lockout and auditable Admin-Approved punch entry.

### 2. Standby Dashboard, Motion Wake & Visual Customization
- **Battery & Camera-Efficient Standby:** Closes the camera automatically after a configurable idle timeout (5–60 seconds, default 10 seconds) and displays a clean standby clock dashboard.
- **Sensor Auto-Wake:** Uses device motion and proximity sensors to wake the camera immediately when an employee approaches, or wakes on tap.
- **Standby Wallpaper & Backdrop Customization:** Includes built-in corporate abstract gradient themes (**Azure**, **Emerald**, **Slate**, **Amethyst**) plus custom gallery wallpaper selection via the zero-permission Android Photo Picker.

### 3. Voice & Audio Feedback
- Bilingual **English** and **Bengali (বাংলা)** Text-to-Speech (TTS) announcements for check-in, check-out, duplicate punches, and errors.
- Configurable speech rate (`0.8×–1.3×`) and tone fallback when device TTS voices are unavailable.

### 4. Shift Scheduling, Punch Policies & Attendance Workflows
- **Flexible Shifts:** Supports day shifts and cross-midnight overnight shifts, late arrival grace periods, early-leave grace thresholds, overtime thresholds, and optional Break OUT/IN tracking.
- **Terminal Punch Modes:** Configure each device as `AUTO`, `IN_ONLY`, or `OUT_ONLY`, with configurable minimum IN-to-OUT gap, First-In/Last-Out rules, and duplicate punch cooldown windows.
- **Immutable Ledger & Corrections Queue:** Punch events are persisted with idempotency keys and never silently overwritten; administrators submit and review attendance correction requests that append linked, auditable adjustments.
- **Employee Attendance History:** Drill down into any employee profile to inspect complete chronological IN/OUT logs, verification methods, and shift status flags.

### 5. Role-Based Access Control (RBAC), Security & Kiosk Mode
- **Four Least-Privilege Admin Roles:**
  | Role | Capabilities |
  | :--- | :--- |
  | `SUPER_ADMIN` | Full terminal configuration, TFLite model management, admin accounts, encrypted backup/restore, shifts, employees, reports, and audit logs. |
  | `HR_ADMIN` | Employee & biometric enrollment/revocation, shifts, correction requests/approvals, fallback approvals, reports, and audit log viewing. |
  | `SUPERVISOR` | Fallback punch approvals, correction requests, and report exports. |
  | `AUDITOR` | Read-only report exports and audit log review. |
- **On-Device Security:** Android Keystore-backed AES encryption for biometric templates and QR secrets, SHA-256 integrity checks, wall-clock drift detection (`ClockIntegrityTracker`), session inactivity timeouts, and Android **Lock Task (Kiosk)** mode.
- **Full Localization:** Complete English and Bengali (`বাংলা`) UI, digits, dates, reports, and voice prompts.

---

## Operator Guides

### A. TFLite Model Selector & Library (`Admin → Settings → Face Recognition Model`)

AttendGate separates face *detection* (ML Kit) from face *recognition* (TensorFlow Lite embeddings) and manages models through an on-device library:

1. **Permanent Built-In Default (`FaceNet 512`):**
   - `facenet_512.tflite` is bundled permanently inside the app (`assets/models/facenet_512.tflite`) and locked with a **BUILT-IN** badge.
   - It can never be deleted or removed, guaranteeing face recognition remains operational out of the box.
2. **Adding Additional Custom `.tflite` Models:**
   - Tap **Add Custom .tflite Model** and choose a valid `.tflite` file (`100 KB – 150 MB`) with input shape `[1, H, W, 3]` and output embedding shape `[1, 64..2048]` (e.g., MobileFaceNet, ArcFace, or custom FaceNet weights).
   - AttendGate verifies FlatBuffer magic bytes (`TFL3`), probes input/output tensor signatures, computes a SHA-256 fingerprint, and rejects duplicate files already in the library.
   - Newly added models appear in the selector list **without** immediately disrupting the active model.
3. **Switching Models Safely:**
   - Tap any inactive model card in the selector to activate it.
   - Because face embeddings are tied to each model's `SHA-256` signature, if enrolled employees exist under a different model, AttendGate displays a **Confirm Model Switch** warning showing the exact number of affected employees before switching.
   - Switching back to the original model immediately restores compatibility with its enrolled templates.
4. **Removing Custom Models:**
   - Only custom imported models show a delete button. Deleting a currently active custom model automatically falls back to the built-in **FaceNet 512** model.
5. **Input Normalization:**
   - Match your chosen model's expected pixel scaling in **Biometric & Liveness Policy** (`[-1, 1]`, `[0, 1]`, or `FaceNet Whitening`).

---

### B. Encrypted Master Backup & Restore (`Admin → Settings → Backup & Restore`)

AttendGate supports two offline backup formats:

1. **Encrypted Master Backup (`.agmaster`):**
   - Seals all Room database tables (employees, encrypted face templates, USB fingerprint hashes, shifts, punch events, corrections, admin users, audit logs), employee profile photos, terminal configuration, and the active custom `.tflite` model (when a custom model is active) into a single password-protected file (minimum 8-character password, AES-GCM encrypted with integrity verification).
   - Save directly to device/USB storage via Android's Storage Access Framework (`CreateDocument`) or export via the system share sheet.
   - **Restore Modes:**
     - **Merge:** Safely merges records into an existing terminal without wiping unrelated local data (optionally applying settings and custom model).
     - **Replace All:** Performs a full clean device migration or disaster recovery, restoring all records, photos, settings, and active model.
2. **Portable JSON Backup:**
   - Exports a SHA-256 verified JSON snapshot of shifts, employees, and punch events for lightweight archiving or auditing.

---

### C. Reports & ERP / Payroll Exports (`Admin → Reports`)

1. **Analytical Report Views:** Filter by date range and employee across 8 built-in views: **Daily**, **Monthly**, **Employee**, **Department**, **Late**, **Absence**, **Overtime**, and **Attendance Exceptions**.
2. **Document Exports:** Export and share formatted **CSV** (UTF-8 with BOM for Excel Bengali compatibility and spreadsheet formula-injection sanitization), **Excel (`.xls`)**, and **PDF** summaries.
3. **Machine-Readable ERP & Timeclock Exports:** Save directly to storage or share in three payroll/ERP formats:
   - **ZKTeco `1_attlog.dat`** — Standard tab-delimited biometric machine log format.
   - **ERP Raw CSV** — Granular punch-by-punch CSV feed.
   - **ERP Daily CSV** — Aggregated daily check-in, check-out, worked duration, late, and overtime summary per employee.

---

## Architecture & Tech Stack

### Offline System Architecture

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                        Jetpack Compose UI (M3)                          │
│  TerminalScreen (Standby/Camera/QR/PIN) • AdminShell • FaceEnrollment   │
└───────────────────────────────┬─────────────────────────────────────────┘
                                │ StateFlow / UI Intents
                                ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                     ViewModels & Domain Logic                           │
│  TerminalViewModel • AdminViewModel • AttendanceStateMachine • Summary  │
└──────────────┬───────────────────────────────────┬──────────────────────┘
               │                                   │
               ▼                                   ▼
┌─────────────────────────────────┐  ┌────────────────────────────────────┐
│  Biometric & Security Engines   │  │      Data, Reports & Backups       │
│  • ML Kit Face & Barcode        │  │  • AttendanceRepository            │
│  • TfliteFaceEmbeddingEngine    │  │  • Room SQLite (DAOs & Entities)   │
│    (Built-in FaceNet 512 +      │  │  • DataStore (TerminalConfig)      │
│     Custom Library Catalog)     │  │  • ReportExportManager (CSV/XLS/   │
│  • FaceQuality / Liveness /     │  │    PDF / ZKTeco .dat / ERP CSV)    │
│    Lighting / CropAlignment     │  │  • MasterBackupManager (.agmaster) │
│  • UsbFingerprintDeviceManager  │  │  • AndroidVoiceFeedbackManager     │
│  • Keystore Crypto & QR HMAC    │  │                                    │
└─────────────────────────────────┘  └────────────────────────────────────┘
```

### Tech Stack
- **Language & Toolchain:** Kotlin 2.4 (`compileSdk 36`, `targetSdk 36`, `minSdk 24`, Java 11 with core library desugaring)
- **UI & Design:** Jetpack Compose (BOM `2024.09.00`), Material Design 3, Navigation Compose, Coil 2.7
- **Camera & Vision:** CameraX 1.5, ML Kit Face Detection 16.1, ML Kit Barcode Scanning 17.3, ZXing Core 3.5
- **ML Inference:** TensorFlow Lite 2.16 (uncompressed `.tflite` asset loading + multi-model local library)
- **Persistence & Serialization:** Room 2.7 (with KSP), Jetpack DataStore Preferences 1.1, Moshi 1.15
- **Concurrency & Testing:** Kotlin Coroutines & Flow, JUnit 4, `kotlinx-coroutines-test`, Robolectric 4.16

### Package Layout

```text
app/src/main/
├── assets/models/
│   └── facenet_512.tflite          # Permanent built-in default recognition model
└── java/com/example/
    ├── core/
    │   ├── audio/                  # Bilingual TTS & tone feedback manager
    │   ├── biometric/              # TFLite engine, crop alignment, lighting, quality, liveness, matcher, USB FP
    │   ├── camera/                 # CameraX preview & frame analyzer
    │   ├── common/                 # TimeProvider & clock-drift integrity tracker
    │   ├── database/               # Room database, entities, DAOs & domain enums
    │   ├── designsystem/           # Material 3 color schemes, theme & typography
    │   ├── localization/           # English & Bengali string tables and formatters
    │   ├── security/               # Keystore AES crypto, PIN rate limiter, rotating QR, device health
    │   └── settings/               # DataStore-backed TerminalPreferencesStore
    ├── data/repository/            # AttendanceRepository (transactional offline data layer)
    ├── domain/usecase/attendance/  # AttendanceStateMachine & DailyAttendanceSummary
    └── feature/
        ├── terminal/               # Kiosk terminal screen, continuous session tracker & standby wake
        ├── enrollment/             # Guided multi-sample face enrollment flow
        ├── administration/         # Admin console, RBAC auth, model selector, staff/shift/settings tabs
        └── reports/                # Reports, ERP/ZKTeco exporters & encrypted Master Backup engine
```

---

## Developer Setup, Build & Testing

### Prerequisites
- **Android Studio** supporting AGP 9.x and JDK 11+
- **Android Device or Emulator** running **Android 7.0 (API 24)** or higher (physical device recommended for live camera, liveness, and USB OTG fingerprint testing)
- **No external API keys or backend setup required** — the app operates 100% offline.

### Clone & Build

```bash
# Clone the repository
git clone https://github.com/tufaful/AttendGate.git
cd AttendGate

# Build debug APK
./gradlew assembleDebug

# Run all unit and Robolectric JVM tests (no emulator required)
./gradlew :app:testDebugUnitTest
```

### Automated Test Suites
Running `./gradlew :app:testDebugUnitTest` verifies:
- `AttendanceStateMachineTest` — Shift resolution, overnight shifts, grace periods, overtime, break handling, and duplicate cooldowns.
- `BiometricAndSecurityTest` — Eye-landmark crop alignment, cosine similarity matching, duplicate face detection, lighting normalization, liveness detection, rotating HMAC QR validation, PIN rate limiting, clock-drift tracking, RBAC matrix, CSV formula sanitization, and model-switch enrollment conflict counting.
- `ContinuousFaceSessionTrackerTest` — Live camera recognition session locking and cooldown transitions.
- `StandbyMotionWakeTest` — Motion/proximity standby wake and idle timeout logic.
- `MasterBackupTest` — Encrypted `.agmaster` archive sealing, wrong-password/tamper rejection, and restore fidelity.
- `PunchModeAndErpExportTest` — `AUTO` / `IN_ONLY` / `OUT_ONLY` rules and ZKTeco/ERP payload formatting.
- `VoiceFeedbackTest` — Bilingual TTS cue formatting and rate-limiting behavior.
- `ExampleRobolectricTest` — Room database idempotency constraints and biometric cascade deletion.

---

## Contributing & Support

- **Source Code:** [github.com/tufaful/AttendGate](https://github.com/tufaful/AttendGate)
- **Bug Reports & Feature Requests:** [Open an Issue](https://github.com/tufaful/AttendGate/issues)
- **Pull Requests:** Fork the repository, create a feature branch, ensure `./gradlew :app:testDebugUnitTest` passes, and submit a PR at [github.com/tufaful/AttendGate/pulls](https://github.com/tufaful/AttendGate/pulls).

---

## License

This project is licensed under the MIT License. See the [repository](https://github.com/tufaful/AttendGate) for details.
