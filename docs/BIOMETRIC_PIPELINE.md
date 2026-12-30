# AttendGate Biometric Pipeline & Schema Guide

This technical guide documents AttendGate's on-device face recognition, passive anti-spoofing (PAD), hardware acceleration, multi-template storage, and safe adaptation architecture.

---

## 1. End-to-End Frame Pipeline

```text
CameraX ImageAnalysis (640×480, FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
   │  STRATEGY_KEEP_ONLY_LATEST · Face-Centered AF/AE/AWB (FaceFocusMeteringPolicy)
   ▼
ML Kit Face Detection (PERFORMANCE_MODE_FAST, CONTOUR_MODE_NONE, minFaceSize 0.10)
   │  Extracts bounding box, Euler angles, eye-open probs, 5 landmarks
   ▼
Smart Queue Front-Face Selection (PrimaryFaceSelector, when queueFrontFaceModeEnabled)
   │  70% area + 30% center, ignores background faces ≤ 50% area, sticky trackingId
   ▼
Geometric Pre-Filter (FaceQualityAnalyzer.evaluateGeometry)
   │  Rejects NO_FACE, MULTIPLE_FACES (when ambiguous), TOO_FAR, TOO_CLOSE, OFF_CENTER, BAD_POSE
   ▼
Canonical Face Crop Alignment (FaceCropAlignment)
   │  1) Primary: 5-point Umeyama similarity warp (2 eyes, nose base, 2 mouth corners)
   │     • Orders eyes & mouth corners left-to-right for mirrored front cameras
   │     • Rejects extreme/collapsed/inverted fits (rot > 42°, mean err > 22% outSize)
   │  2) Fallback: 2-point eye-leveling canonical crop (or bounding-box roll)
   ▼
Quality & Occlusion Gate (FaceQualityAnalyzer)
   │  • 96×96 central core (10%..90%) Rec.601 luminance & Laplacian sharpness
   │  • Occlusion check: frontal landmark presence + dark-sunglasses & lower-face mask heuristics
   ▼
Adaptive Lighting Normalization (FaceLightingNormalizer)
   │  Low-light lift & harsh-glare compression (configurable toggle)
   ▼
Active Liveness Verification (LivenessDetector)
   │  Natural blink cycle or fast micro-parallax head motion
   ▼
Balanced Hybrid Passive Anti-Spoofing (TfliteAntiSpoofEngine + AntiSpoofAnalyzer)
   │  85% neural / 15% physical signal + 2–3 frame confirmation gate (`ContinuousFaceSessionTracker`)
   ▼
LiteRT Embedding Inference (TfliteFaceEmbeddingEngine)
   │  GPU Delegate (`litert-gpu:1.4.0`) with automatic CPU fallback
   ▼
Fast Pre-Normalized Matching & Borderline Double-Frame Check
   │  • Pre-normalized dot product skips `sqrt` when ‖v‖² ≈ 1
   │  • Best-of-N grouping by `employeeId` prevents self-ambiguity rejections
   │  • Averages 2 consecutive frames when similarity lands in `[threshold - 0.04, threshold + 0.04]`
   ▼
AttendanceStateMachine ──▶ Room v2 Ledger (auto-pruned to 90d / 300 entries per log type)
```

---

## 2. Hybrid Passive Anti-Spoofing (PAD)

AttendGate **permanently bundles** an open-source, Apache-2.0 **MiniFASNetV2 (Silent-Face)** `.tflite` model directly inside the APK (`app/src/main/assets/models/anti_spoof_minifasnet.tflite`, `1,850,744` bytes, SHA-256 `4ff758f470b757d9005b418c9978693f09b8f2a5e7b7ee848c160db21208e1b2`) — **zero runtime or post-install downloads**. Screening works in two layers:

### A. Built-In Physical Signal Screening (`AntiSpoofAnalyzer`)
Analyzes a `96×96` aligned face crop directly on-device:
| Signal | What It Detects | Primary Failure Code |
| :--- | :--- | :--- |
| **High-Frequency Moiré Energy** | Alternating pixel gradient reversals from phone/laptop screen subpixel grids. | `SCREEN_MOIRE_DETECTED` |
| **Specular Glare Ratio** | Clipped near-white flat highlights (`max ≥ 248`, `max - min ≤ 14`) across >8% of inner crop. | `SPECULAR_GLARE_DETECTED` |
| **Straight Border Edges** | Persistent rectangular bezel/printed-photo edge gradients along the `5%–8%` margin. | `RECTANGULAR_BORDER_DETECTED` |
| **Texture Variance** | Featureless/flat luminance variance (`std < 13.0`, penalty capped at `0.55`). | `FLAT_TEXTURE_REPRINT` |

### B. Bundled `MiniFASNetV2` & Multi-Model Custom PAD Library (`TfliteAntiSpoofEngine` + `AntiSpoofModelCatalog`)
Administrators can manage PAD models under **Admin → Settings → Anti-Spoofing (Passive Liveness)** with the same multi-model UX as Face Recognition:

- **Built-In Locked Default (`bundled:minifasnet_v2`):** Permanently packaged `MiniFASNetV2 (Silent-Face)` (`[1, 3, 80, 80]` **NCHW**, raw **`BGR [0–255]`**, **`2.7×` face-centered `CropImage` context crop** preserving phone bezels/paper edges, `[1, 3]` softmax where index `1` = Live). Cannot be deleted.
- **Custom `.tflite` Models (`filesDir/models/antispoof/custom/`):** Valid `TFL3` header, `50 KB – 50 MB`, SHA-256 deduplicated, with legacy single-model migration.
- **Supported Input Tensor Contracts:** Both **NHWC `[1, H, W, 3]`** and **NCHW `[1, 3, H, W]`** (`FLOAT32` or `UINT8`), with per-model configurable `PadInputFormat` (`BGR_0_255`, `RGB_0_1`, `RGB_MINUS_ONE_TO_ONE`) and `cropScale` (`1.0× – 3.5×`).
- **Supported Output Tensor Contracts:**
  - `[1, 1]`: Sigmoid live probability (or raw logit converted via sigmoid).
  - `[1, 2]`: 2-class softmax (index `1` = live/real, index `0` = spoof).
  - `[1, 3]`: 3-class softmax (index `1` = real face, indices `0`/`2` = spoof — Silent-Face convention).
- **Hybrid Scoring & Anti-Flicker Confirmation:** When a neural PAD model is loaded (built-in or custom), final live score is **`0.85 × modelLiveScore + 0.15 × signalLiveScore`** compared against `antiSpoofingSensitivity` (range `0.25–0.90`, calibrated default **`0.48`**). Strong live neural predictions (`≥ 0.72`) are protected from false rejections caused by harsh ambient lighting unless `SCREEN_MOIRE_DETECTED` fires, and `ContinuousFaceSessionTracker` requires **2–3 consecutive spoof frames** before reporting `ANTI_SPOOF_FAILED`. Deleting the active custom model automatically reverts to built-in `MiniFASNetV2`. If native TFLite loading fails, screening falls back safely to `BUILTIN_SIGNAL`.

---

## 3. Hardware Acceleration & Safe Fallback

Configured via `hardwareAccelerationMode` in `TerminalConfig`:
- **`AUTO_GPU_FALLBACK` (Default):** Initializes `GpuDelegate` on both the face embedding interpreter and any loaded custom PAD interpreter. If the device GPU driver rejects the model or lacks delegate support, creation fails safely and re-initializes on `2–4` CPU threads, reporting backend status **`CPU_FALLBACK`**.
- **`CPU_ONLY`:** Always runs on CPU threads (`2–4`), reporting **`CPU`**.

The active backend (`GPU`, `CPU`, or `CPU Fallback`) is surfaced live in **Admin → Settings → Biometric & Liveness Policy** and inside **Anti-Spoofing (Passive Liveness)**.

---

## 4. Pose-Gated Enrollment & Multi-Template Storage

### 4-Step Guided Capture (`FaceEnrollmentScreen`)
1. **`FRONT` (`STRAIGHT`):** `|yaw| ≤ 5.5°`, `|pitch| ≤ 9.0°`, `|roll| ≤ 8.5°`
2. **`LEFT` (`SLIGHT_LEFT`):** Screen-relative slight left turn (`5.0°–19.5°`)
3. **`RIGHT` (`SLIGHT_RIGHT`):** Screen-relative slight right turn (`-19.5°` to `-5.0°`)
4. **`FINAL` (`STRAIGHT`):** Second frontal verification frame

Frames are rejected unless both eyes are open (`≥ 0.45`), framing/sharpness pass, and the exact target pose matches. After step 4, capture pauses in **Review State**:
- Displays pairwise sample consistency (minimum `60%`).
- Tapping any thumbnail retakes **only that pose slot**.
- Saving happens **only** after pressing **Confirm & Save**.

### Room Schema v2 & Non-Destructive Migration (`MIGRATION_1_2`)
Database version is `2` (`attendgate_terminal.db`). Existing v1 installations upgrade automatically without losing data:

| Added Column (`face_enrollments`) | Default (Legacy v1 Rows) | Multi-Template Values (New Enrollments) |
| :--- | :--- | :--- |
| `templateGroupId` *(indexed)* | `""` | Shared UUID linking the 1 centroid + 4 pose rows |
| `sampleKind` | `"CENTROID"` | `"CENTROID"`, `"POSE_SUBTEMPLATE"`, or `"ADAPTED"` |
| `poseLabel` | `"LEGACY"` | `"FRONT"`, `"LEFT"`, `"RIGHT"`, `"FINAL"`, or `"LEGACY"` |

- **Legacy Compatibility:** Existing single-template rows remain active (`1T` badge) and match normally alongside newer multi-template employees (`5T` badge).
- **Duplicate Prevention:** Cross-employee duplicate checks continue to run across all active templates while excluding the target employee during re-enrollment.

---

## 5. Opt-In Adaptive EMA Template Update

Adaptive template updating helps keep the centroid accurate as lighting or appearance shifts gradually over months. It is **strictly disabled by default** (`adaptiveTemplateUpdateEnabled = false`).

When enabled in **Admin → Settings**, `AttendanceBiometricOperations.maybeAdaptEmployeeTemplate(...)` runs asynchronously after a recorded punch and updates **only** the `CENTROID`/`ADAPTED` row (never touching `POSE_SUBTEMPLATE` rows) when **all** gates pass:
1. Setting `adaptiveTemplateUpdateEnabled == true`.
2. Active liveness check **passed**.
3. Passive anti-spoofing check **passed**.
4. Match confidence **≥ `0.85`**.
5. Margin to second-best distinct employee **≥ `0.14`**.
6. Active model SHA-256 matches the enrolled template.
7. At least **24 hours** have elapsed since the template's last creation/adaptation timestamp.

The blended vector is `L2Normalize(0.90 × existing + 0.10 × new)`, re-encrypted via Android Keystore AES-256-GCM, marked `sampleKind = "ADAPTED"`, and permanently recorded in the audit log as **`FACE_TEMPLATE_ADAPTED`**.

---

## 6. Default Terminal Configuration Values

| Preference Key | Default | Description |
| :--- | :--- | :--- |
| `hardwareAccelerationMode` | `AUTO_GPU_FALLBACK` | LiteRT GPU delegate with safe CPU fallback |
| `queueFrontFaceModeEnabled` | `true` | Prioritize frontmost face in a queue while ignoring background faces |
| `minFaceWidthRatio` | `0.16f` | Minimum face width ratio (`0.14–0.45`) for framing pre-filter |
| `minBrightnessLuma` | `14f` | Minimum Rec.601 luminance (`10–100`) before low-light rejection |
| `antiSpoofingEnabled` | `true` | Balanced hybrid passive anti-spoofing screening (85% neural / 15% signal) |
| `antiSpoofingSensitivity` | `0.48f` | Score threshold & penalty scaling (`0.25–0.90`) |
| `occlusionDetectionEnabled` | `true` | Mask / dark sunglasses rejection |
| `borderlineDoubleFrameEnabled` | `true` | 2-frame averaging within `±0.04` of `matchThreshold` |
| `adaptiveTemplateUpdateEnabled` | `false` | Opt-in 10% EMA centroid drift update (**OFF by default**) |
| `matchThreshold` | `0.58f` | Cosine similarity match threshold (`0.42–0.92`) |
| `ambiguityMargin` | `0.08f` | Minimum gap between top-2 distinct employees |
| `logRetentionDays` | `90` | Auto-delete punch, audit & sync logs older than 90 days (3 months) |
| `maxSavedLogs` | `300` | Maximum retained entries per log type (`50–5000`) |
| `defaultLightMode` | `AUTO` | Initial flash/screen fill-light mode on Terminal & Enrollment (`AUTO` / `ON` / `OFF`) |
| `autoLightThresholdLuma` | `65f` | Turn-ON luma threshold (`30–110`) w/ `70` deadband, `+15` front ring offset, `600 ms` ON / `1500 ms` OFF hold |
