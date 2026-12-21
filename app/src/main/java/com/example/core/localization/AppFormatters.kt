package com.example.core.localization

import java.util.Locale

fun formatLocalizedNumber(value: Number, language: AppLanguage): String {
    val raw = value.toString()
    return if (language == AppLanguage.BENGALI) toBengaliDigits(raw) else raw
}

fun formatLocalizedDecimal(value: Float, decimals: Int, language: AppLanguage): String {
    val raw = "%.${decimals}f".format(Locale.US, value)
    return if (language == AppLanguage.BENGALI) toBengaliDigits(raw) else raw
}

fun formatLocalizedHourMinute(hour: Int, minute: Int, language: AppLanguage): String {
    val raw = "%02d:%02d".format(Locale.US, hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    return if (language == AppLanguage.BENGALI) toBengaliDigits(raw) else raw
}

fun formatLocalizedDateText(isoDate: String, language: AppLanguage): String =
    if (language == AppLanguage.BENGALI) toBengaliDigits(isoDate) else isoDate

fun formatLocalizedPunchType(eventType: String, strings: AppStrings): String = when (eventType) {
    "IN" -> strings.checkIn
    "OUT" -> strings.checkOut
    "BREAK_OUT" -> strings.breakOut
    "BREAK_IN" -> strings.breakIn
    else -> eventType
}

fun formatLocalizedVerificationMethod(method: String, strings: AppStrings): String = when (method) {
    "FACE" -> strings.methodFace
    "FINGERPRINT" -> strings.methodFingerprint
    "PIN" -> strings.methodPin
    "QR" -> strings.methodQr
    "ADMIN_APPROVAL" -> strings.methodAdminApproval
    else -> method
}

fun formatLocalizedAdminRole(role: String, language: AppLanguage): String {
    val isBn = language == AppLanguage.BENGALI
    return when (role.uppercase(Locale.US)) {
        "SUPER_ADMIN" -> if (isBn) "সুপার অ্যাডমিন" else "Super Admin"
        "HR_ADMIN" -> if (isBn) "এইচআর অ্যাডমিন" else "HR Admin"
        "OPERATOR", "TERMINAL_OPERATOR" -> if (isBn) "অপারেটর" else "Operator"
        "AUDITOR", "VIEWER" -> if (isBn) "অডিটর" else "Auditor"
        else -> role.replace('_', ' ').lowercase(Locale.US)
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    }
}

fun formatLocalizedCorrectionStatus(status: String, language: AppLanguage): String {
    val isBn = language == AppLanguage.BENGALI
    return when (status.uppercase(Locale.US)) {
        "APPROVED" -> if (isBn) "অনুমোদিত" else "Approved"
        "REJECTED" -> if (isBn) "প্রত্যাখ্যাত" else "Rejected"
        "PENDING" -> if (isBn) "অপেক্ষমান" else "Pending"
        else -> status
    }
}

fun formatLocalizedActorType(actorType: String, language: AppLanguage): String {
    val isBn = language == AppLanguage.BENGALI
    return when (actorType.uppercase(Locale.US)) {
        "ADMIN" -> if (isBn) "অ্যাডমিন" else "Admin"
        "SYSTEM" -> if (isBn) "সিস্টেম" else "System"
        "EMPLOYEE" -> if (isBn) "কর্মচারী" else "Employee"
        "TERMINAL" -> if (isBn) "টার্মিনাল" else "Terminal"
        else -> actorType
    }
}

fun formatLocalizedMinutesBadge(prefixEn: String, prefixBn: String, minutes: Int, language: AppLanguage): String {
    val digits = formatLocalizedNumber(minutes, language)
    return if (language == AppLanguage.BENGALI) "$prefixBn +${digits} মি." else "$prefixEn +${minutes}m"
}
