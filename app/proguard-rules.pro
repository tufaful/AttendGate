# AttendGate R8 / ProGuard Configuration

# Preserve stack trace line numbers while obfuscating filenames
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Moshi-annotated models and reflection-based backup/JSON DTOs
-keepclassmembers class com.squareup.moshi.** { *; }
-keep @com.squareup.moshi.JsonClass class * { *; }
-keep class com.example.feature.reports.*Backup* { *; }
-keep class com.example.feature.reports.Portable* { *; }
-keep class com.example.feature.reports.SignedBackupEnvelope { *; }
-keep class com.example.feature.reports.Master* { *; }
-keep class com.example.feature.reports.TerminalConfigBackup { *; }
-keep class com.example.core.database.*Entity { *; }
-keep class com.example.core.database.AdminRole { *; }
-keep class com.example.core.database.TerminalStatus { *; }
-keep class com.example.core.database.TerminalPunchMode { *; }
-keep class com.example.core.database.PunchEventType { *; }
-keep class com.example.core.database.VerificationMethod { *; }
-keep class com.example.core.database.VerificationStatus { *; }
-keep class com.example.core.database.EmploymentStatus { *; }
-keep class com.example.core.database.EnrollmentStatus { *; }
-keep class com.example.core.database.CorrectionStatus { *; }
-keep class com.example.core.database.LivenessResult { *; }
-keep class com.example.core.database.SyncStatus { *; }
-keep class com.example.core.database.TerminalState { *; }
-keep class com.example.core.database.FaceTemplateSampleKind { *; }
-keep class com.example.core.database.FaceTemplatePoseLabel { *; }
-keep class com.example.core.biometric.ModelNormalizationMode { *; }
-keep class com.example.core.biometric.HardwareAccelerationMode { *; }
-keep class com.example.core.biometric.PadInputFormat { *; }
-keep class com.example.core.camera.FlashLightMode { *; }
-keep class com.example.core.localization.AppLanguage { *; }

# Keep Room database implementations & constructors
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# Keep LiteRT / TensorFlow Lite JNI bridge & runtime classes
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn org.tensorflow.lite.gpu.**
-dontwarn org.tensorflow.lite.nnapi.**

# Keep ML Kit & Google Play Services Vision classes
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.vision.** { *; }
-dontwarn com.google.mlkit.**

# Keep Kotlin Coroutines & ZXing
-dontwarn kotlinx.coroutines.debug.**
-keep class com.google.zxing.** { *; }

# Keep Coil runtime loaders
-dontwarn coil.**
