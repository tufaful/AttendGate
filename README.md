<div align="center">

# AttendGate

### 100% Offline Biometric Face & Multi-Modal Attendance Terminal for Android

[![GitHub Repository](https://img.shields.io/badge/GitHub-tufaful%2FAttendGate-181717?style=for-the-badge&logo=github)](https://github.com/tufaful/AttendGate)
[![Latest Release](https://img.shields.io/github/v/release/tufaful/AttendGate?style=for-the-badge&color=10B981&label=Release)](https://github.com/tufaful/AttendGate/releases)
[![Android API 24+](https://img.shields.io/badge/Android-7.0%2B%20(API%2024%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/tufaful/AttendGate)
[![Kotlin 2.4](https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Offline First](https://img.shields.io/badge/Storage-100%25%20Offline%20Room%20v2-06B6D4?style=for-the-badge)](https://github.com/tufaful/AttendGate)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-F59E0B?style=for-the-badge)](https://github.com/tufaful/AttendGate/blob/main/LICENSE)

Turn any Android phone or tablet into a wall-mounted biometric timeclock—with **fast 640×480 ML Kit + Smart Queue Mode**, **face-centered AF/AE/AWB metering**, **5-point Umeyama alignment**, **on-device FaceNet 512 with GPU acceleration & CPU fallback**, **permanently bundled MiniFASNetV2 (Silent-Face) passive anti-spoofing + custom PAD library**, **auto/on/off flash & screen fill-light (default Auto)**, **multi-pose template storage**, **USB OTG fingerprint & Admin Assist fallbacks**, **90-day / 300-log auto retention**, **encrypted backups**, and **ERP/ZKTeco payroll exports**.

*Zero cloud servers. Zero API keys. Zero recurring fees. Complete data ownership on-device.*

[Download Signed APK](https://github.com/tufaful/AttendGate/releases) · [Biometric Pipeline Docs](docs/BIOMETRIC_PIPELINE.md) · [Play Store Release Guide](docs/PLAY_STORE_RELEASE_GUIDE.md) · [Privacy Policy](docs/PRIVACY_POLICY.md) · [Report a Bug](https://github.com/tufaful/AttendGate/issues)

</div>

---

## At a Glance

| Pillar | What AttendGate Delivers |
| :--- | :--- |
| **Fast On-Device Face AI** | `640×480` CameraX analysis (`PERFORMANCE_MODE_FAST`, `minFaceSize = 0.10`), **Smart Queue front-face selection**, **face-centered AF/AE/AWB metering** (with fixed-focus fallback & anti-hunting deadband), **5-point Umeyama similarity alignment**, `96×96` core sharpness, occlusion detection, built-in `FaceNet 512` (`160×160 → 512-dim`), and **LiteRT GPU delegate with automatic CPU fallback**. |
| **Balanced Hybrid Anti-Spoofing (PAD)** | **Permanently bundled Apache-2.0 `MiniFASNetV2 (Silent-Face)`** (`~1.85 MB`, locked default) + **85% neural / 15% physical signal screening**, **2–3 frame confirmation gate**, strong live neural safeguard, and calibrated default sensitivity **`0.48`**, plus a **multi-model custom `.tflite` PAD library**. |
| **Multi-Template & Safe Adaptation** | Strict 4-step **pose-gated enrollment** (`FRONT`, `LEFT`, `RIGHT`, `FINAL`) with Review & Tap-to-Retake; stores `1 CENTROID + 4 POSE_SUBTEMPLATE` rows (Room v2) with backward compatibility for legacy single templates and **opt-in EMA auto-update (default OFF)**. |
| **Multi-Modal Fallbacks** | USB OTG fingerprint reader, rate-limited employee credentials/security guards, and auditable Admin Assist corrections. |
| **Kiosk-Grade Confirmation** | Full-screen dark-glow confirmation overlays for Success & Duplicate punches; unobstructed compact HUD card for Failures (including occlusion & anti-spoof alerts). |
| **Smart Standby & Auto Light** | Auto-sleep standby dashboard with motion/proximity wake, **3-mode `AUTO / ON / OFF` flash & screen fill-light (default `AUTO` with rolling-luma hysteresis)** on both Terminal & Enrollment, and full bilingual **English & Bengali (বাংলা)** UI, toasts, audio + haptics. |
| **Progressive Settings & Log Retention** | **5-stage collapsible Settings** (`General`, `Punch Rules`, `Security`, `Data & Team`, `Advanced`), **auto log retention (default 90 days / 300 logs per type)** with manual cleanup, search & filter chips with friendly labels in Punch & Audit logs, and an **About** card with developer & GitHub links. |
| **Enterprise Controls** | Overnight & day shifts, idempotent punch ledger, corrections queue, 4-role RBAC, Keystore AES encryption, `Theme.AttendGate`, and Android Lock Task Kiosk Mode. |
| **Payroll & Disaster Recovery** | 8 analytical reports, CSV/Excel/PDF, ZKTeco `1_attlog.dat`, ERP CSV feeds, and AES-GCM encrypted `.agmaster` full-terminal backups synced with all calibrated settings. |

---

## Terminal Experience

### Full-Screen Dark-Glow Post-Punch Confirmation
Designed to be read effortlessly from across a busy office lobby or factory floor:
- **Success Overlay (Full-Screen):** Edge-to-edge dark canvas with radial status glow (**Emerald** for Check-In / Break-In, **Amber** for Check-Out / Break-Out), glowing circular employee portrait, high-contrast `IN / OUT` pill, bold localized timestamp, verification method chip, Late/Early-Leave/OT/OUT-update/clock-drift notices, and a smooth auto-close countdown bar.
- **Duplicate Overlay (Full-Screen):** Warm **Amber** dark-glow overlay showing the employee portrait, department, exact duplicate policy reason (already checked IN/OUT or minimum OUT gap remaining), and retry wait duration.
- **Failure Feedback (Compact Bottom HUD):** Unknown face, liveness failure, **anti-spoofing alert (`ANTI_SPOOF_FAILED`)**, **occlusion warning (`OCCLUDED_FACE`)**, inactive account, disabled/unmatched USB fingerprint, or model/device errors stay in a compact bottom card with clear dismiss hint so the live camera reticle remains unobstructed for immediate retry.
- **Adaptive & Zero-Flicker:** Automatically switches between a centered portrait layout on phones and a balanced 2-column kiosk layout on landscape tablets. Because the live camera stays mounted beneath the overlay, dismissals via auto-hide timer (`1–6s`), tap anywhere, or the next employee stepping into view happen instantaneously with zero camera rebind delay.

### Smart Standby, Low-Light Fill Boost & Bilingual Feedback
- **Power-Saving Standby Dashboard:** Automatically turns off the camera after an idle timeout (`5–30s` presets, `5–60s` range, default `10s`) and displays a high-contrast clock dashboard.
- **Hands-Free Wake:** Uses device motion and debounced proximity sensors (supporting both binary and analog ranges with sticky-near & flicker guards) to wake the camera as an employee approaches, or wakes immediately on screen tap.
- **Auto / On / Off Flash & Screen Fill-Light:** Defaults to **`AUTO`** on both **Terminal** and **Face Enrollment**. Rolling frame luminance (`meanLuma`) with hysteresis (`< 65` ON after `600 ms`, `> 135` OFF after `1500 ms`, plus `+15` front ring-light offset) automatically engages the warm-white screen fill-light or rear LED torch in low light without flickering. Users can cycle `AUTO → ON → OFF → AUTO` anytime, and admins can tune the default mode and threshold in Settings.
- **Custom Backdrops:** Choose from 4 built-in themes (**Azure**, **Emerald**, **Slate**, **Amethyst**) or select a corporate wallpaper via the zero-permission Android Photo Picker.
- **Privacy-First Voice, Tone & Haptics:** Bilingual offline TTS (`0.8×–1.3×` speed) uses short status-only prompts (`"Thank you."` / `"ধন্যবাদ।"`, `"Duplicate punch."` / `"ডুপ্লিকেট পাঞ্চ।"`, `"Please try again."` / `"আবার চেষ্টা করুন।"`, spoken once per duplicate event), independent acoustic beep tones even when voice is muted, and distinct vibration patterns on failure and duplicate punches only.

---

## Biometric Pipeline, Anti-Spoofing & Multi-Template Engine

AttendGate separates **face detection** (fast Google ML Kit at `640×480` with Smart Queue Mode) from **presentation attack detection** (balanced hybrid anti-spoofing with 2–3 frame confirmation) and **identity recognition** (LiteRT embeddings with GPU acceleration and safe CPU fallback). See **[docs/BIOMETRIC_PIPELINE.md](docs/BIOMETRIC_PIPELINE.md)** for full technical specifications and model contracts.

```text
Live CameraX Frame (640×480, STRATEGY_KEEP_ONLY_LATEST, Face-Centered AF/AE/AWB)
   │
   ├─▶ ML Kit Face Detection (Fast mode, minFaceSize 0.10, 5 Landmarks)
   ├─▶ Smart Queue Selector (frontmost face: 70% area + 30% center, sticky trackingId)
   ├─▶ 5-Point Umeyama Similarity Alignment (auto-fallback to 2-point eye leveling)
   ├─▶ Adaptive Lighting Normalization (low-light & glare compensation)
   ├─▶ Quality Gate: geometry (minWidth 0.16, minLuma 14), 96×96 sharpness & occlusion
   ├─▶ Active Liveness Check (natural blink or fast micro-parallax motion)
   ├─▶ Balanced Hybrid Anti-Spoofing (MiniFASNetV2 / custom PAD .tflite 85% + signal 15%, 2–3 frame gate)
   ├─▶ LiteRT Embedding Inference (GPU Delegate w/ auto CPU fallback)
   ├─▶ Fast Pre-Normalized Dot-Product + Best-of-N Per-Employee Matching
   ├─▶ Borderline Double-Frame Averaging (±0.04 band around matchThreshold)
   └─▶ Ambiguity Margin Filter + Attendance State Machine ──▶ Room v2 Ledger (90d / 300-log auto retention)
```

### Guided 4-Step Pose-Gated Enrollment & Review
- **No Auto-Skipping or Auto-Completion:** Enrollment advances strictly when the employee holds the required head angle (`FRONT` → `SLIGHT_LEFT` → `SLIGHT_RIGHT` → `FINAL`), with eyes open and framing/light ready.
- **Instant Thumbnail Review & Tap-to-Retake:** After all 4 samples are captured, the flow pauses in **Review State** displaying pairwise consistency and 4 live thumbnails. Admins can tap any individual thumbnail to retake just that angle, tap **Retake All**, or tap **Confirm & Save**.
- **Crash-Safe Camera Lifecycle:** Uses deferred analyzer release, guarded `ImageAnalysis` teardown, and GC-safe thumbnail handling so navigating back after saving never triggers native crashes.
- **Multi-Template Storage (Room v2):** New and re-enrolled employees save **1 `CENTROID` + 4 `POSE_SUBTEMPLATE` rows** sharing a `templateGroupId` (shown as a `5T` badge in the Employee list). Pre-upgrade single templates remain active and untouched as `CENTROID` / `LEGACY` (`1T` badge) until re-enrolled.
- **Best-of-N Identity Grouping:** Matching tracks the top score per distinct `employeeId` before checking the top-2 ambiguity margin, so an employee's own sub-templates never compete against each other.

### Hardware Acceleration, Anti-Spoofing & Adaptation Controls (`Admin → Settings`)
- **Smart Queue Front-Face Mode (`Punch Rules`, Default ON):** Allows multiple people to queue in line behind the active user by selecting the closest/frontmost face (`70% area + 30% center`, ignoring background faces `≤ 50%` area, sticky `trackingId` lock).
- **Hardware Acceleration (`Advanced → Face Model`):** Switch between **Auto GPU/CPU** (default — uses `litert-gpu:1.4.0` and automatically falls back to CPU if unsupported) and **CPU Only**, with a live active backend badge (`GPU`, `CPU`, or `CPU Fallback`).
- **Face Recognition Model Library:** Permanent built-in **`FaceNet 512`** (`assets/models/facenet_512.tflite`, never deletable) plus import/switch support for custom `.tflite` models (`100 KB – 150 MB`, input `[1, H, W, 3]`, output `[1, 64..2048]`) with SHA-256 verification and conflict warnings before switching. Supports `[-1, 1]`, `[0, 1]`, and `FaceNet Whitening` pixel normalization.
- **Anti-Spoofing (Passive Liveness) Model Library:** Permanently ships **Apache-2.0 `MiniFASNetV2 (Silent-Face)`** (`assets/models/anti_spoof_minifasnet.tflite`, `~1.85 MB`, `[1, 3, 80, 80]` NCHW `BGR [0–255]` with `2.7×` context crop, locked non-deletable default, zero runtime downloads). Mirrors the Face Recognition model library so admins can import, switch, configure preprocessing (`BGR [0–255]`, `RGB [0–1]`, `RGB [-1..1]`, and crop scale), and remove custom `.tflite` PAD models (`NHWC` or `NCHW`, outputs `[1, 1..3]`, `50 KB – 50 MB`, SHA-256 deduplicated) with automatic fallback to built-in MiniFASNetV2 on delete. Runs **85% neural PAD + 15% physical signal** screening with a **2–3 frame confirmation gate** and calibrated default sensitivity **`0.48`** (range `0.25–0.90`).
- **Occlusion & Borderline Verification:** Dedicated toggles for **Occlusion Detection** (mask / dark sunglasses) and **Borderline Double-Frame Confirmation** (`±0.04` band around `matchThreshold`).
- **Adaptive Template Auto-Update (Default OFF):** Opt-in Exponential Moving Average (**10% new / 90% existing**) update to the centroid template only when liveness **and** anti-spoofing pass with **≥85% confidence**, **≥14% margin to second employee**, and a **≥24-hour cooldown**—always audit-logged as `FACE_TEMPLATE_ADAPTED`. Pose sub-templates remain untouched.

---

## Attendance Governance, Security & Exports

### Shifts, Punch Policies & Auditability
- **Flexible Shifts:** Day shifts and cross-midnight overnight shifts with configurable late grace, early-leave grace, overtime thresholds, and optional Break OUT/IN tracking.
- **Terminal Punch Modes:** Lock any terminal to `AUTO`, `IN_ONLY`, or `OUT_ONLY`, with First-In/Last-Out rules, minimum IN-to-OUT gap, duplicate punch cooldowns, and **Smart Queue Front-Face Mode**.
- **Searchable Logs & Auto Retention:** Every punch is stored with an idempotency key and linked correction entries. Both **Punch Logs** and **Audit Trail** provide real-time search, category/status filters, and human-friendly bilingual labels. By default, operational logs (`punch_events`, `audit_logs`, `device_sync_logs`) auto-prune to the newest **90 days (3 months)** and **300 entries per type** (configurable in Settings with one-tap manual cleanup).

### Role-Based Access Control (RBAC) & On-Device Security
| Role | Permissions |
| :--- | :--- |
| `SUPER_ADMIN` | Full system configuration, TFLite & PAD model libraries, admin accounts, encrypted backup/restore, shifts, employees, reports, and audit logs. |
| `HR_ADMIN` | Employee & biometric enrollment/revocation, shifts, correction approvals, fallback approvals, reports, and audit logs. |
| `SUPERVISOR` | Fallback punch approvals, correction requests, and report exports. |
| `AUDITOR` | Read-only analytical reports, exports, and audit log inspection. |

- **Hardware-Backed Protection:** Android Keystore AES encryption for face templates and rotating QR secrets, persistent brute-force PIN lockout across app restarts, bounded streaming imports/backups, `ClockIntegrityTracker` wall-clock drift detection, admin inactivity timeout, R8 release minification, and Android **Lock Task (Kiosk)** mode.

### Reports, ERP Integration & Encrypted Backups
- **8 Built-In Report Views:** Daily, Monthly, Employee, Department, Late, Absence, Overtime, and Attendance Exceptions.
- **Formatted & Machine-Readable Exports:**
  - **CSV** (UTF-8 BOM for Bengali Excel support + spreadsheet formula-injection sanitization), **Excel (`.xls`)**, and **PDF**.
  - **ZKTeco `1_attlog.dat`**, **ERP Raw CSV**, and **ERP Daily CSV** via Android Storage Access Framework or system share.
- **Encrypted Master Backup (`.agmaster`):** Password-protected (8+ chars, AES-GCM) full-terminal archive containing all Room tables (including multi-template pose rows), employee photos, terminal settings, and active custom `.tflite` model—supporting both **Merge** and **Replace All** restore modes, alongside lightweight SHA-256 verified JSON snapshots.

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
│  • CameraX 640×480 + ML Kit Fast  │   │  • AttendanceRepository           │
│  • Queue Mode + AF/AE/AWB Policy  │   │  • Room v2 + 90d/300-log pruning  │
│  • Umeyama Alignment / Lighting   │   │  • DataStore (TerminalConfig)     │
│  • 96×96 Sharpness & Occlusion    │   │  • ReportExportManager (CSV/XLS/  │
│  • Hybrid PAD (AntiSpoofEngine)   │   │    PDF / ZKTeco .dat / ERP CSV)   │
│  • LiteRT GPU/CPU + Best-of-N     │   │  • MasterBackupManager (.agmaster)│
└───────────────────────────────────┘   └───────────────────────────────────┘
```

- **Core Stack:** Kotlin `2.4.21` · AGP `9.1.1` · `compileSdk 36` · `targetSdk 36` · `minSdk 24` · Java 11 desugaring · `Theme.AttendGate`
- **UI & Media:** Jetpack Compose (Material 3) · Navigation Compose `2.8.9` · Coil `2.7.0`
- **Vision & ML:** CameraX `1.5.0` (`640×480` analysis + face-centered AF/AE/AWB) · ML Kit Face Detection `16.1.7` · ZXing `3.5.3` · LiteRT `1.4.0` + **LiteRT GPU `1.4.0`**
- **Data & Async:** Room `2.7.0` (**schema v2** with non-destructive `MIGRATION_1_2` + KSP exported schemas) · Jetpack DataStore `1.1.7` · Moshi `1.15.2` · Kotlin Coroutines & Flow `1.10.2`
- **Hardening & Testing:** R8 release minification · JUnit `4.13.2` · `kotlinx-coroutines-test` `1.10.2` · Robolectric `4.16.1` (offline SDK dependency sync)

```text
app/src/main/
├── assets/models/
│   ├── facenet_512.tflite           # Permanent built-in FaceNet 512 recognition model (fetched from models-v1 in CI)
│   └── anti_spoof_minifasnet.tflite # Permanent built-in MiniFASNetV2 (Silent-Face) PAD model
└── java/com/example/
    ├── core/
    │   ├── audio/                   # Bilingual TTS, acoustic beep tones & failure/duplicate haptics
    │   ├── biometric/               # LiteRT GPU/CPU libraries, AntiSpoofModelCatalog, 5-pt Umeyama & 2.7× context crop,
    │   │                            # lighting, 96×96 quality, occlusion, hybrid AntiSpoofEngine, liveness, matcher, USB FP
    │   ├── camera/                  # 640×480 CameraX preview, PrimaryFaceSelector, FaceFocusMeteringPolicy,
    │   │                            # AutoLightController, FlashLightModeButton & fill-light overlay
    │   ├── common/                  # TimeProvider & wall-clock drift guard
    │   ├── database/                # Room v2 database, MIGRATION_1_2, pruning queries, entities, DAOs & enums
    │   ├── designsystem/            # Dark industrial M3 color tokens, theme & typography
    │   ├── localization/            # English & Bengali strings, digits & date/time formatters
    │   ├── security/                # Keystore AES crypto, PIN limiter, rotating QR & health checks
    │   └── settings/                # DataStore TerminalPreferencesStore & TerminalConfig
    ├── data/repository/             # AttendanceRepository, log retention pruning, multi-template ops & EMA adaptation
    ├── domain/usecase/attendance/   # AttendanceStateMachine & DailyAttendanceSummary
    └── feature/
        ├── terminal/                # TerminalScreen, TerminalFaceProcessor (PAD + double-frame), overlays & wake
        ├── enrollment/              # 4-step pose-gated enrollment, thumbnail review & tap-to-retake
        ├── administration/          # 5-stage Settings, About card, searchable Punch/Audit logs, RBAC & model cards
        └── reports/                 # Analytical reports, ERP/ZKTeco exporters & .agmaster backup engine
docs/
├── BIOMETRIC_PIPELINE.md            # Technical reference for PAD models, alignment, Room v2 & EMA rules
├── PLAY_STORE_RELEASE_GUIDE.md      # Step-by-step Bengali Google Play Store release checklist
└── PRIVACY_POLICY.md                # Play-Store-ready Privacy Policy (English + Bengali summary)
```

---

## Install, Build & Automated Releases

### Option 1: Download Pre-Built Signed APK
1. Open **[GitHub Releases](https://github.com/tufaful/AttendGate/releases)** and download the latest `AttendGate-vX.Y.Z-release.apk` (and optional `.sha256` checksum).
2. *(Optional)* Verify file integrity:
   ```bash
   sha256sum -c AttendGate-vX.Y.Z-release.apk.sha256
   ```
3. Install on any Android `7.0+` (`API 24+`) device. All future releases are signed with the same upload certificate for seamless in-place updates without losing local attendance data. Existing Room v1 databases migrate automatically and non-destructively to v2.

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

# Run all JVM unit & Robolectric tests (offline SDK synced automatically)
./gradlew :app:testDebugUnitTest
```

### Automated GitHub Actions CI & Signed Releases
The workflow in `.github/workflows/android-release.yml` handles continuous verification and automated releases:
- **Every Push / PR to `main`:** Verifies app identity (`com.tufaful.attendgate`, `namespace = "com.example"`, `minSdk = 24`) and both bundled models (`facenet_512.tflite` and `anti_spoof_minifasnet.tflite`), runs `:app:testDebugUnitTest` (with automatic offline Robolectric SDK sync via `syncRobolectricDeps`), runs `:app:lintVitalRelease`, builds `:app:assembleDebug`, verifies the debug signature via `apksigner` (`minSdk 24`), and uploads test reports and debug APK artifacts.
- **Production Release Tags (`vMAJOR.MINOR.PATCH` or `VMAJOR.MINOR.PATCH`):** Publishing a semantic tag (e.g., `v1.1.0`) resolves `versionName`/`versionCode`, decodes the production signing keystore from repository secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_PASSWORD`, alias `upload`), builds `:app:assembleRelease`, verifies the non-debug production signature via `apksigner`, generates a SHA-256 digest, and attaches `AttendGate-vX.Y.Z-release.apk` and `.sha256` to the GitHub Release.

### Test Coverage Highlights
`./gradlew :app:testDebugUnitTest` executes **14 test suites** covering:
- **`BiometricUpgradesTest`:** 5-point Umeyama alignment, `2.7×` context crop shifting/clamping, `96×96` core sharpness, occlusion detection, physical anti-spoofing, NHWC/NCHW PAD tensor spec validation, `BGR_0_255`/`RGB_0_1`/`RGB_-1..1` pixel encoding, `AutoLightController` hysteresis & front ring offset, pre-normalized multi-template best-of-N matching, embedding averaging, EMA blending, default-OFF adaptive config, and emulator/software GPU runtime filtering.
- **`BiometricUpgradesRobolectricTest`:** Room `MIGRATION_1_2` legacy preservation, multi-template enrollment (`1 CENTROID + 4 POSE_SUBTEMPLATE`), all adaptive EMA safety gates & 24h cooldown, borderline double-frame confirmation, anti-spoofing short-circuiting, bundled `MiniFASNetV2` asset verification, PAD catalog streaming validation/persistence, locked default non-deletable behavior, safe JVM signal fallback, and DataStore `AUTO` light defaults.
- **Camera, Queue & Retention Suites:** `PrimaryFaceSelectorTest` (frontmost selection, background face ignoring, sticky lock, equal-size ambiguity), `FaceFocusMeteringPolicyTest` (first-frame trigger, anti-hunting deadband, cooldown, clamping, AF/AE/AWB flags), and `LogRetentionTest` (90-day / 300-log defaults, backup round-trip, and pruning across punch, audit, and sync tables).
- **Core Suites:** `AttendanceStateMachineTest`, `BiometricAndSecurityTest`, `ContinuousFaceSessionTrackerTest`, `ExampleRobolectricTest`, `ExampleUnitTest`, `MasterBackupTest`, `PunchModeAndErpExportTest`, `StandbyMotionWakeTest`, and `VoiceFeedbackTest`.

---

## Contributing & License

- **Author & Maintainer:** **Tufaful Ambia** ([github.com/tufaful](https://github.com/tufaful))
- **Issues & Feature Requests:** [github.com/tufaful/AttendGate/issues](https://github.com/tufaful/AttendGate/issues)
- **Pull Requests:** Fork the repo, create a branch, verify `./gradlew :app:lintVitalRelease :app:testDebugUnitTest` passes, and open a PR at [github.com/tufaful/AttendGate/pulls](https://github.com/tufaful/AttendGate/pulls).
- **License:** Copyright &copy; 2026 **Tufaful Ambia**. Licensed under the **Apache License, Version 2.0**. See the [LICENSE](LICENSE) file for details.
