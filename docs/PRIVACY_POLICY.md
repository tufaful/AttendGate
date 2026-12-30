# Privacy Policy — AttendGate

**Effective Date:** December 29, 2026  
**App Name:** AttendGate (`com.tufaful.attendgate`)  
**Developer:** Tufaful Ambia  
**Repository:** https://github.com/tufaful/AttendGate  
**Contact:** ambia.studio01@gmail.com

---

## 1. Overview

AttendGate is a **100% offline, on-device biometric attendance terminal** designed for organizations to record employee attendance securely on a local Android device. We do **not** operate remote servers, cloud databases, analytics trackers, or advertising SDKs, and we do **not** collect, transmit, or sell any personal data.

## 2. Data Processed On-Device

All data listed below is stored **exclusively on the local Android device** inside private app storage:

- **Camera Stream (Live Preview Only):** Used locally in real time to detect faces, perform quality/liveness/anti-spoofing checks, and generate mathematical face embeddings for attendance verification. Raw camera video frames are **never** uploaded or saved automatically.
- **Biometric Face Templates (Embeddings):** Converted to numerical vectors on-device and encrypted using **Android Keystore AES-GCM** before storage in the local Room database.
- **Optional Employee Profile Photo:** Only selected manually by an authorized administrator via the zero-permission Android Photo Picker (`PickVisualMedia`) and stored locally inside app-private storage.
- **Attendance Records & Operational Logs:** Employee IDs, names, shifts, punch timestamps, audit logs, and sync logs stored locally in the encrypted/app-private database. By default, operational logs are automatically pruned to retain at most **90 days (3 months)** and **300 entries per log type**.
- **Optional USB Fingerprint Hash:** If a compatible USB fingerprint reader is attached, only a template hash is stored locally.

## 3. Permissions Used

- **`android.permission.CAMERA`:** Required for live face detection, enrollment, and attendance verification.
- **`android.permission.VIBRATE`:** Used for brief haptic feedback on punch events.

AttendGate does **not** request `INTERNET`, `ACCESS_FINE_LOCATION`, `READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, or `RECORD_AUDIO`.

## 4. Data Sharing & Third Parties

AttendGate **does not share or transmit** any personal or biometric data to the developer or any third party. Encrypted Master Backups (`.agbak` / JSON) and exported reports (CSV/PDF/Excel) are created **only** when explicitly triggered by an authorized administrator, and are protected with the administrator's own password (PBKDF2 + AES-GCM for Master Backups).

Android system cloud backup is disabled (`android:allowBackup="false"` and excluded via `data_extraction_rules.xml`).

## 5. Data Retention & Deletion

Administrators have full control over all local data and may at any time:

- Revoke or delete any individual employee's biometric face template or full profile directly inside the Admin Console.
- Adjust automatic log retention limits (age and maximum count) and run immediate cleanup.
- Purge expired biometric templates based on the configured retention period.
- Delete all app data permanently by clearing app storage or uninstalling AttendGate from the device.

## 6. Children's Privacy

AttendGate is a workplace attendance tool intended for organizations and authorized staff. It is not directed toward children under 13.

## 7. Changes to This Policy

Updates to this Privacy Policy will be published at this same URL with a revised Effective Date.

## 8. Contact

For privacy questions or support, please contact:
- **Developer:** Tufaful Ambia
- **Email:** ambia.studio01@gmail.com
- **GitHub:** https://github.com/tufaful/AttendGate/issues

---

## বাংলা সারসংক্ষেপ (Bengali Summary)

**AttendGate** একটি **১০০% অফলাইন লোকাল বায়োমেট্রিক হাজিরা টার্মিনাল**। এই অ্যাপ কোনো সার্ভারে ছবি, ফেস ডেটা, লোকেশন বা ব্যক্তিগত তথ্য পাঠায় না এবং কোনো বিজ্ঞাপন বা ট্র্যাকার ব্যবহার করে না। ফেস টেমপ্লেটগুলো **Android Keystore AES-GCM** দিয়ে এনক্রিপ্টেড অবস্থায় শুধু আপনার ডিভাইসের ভেতরেই সংরক্ষিত থাকে। অ্যাডমিন চাইলে যেকোনো সময় কর্মীর বায়োমেট্রিক ডেটা, পুরনো লগ (ডিফল্ট সর্বোচ্চ ৯০ দিন / ৩০০টি) অথবা অ্যাপ আনইনস্টল করে সম্পূর্ণ ডেটা স্থায়ীভাবে মুছে ফেলতে পারেন। যোগাযোগ: `ambia.studio01@gmail.com`।
