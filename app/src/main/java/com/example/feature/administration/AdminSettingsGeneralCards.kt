package com.example.feature.administration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedNumber
import kotlinx.coroutines.launch
import java.time.ZoneId

@Composable
internal fun TerminalIdentityCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val strings = LocalAppStrings.current
    val cfg = state.config
    val validZoneIds = remember { ZoneId.getAvailableZoneIds() }
    val focusManager = LocalFocusManager.current

    var terminalId by remember(cfg.terminalId) { mutableStateOf(cfg.terminalId) }
    var terminalName by remember(cfg.terminalName) { mutableStateOf(cfg.terminalName) }
    var officeLocation by remember(cfg.officeLocation) { mutableStateOf(cfg.officeLocation) }
    var timezone by remember(cfg.organizationTimezone) { mutableStateOf(cfg.organizationTimezone) }
    val timezoneValid = remember(timezone, validZoneIds) { timezone.trim() in validZoneIds }

    val saveIdentity = {
        if (canConfig && timezoneValid) {
            focusManager.clearFocus()
            viewModel.updateConfig {
                it.copy(
                    terminalId = terminalId,
                    terminalName = terminalName,
                    officeLocation = officeLocation,
                    organizationTimezone = timezone.trim(),
                    isRegistered = true
                )
            }
        }
    }

    ExecutiveSectionCard(
        title = strings.terminalConfig,
        subtitle = if (isBn) "টার্মিনাল পরিচিতি, টাইমজোন ও ভাষা" else "Device identity, timezone & language",
        icon = Icons.Filled.Settings,
        summaryBadge = "${cfg.language.badge} • ${cfg.terminalId}",
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        OutlinedTextField(
            value = terminalId,
            onValueChange = { terminalId = it.uppercase().take(24) },
            label = { Text(if (isBn) "টার্মিনাল আইডি" else "Terminal ID") },
            singleLine = true,
            enabled = canConfig,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = terminalName,
            onValueChange = { terminalName = it.take(48) },
            label = { Text(if (isBn) "টার্মিনালের নাম" else "Terminal Name") },
            singleLine = true,
            enabled = canConfig,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = officeLocation,
            onValueChange = { officeLocation = it.take(64) },
            label = { Text(if (isBn) "অফিসের অবস্থান" else "Office Location") },
            singleLine = true,
            enabled = canConfig,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = timezone,
            onValueChange = { timezone = it.trim().take(40) },
            label = { Text(if (isBn) "টাইমজোন (IANA)" else "Organization Timezone (IANA)") },
            isError = !timezoneValid,
            supportingText = if (!timezoneValid) {
                {
                    Text(
                        if (isBn) "সঠিক IANA টাইমজোন দিন (যেমন Asia/Dhaka বা UTC)।"
                        else "Enter a valid IANA timezone (e.g. Asia/Dhaka or UTC)."
                    )
                }
            } else null,
            singleLine = true,
            enabled = canConfig,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { saveIdentity() }),
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = if (isBn) "অ্যাপের ভাষা" else "App Language",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = cfg.language == lang,
                    onClick = { if (canConfig) viewModel.updateConfig { it.copy(language = lang) } },
                    label = { Text(lang.badge) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        if (canConfig) {
            Button(
                onClick = saveIdentity,
                enabled = timezoneValid,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.save)
            }
        }
    }
}

@Composable
internal fun DisplayAndScreenCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val cfg = state.config
    val scope = rememberCoroutineScope()
    var holdSeconds by remember(cfg.successDisplaySeconds) { mutableFloatStateOf(cfg.successDisplaySeconds.toFloat()) }

    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = viewModel.importEmployeePhoto(uri)
                if (imported != null) {
                    viewModel.updateConfig { it.copy(wallpaperTheme = "CUSTOM", wallpaperUri = imported) }
                }
            }
        }
    }

    val themeBadge = when {
        cfg.wallpaperUri != null -> if (isBn) "কাস্টম ছবি" else "Custom"
        cfg.wallpaperTheme == "EMERALD" -> if (isBn) "এমেরাল্ড" else "Emerald"
        cfg.wallpaperTheme == "SLATE" -> if (isBn) "স্লেট" else "Slate"
        cfg.wallpaperTheme == "AMETHYST" -> if (isBn) "অ্যামিথিস্ট" else "Amethyst"
        else -> if (isBn) "আজুর" else "Azure"
    }

    ExecutiveSectionCard(
        title = if (isBn) "ডিসপ্লে, ওয়ালপেপার ও স্ক্রিন পাওয়ার" else "Display, Wallpaper & Screen Power",
        subtitle = if (isBn) "স্ট্যান্ডবাই থিম, স্ক্রিন জাগ্রত রাখা ও কার্ড স্থায়িত্ব" else "Standby backdrop, idle camera sleep & card duration",
        icon = Icons.Filled.Image,
        summaryBadge = themeBadge,
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        Text(
            text = if (isBn) "স্ট্যান্ডবাই ব্যাকগ্রাউন্ড থিম" else "Standby Background Theme",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "AZURE" to (if (isBn) "ডিপ আজুর (নীল)" else "Deep Azure"),
                "EMERALD" to (if (isBn) "এমেরাল্ড (সবুজ)" else "Emerald Executive"),
                "SLATE" to (if (isBn) "স্লেট (ধূসর)" else "Carbon Slate"),
                "AMETHYST" to (if (isBn) "অ্যামিথিস্ট (বেগুনি)" else "Royal Amethyst")
            ).forEach { (themeKey, themeLabel) ->
                FilterChip(
                    selected = cfg.wallpaperTheme == themeKey && cfg.wallpaperUri == null,
                    onClick = {
                        if (canConfig) {
                            viewModel.updateConfig { it.copy(wallpaperTheme = themeKey, wallpaperUri = null) }
                        }
                    },
                    label = { Text(themeLabel) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        if (canConfig) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isBn) "গ্যালারি থেকে ছবি দিন" else "Custom Gallery Image",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (cfg.wallpaperUri != null) {
                    OutlinedButton(
                        onClick = { viewModel.updateConfig { it.copy(wallpaperTheme = "AZURE", wallpaperUri = null) } },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = if (isBn) "মুছুন" else "Clear",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = statusColors.borderSubtle)

        Text(
            text = if (isBn) {
                "পোস্ট-পাঞ্চ কার্ড স্থায়িত্ব: ${formatLocalizedNumber(holdSeconds.toInt(), language)} সেকেন্ড"
            } else {
                "Floating Card Hold: ${holdSeconds.toInt()}s"
            },
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = holdSeconds,
            onValueChange = { holdSeconds = it },
            onValueChangeFinished = {
                if (canConfig) {
                    viewModel.updateConfig { it.copy(successDisplaySeconds = holdSeconds.toInt().coerceIn(1, 6)) }
                }
            },
            valueRange = 1f..6f,
            steps = 4,
            enabled = canConfig
        )

        ToggleLine(
            label = if (isBn) "মোশন-ওয়েক স্ট্যান্ডবাই ড্যাশবোর্ড (কাজ না থাকলে ক্যামেরা বন্ধ)" else "Motion-Wake Standby Dashboard (Close camera when idle)",
            checked = cfg.standbyDashboardEnabled,
            modifier = Modifier.testTag("standby_dashboard_toggle")
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(standbyDashboardEnabled = v) } }

        if (cfg.standbyDashboardEnabled) {
            Text(
                text = if (isBn) "স্ট্যান্ডবাইয়ে ফেরার সময় (মুখ না থাকলে)" else "Camera Sleep Timeout (no face)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(5, 10, 20, 30).forEach { sec ->
                    FilterChip(
                        selected = cfg.cameraIdleTimeoutSeconds == sec,
                        onClick = { if (canConfig) viewModel.updateConfig { it.copy(cameraIdleTimeoutSeconds = sec) } },
                        enabled = canConfig,
                        label = {
                            Text(if (isBn) "${formatLocalizedNumber(sec, language)} সে." else "${sec}s")
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }

        ToggleLine(
            label = if (isBn) "টার্মিনাল স্ক্রিন সর্বদা চালু রাখুন" else "Keep Terminal Screen Awake",
            checked = cfg.keepScreenAwake
        ) { v -> if (canConfig) viewModel.updateConfig { it.copy(keepScreenAwake = v) } }
    }
}

@Composable
internal fun BiometricRetentionCard(
    state: AdminUiState,
    viewModel: AdminViewModel,
    canConfig: Boolean,
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val cfg = state.config
    var showPurgeConfirm by remember { mutableStateOf(false) }
    var showLogCleanupConfirm by remember { mutableStateOf(false) }
    val retentionDigits = formatLocalizedNumber(cfg.biometricRetentionDays, language)
    val logDaysDigits = formatLocalizedNumber(cfg.logRetentionDays, language)
    val maxLogsDigits = formatLocalizedNumber(cfg.maxSavedLogs, language)

    ExecutiveSectionCard(
        title = if (isBn) "লগ ও বায়োমেট্রিক ডেটা সংরক্ষণ" else "Log & Biometric Data Retention",
        subtitle = if (isBn) "সর্বোচ্চ সময়সীমা, লগ সংখ্যা ও মেয়াদোত্তীর্ণ টেমপ্লেট ক্লিনআপ" else "Auto-trim logs by age & count, purge expired templates",
        icon = Icons.Filled.CleaningServices,
        accent = statusColors.warning,
        summaryBadge = if (isBn) "$logDaysDigits দিন • $maxLogsDigits টি" else "${cfg.logRetentionDays}d • ${cfg.maxSavedLogs}",
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        Text(
            text = if (isBn) "সর্বোচ্চ লগ সংরক্ষণ সময়সীমা" else "Maximum Log Retention Age",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                30 to (if (isBn) "১ মাস (৩০ দিন)" else "30d (1 mo)"),
                60 to (if (isBn) "২ মাস (৬০ দিন)" else "60d (2 mo)"),
                90 to (if (isBn) "৩ মাস (৯০ দিন)" else "90d (3 mo)"),
                180 to (if (isBn) "৬ মাস (১৮০ দিন)" else "180d (6 mo)"),
                365 to (if (isBn) "১ বছর (৩৬৫ দিন)" else "365d (1 yr)")
            ).forEach { (days, label) ->
                FilterChip(
                    selected = cfg.logRetentionDays == days,
                    onClick = {
                        if (canConfig) viewModel.updateConfig { it.copy(logRetentionDays = days) }
                    },
                    enabled = canConfig,
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("log_retention_days_$days")
                )
            }
        }

        Text(
            text = if (isBn) "সর্বোচ্চ সংরক্ষিত লগ সংখ্যা (প্রতি ধরনে)" else "Maximum Saved Logs (per type)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(100, 200, 300, 500, 1000).forEach { count ->
                FilterChip(
                    selected = cfg.maxSavedLogs == count,
                    onClick = {
                        if (canConfig) viewModel.updateConfig { it.copy(maxSavedLogs = count) }
                    },
                    enabled = canConfig,
                    label = {
                        Text(
                            if (isBn) "${formatLocalizedNumber(count, language)}টি" else "$count",
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("log_retention_count_$count")
                )
            }
        }

        Text(
            text = if (isBn) {
                "সর্বশেষ $logDaysDigits দিন এবং প্রতি ধরনে (পাঞ্চ, অডিট ও সিঙ্ক) সর্বোচ্চ $maxLogsDigits টি লগ স্বয়ংক্রিয়ভাবে সংরক্ষিত থাকবে। যে সীমা আগে পূর্ণ হবে, তার বাইরের পুরনো লগ স্বয়ংক্রিয়ভাবে মুছে যাবে।"
            } else {
                "Keeps up to $maxLogsDigits logs per type (punch, audit & sync) within the last ${cfg.logRetentionDays} days. Whichever limit is hit first automatically removes older entries."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (canConfig) {
            OutlinedButton(
                onClick = { showLogCleanupConfirm = true },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cleanup_old_logs_button")
            ) {
                Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (isBn) "এখনই পুরনো লগ পরিষ্কার করুন ($logDaysDigits দিন / $maxLogsDigits টি)"
                    else "Clean Up Old Logs Now (${cfg.logRetentionDays}d / ${cfg.maxSavedLogs})"
                )
            }
        }

        HorizontalDivider(color = statusColors.borderSubtle)

        Text(
            text = if (isBn) {
                "নিষ্ক্রিয় বা $retentionDigits দিনের বেশি পুরনো মেয়াদোত্তীর্ণ বায়োমেট্রিক এনরোলমেন্ট ডেটা ডিভাইস থেকে স্থায়ীভাবে মুছে স্টোরেজ খালি রাখতে পারেন।"
            } else {
                "Remove biometric templates older than ${cfg.biometricRetentionDays} days for inactive or expired enrollments to keep local storage clean."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = { showPurgeConfirm = true },
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                if (isBn) "মেয়াদোত্তীর্ণ বায়োমেট্রিক মুছুন (>$retentionDigits দিন)"
                else "Purge Expired Biometric Templates (>${cfg.biometricRetentionDays}d)"
            )
        }
    }

    if (showLogCleanupConfirm) {
        ConfirmActionDialog(
            title = if (isBn) "পুরনো লগ পরিষ্কার করবেন?" else "Clean Up Old Logs?",
            body = if (isBn) {
                "$logDaysDigits দিনের পুরনো অথবা সর্বশেষ $maxLogsDigits টির বেশি পুরনো পাঞ্চ, অডিট ও সিঙ্ক লগ স্থায়ীভাবে মুছে ফেলা হবে।"
            } else {
                "Punch, audit, and sync logs older than ${cfg.logRetentionDays} days or beyond the newest ${cfg.maxSavedLogs} entries will be permanently removed."
            },
            confirmLabel = if (isBn) "পরিষ্কার করুন" else "Clean Up",
            accentColor = statusColors.warning,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            onConfirm = {
                viewModel.cleanupLogsNow()
                showLogCleanupConfirm = false
            },
            onDismiss = { showLogCleanupConfirm = false }
        )
    }

    if (showPurgeConfirm) {
        ConfirmActionDialog(
            title = strings.purgeExpiredConfirmTitle,
            body = strings.purgeExpiredConfirmBody,
            confirmLabel = strings.delete,
            accentColor = statusColors.danger,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            onConfirm = {
                viewModel.purgeExpiredEnrollments()
                showPurgeConfirm = false
            },
            onDismiss = { showPurgeConfirm = false }
        )
    }
}

@Composable
internal fun DeviceHealthCard(
    state: AdminUiState,
    isBn: Boolean,
    collapsible: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val statusColors = LocalTerminalStatusColors.current
    val h = state.deviceHealth ?: return

    val availRam = formatLocalizedNumber(h.availableMemoryMb, language)
    val totalRam = formatLocalizedNumber(h.totalMemoryMb, language)
    val freeStorage = formatLocalizedNumber(h.freeStorageMb, language)
    val mbUnit = if (isBn) "এমবি" else "MB"

    ExecutiveSectionCard(
        title = strings.deviceHealth,
        subtitle = h.deviceModel,
        icon = Icons.Filled.Smartphone,
        accent = statusColors.verified,
        summaryBadge = h.androidVersion,
        collapsible = collapsible,
        expanded = expanded,
        onToggleExpand = onToggleExpand
    ) {
        Text(
            text = "${if (isBn) "ডিভাইস" else "Device"}: ${h.deviceModel} • ${h.androidVersion}",
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            text = "${if (isBn) "র‍্যাম (উপলব্ধ/মোট)" else "RAM (Avail/Total)"}: $availRam / $totalRam $mbUnit",
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            text = "${if (isBn) "ফ্রি স্টোরেজ" else "Free Storage"}: $freeStorage $mbUnit • ${if (isBn) "ফ্রন্ট ক্যামেরা" else "Front camera"}: ${if (h.hasFrontCamera) (if (isBn) "আছে" else "Yes") else (if (isBn) "নেই" else "No")}",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
