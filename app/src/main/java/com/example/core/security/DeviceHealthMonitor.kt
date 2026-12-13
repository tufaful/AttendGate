package com.example.core.security

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs

data class DeviceHealthSnapshot(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val freeStorageMb: Long,
    val availableMemoryMb: Long,
    val totalMemoryMb: Long,
    val hasFrontCamera: Boolean,
    val isLockTaskActive: Boolean,
    val lockTaskModeLabel: String,
    val androidVersion: String,
    val deviceModel: String
)

class DeviceHealthMonitor(private val context: Context) {
    fun capture(): DeviceHealthSnapshot {
        val appCtx = context.applicationContext
        val batteryIntent = appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val statFs = StatFs(Environment.getDataDirectory().path)
        val freeStorageMb = (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024L * 1024L)

        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val availMemMb = memInfo.availMem / (1024L * 1024L)
        val totalMemMb = memInfo.totalMem / (1024L * 1024L)

        val lockState = am.lockTaskModeState
        val lockLabel = when (lockState) {
            ActivityManager.LOCK_TASK_MODE_LOCKED -> "Dedicated Lock Task (Managed)"
            ActivityManager.LOCK_TASK_MODE_PINNED -> "Screen Pinned (User Assisted)"
            else -> "Unlocked"
        }

        val hasFront = appCtx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)
        return DeviceHealthSnapshot(
            batteryPercent = batteryPct,
            isCharging = isCharging,
            freeStorageMb = freeStorageMb,
            availableMemoryMb = availMemMb,
            totalMemoryMb = totalMemMb,
            hasFrontCamera = hasFront,
            isLockTaskActive = lockState != ActivityManager.LOCK_TASK_MODE_NONE,
            lockTaskModeLabel = lockLabel,
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
        )
    }
}
