package com.example.domain.usecase.attendance

import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.max

enum class DuplicateReason {
    COOLDOWN,
    MIN_OUT_GAP,
    ALREADY_CHECKED_IN,
    ALREADY_CHECKED_OUT
}

data class AttendancePolicy(
    val organizationZoneId: ZoneId = ZoneId.of("Asia/Dhaka"),
    val duplicateCooldownSeconds: Int = 60,
    val duplicateWindowSeconds: Int = 180,
    val terminalPunchMode: TerminalPunchMode = TerminalPunchMode.AUTO,
    val minInToOutGapMinutes: Int = 30,
    val firstInLastOutEnabled: Boolean = true
)

sealed interface PunchDecision {
    data class Record(
        val eventType: PunchEventType,
        val attendanceDateLocal: LocalDate,
        val idempotencyKey: String,
        val isLate: Boolean,
        val lateMinutes: Int,
        val isEarlyLeave: Boolean,
        val earlyLeaveMinutes: Int,
        val overtimeMinutes: Int,
        val missingPreviousOutFlag: Boolean,
        val missingPreviousInFlag: Boolean = false,
        val replacedPreviousOutUtcMs: Long? = null
    ) : PunchDecision

    data class DuplicateRejected(
        val previousEventType: PunchEventType,
        val previousTimestampUtcMs: Long,
        val retryAfterSeconds: Int?,
        val reason: DuplicateReason = DuplicateReason.COOLDOWN
    ) : PunchDecision
}

/**
 * Deterministic, shift-aware attendance state machine supporting:
 * - Per-terminal punch direction locking ([TerminalPunchMode.AUTO], [TerminalPunchMode.IN_ONLY], [TerminalPunchMode.OUT_ONLY])
 * - Customizable minimum IN-to-OUT gap protection in AUTO mode
 * - First-IN / Last-OUT behavior backed by an immutable raw punch ledger
 *
 * All timestamps are passed as UTC epoch milliseconds and converted into the configured
 * organization timezone strictly for shift boundary and attendance-date calculation.
 */
object AttendanceStateMachine {

    fun evaluateNextPunch(
        employeeId: String,
        terminalId: String,
        captureTimestampUtcMs: Long,
        recentPunchesDescending: List<PunchEventEntity>,
        shift: ShiftEntity?,
        policy: AttendancePolicy
    ): PunchDecision {
        val zone = policy.organizationZoneId
        val nowZdt = Instant.ofEpochMilli(captureTimestampUtcMs).atZone(zone)
        val eligiblePunches = recentPunchesDescending.filter { it.captureTimestampUtcMs <= captureTimestampUtcMs }
        val latest = eligiblePunches.firstOrNull()
        val latestType = latest?.let { parsePunchType(it.eventType) }
        val elapsedSeconds = latest?.let { (captureTimestampUtcMs - it.captureTimestampUtcMs) / 1000L } ?: Long.MAX_VALUE

        // 1. Hard short cooldown protection across all modes to prevent instant double-scans
        if (latest != null && latestType != null && elapsedSeconds in 0 until policy.duplicateCooldownSeconds) {
            return PunchDecision.DuplicateRejected(
                previousEventType = latestType,
                previousTimestampUtcMs = latest.captureTimestampUtcMs,
                retryAfterSeconds = (policy.duplicateCooldownSeconds - elapsedSeconds).toInt().coerceAtLeast(1),
                reason = DuplicateReason.COOLDOWN
            )
        }

        val maxSessionHours = (shift?.maxSessionHours ?: 16).toLong()
        val hoursSinceLatest = latest?.let {
            Duration.between(Instant.ofEpochMilli(it.captureTimestampUtcMs), nowZdt.toInstant()).toHours()
        } ?: Long.MAX_VALUE

        val isLatestOpenType = latestType == PunchEventType.IN ||
            latestType == PunchEventType.BREAK_OUT ||
            latestType == PunchEventType.BREAK_IN

        val sessionOpen = latest != null && isLatestOpenType && hoursSinceLatest < maxSessionHours
        val staleMissingPreviousOut = latest != null && isLatestOpenType && hoursSinceLatest >= maxSessionHours
        val candidateDate = resolveAttendanceDateForCheckIn(nowZdt, shift, zone)

        val nextType: PunchEventType
        val attendanceDate: LocalDate
        var missingPreviousOut = false
        var missingPreviousIn = false
        var replacedPreviousOutUtcMs: Long? = null

        // 2. Apply terminal punch direction mode and First-IN / Last-OUT rules
        when (policy.terminalPunchMode) {
            TerminalPunchMode.IN_ONLY -> {
                attendanceDate = candidateDate
                val existingIn = eligiblePunches.firstOrNull {
                    it.attendanceDateLocal == attendanceDate.toString() &&
                        it.eventType == PunchEventType.IN.name
                }
                if (existingIn != null) {
                    return PunchDecision.DuplicateRejected(
                        previousEventType = PunchEventType.IN,
                        previousTimestampUtcMs = existingIn.captureTimestampUtcMs,
                        retryAfterSeconds = null,
                        reason = DuplicateReason.ALREADY_CHECKED_IN
                    )
                }
                nextType = PunchEventType.IN
                missingPreviousOut = staleMissingPreviousOut
            }

            TerminalPunchMode.OUT_ONLY -> {
                attendanceDate = when {
                    sessionOpen && latest != null -> parseDateOrFallback(latest.attendanceDateLocal, candidateDate)
                    latest != null && latestType == PunchEventType.OUT && latest.attendanceDateLocal == candidateDate.toString() -> candidateDate
                    else -> candidateDate
                }
                val dateKey = attendanceDate.toString()
                val latestForDate = eligiblePunches.firstOrNull { it.attendanceDateLocal == dateKey }
                val latestOutForDate = latestForDate?.takeIf { parsePunchType(it.eventType) == PunchEventType.OUT }
                val hasInForDate = eligiblePunches.any {
                    it.attendanceDateLocal == dateKey &&
                        (it.eventType == PunchEventType.IN.name || it.eventType == PunchEventType.BREAK_IN.name)
                }
                if (latestOutForDate != null) {
                    if (policy.firstInLastOutEnabled) {
                        // Allow Last-OUT correction once the short cooldown has elapsed
                        replacedPreviousOutUtcMs = latestOutForDate.captureTimestampUtcMs
                        missingPreviousIn = !hasInForDate
                    } else {
                        return PunchDecision.DuplicateRejected(
                            previousEventType = PunchEventType.OUT,
                            previousTimestampUtcMs = latestOutForDate.captureTimestampUtcMs,
                            retryAfterSeconds = null,
                            reason = DuplicateReason.ALREADY_CHECKED_OUT
                        )
                    }
                } else {
                    missingPreviousIn = !sessionOpen && !hasInForDate
                }
                nextType = PunchEventType.OUT
            }

            TerminalPunchMode.AUTO -> {
                val isSameDayPostOut = !sessionOpen &&
                    latest != null &&
                    latestType == PunchEventType.OUT &&
                    latest.attendanceDateLocal == candidateDate.toString()

                if (isSameDayPostOut && policy.firstInLastOutEnabled) {
                    // Under First-IN / Last-OUT, re-punching after OUT on the same attendance date
                    // updates the effective OUT time instead of opening an unintended second IN.
                    nextType = PunchEventType.OUT
                    attendanceDate = candidateDate
                    replacedPreviousOutUtcMs = latest!!.captureTimestampUtcMs
                } else {
                    val minGapSeconds = policy.minInToOutGapMinutes.coerceIn(0, 720).toLong() * 60L
                    if (sessionOpen && latest != null && latestType == PunchEventType.IN && minGapSeconds > 0L && elapsedSeconds in 0 until minGapSeconds) {
                        return PunchDecision.DuplicateRejected(
                            previousEventType = PunchEventType.IN,
                            previousTimestampUtcMs = latest.captureTimestampUtcMs,
                            retryAfterSeconds = (minGapSeconds - elapsedSeconds).toInt().coerceAtLeast(1),
                            reason = DuplicateReason.MIN_OUT_GAP
                        )
                    }
                    val effectiveWindow = max(policy.duplicateCooldownSeconds, policy.duplicateWindowSeconds).toLong()
                    if (latest != null && latestType != null && elapsedSeconds in 0 until effectiveWindow && latest.terminalId == terminalId) {
                        return PunchDecision.DuplicateRejected(
                            previousEventType = latestType,
                            previousTimestampUtcMs = latest.captureTimestampUtcMs,
                            retryAfterSeconds = (effectiveWindow - elapsedSeconds).toInt().coerceAtLeast(1),
                            reason = DuplicateReason.COOLDOWN
                        )
                    }
                    nextType = when {
                        !sessionOpen -> PunchEventType.IN
                        latestType == PunchEventType.BREAK_OUT -> PunchEventType.BREAK_IN
                        latestType == PunchEventType.IN && shift?.breakEnabled == true -> {
                            val existingBreaksToday = eligiblePunches.count {
                                it.attendanceDateLocal == latest!!.attendanceDateLocal &&
                                    it.eventType == PunchEventType.BREAK_OUT.name
                            }
                            val shiftEndZdt = computeShiftWindow(
                                parseDateOrFallback(latest!!.attendanceDateLocal, candidateDate),
                                shift,
                                zone
                            ).second
                            val minutesUntilShiftEnd = Duration.between(nowZdt, shiftEndZdt).toMinutes()
                            if (existingBreaksToday == 0 && minutesUntilShiftEnd > (shift.expectedBreakMinutes + 45)) {
                                PunchEventType.BREAK_OUT
                            } else {
                                PunchEventType.OUT
                            }
                        }
                        else -> PunchEventType.OUT
                    }
                    attendanceDate = if (sessionOpen && latest != null) {
                        parseDateOrFallback(latest.attendanceDateLocal, candidateDate)
                    } else {
                        candidateDate
                    }
                    missingPreviousOut = staleMissingPreviousOut
                }
            }
        }

        // 3. Compute late arrival, early leave, and overtime metrics when a shift is assigned
        var isLate = false
        var lateMinutes = 0
        var isEarlyLeave = false
        var earlyLeaveMinutes = 0
        var overtimeMinutes = 0

        if (shift != null) {
            val (shiftStart, shiftEnd) = computeShiftWindow(attendanceDate, shift, zone)
            val alreadyCheckedInForDate = eligiblePunches.any {
                it.attendanceDateLocal == attendanceDate.toString() && it.eventType == PunchEventType.IN.name
            }
            if (nextType == PunchEventType.IN && !alreadyCheckedInForDate) {
                val diffMin = Duration.between(shiftStart, nowZdt).toMinutes().toInt()
                if (diffMin > shift.graceMinutes) {
                    isLate = true
                    lateMinutes = diffMin
                }
            } else if (nextType == PunchEventType.OUT) {
                val diffFromEnd = Duration.between(shiftEnd, nowZdt).toMinutes().toInt()
                if (diffFromEnd < -shift.earlyLeaveGraceMinutes) {
                    isEarlyLeave = true
                    earlyLeaveMinutes = -diffFromEnd
                } else if (diffFromEnd >= shift.overtimeThresholdMinutes) {
                    overtimeMinutes = diffFromEnd
                }
            }
        }

        val bucketSeconds = policy.duplicateCooldownSeconds.coerceAtLeast(10).toLong()
        val timeBucket = (captureTimestampUtcMs / 1000L) / bucketSeconds
        val idempotencyKey = "${employeeId}_${terminalId}_${nextType.name}_$timeBucket"

        return PunchDecision.Record(
            eventType = nextType,
            attendanceDateLocal = attendanceDate,
            idempotencyKey = idempotencyKey,
            isLate = isLate,
            lateMinutes = lateMinutes,
            isEarlyLeave = isEarlyLeave,
            earlyLeaveMinutes = earlyLeaveMinutes,
            overtimeMinutes = overtimeMinutes,
            missingPreviousOutFlag = missingPreviousOut,
            missingPreviousInFlag = missingPreviousIn,
            replacedPreviousOutUtcMs = replacedPreviousOutUtcMs
        )
    }

    fun resolveAttendanceDateForCheckIn(
        nowZdt: ZonedDateTime,
        shift: ShiftEntity?,
        zone: ZoneId
    ): LocalDate {
        if (shift == null || !shift.isOvernight) return nowZdt.toLocalDate()
        val endTime = LocalTime.of(shift.endMinuteOfDay / 60, shift.endMinuteOfDay % 60)
        // If an employee clocks in/out slightly after midnight during an overnight shift window
        // (e.g., 00:30 or 05:55 for a 22:00–06:00 shift), bind the punch to the previous calendar date.
        val prevDate = nowZdt.toLocalDate().minusDays(1)
        val prevEnd = ZonedDateTime.of(LocalDateTime.of(nowZdt.toLocalDate(), endTime), zone)
        return if (nowZdt.isBefore(prevEnd)) prevDate else nowZdt.toLocalDate()
    }

    fun computeShiftWindow(
        attendanceDate: LocalDate,
        shift: ShiftEntity,
        zone: ZoneId
    ): Pair<ZonedDateTime, ZonedDateTime> {
        val startTime = LocalTime.of(shift.startMinuteOfDay / 60, shift.startMinuteOfDay % 60)
        val endTime = LocalTime.of(shift.endMinuteOfDay / 60, shift.endMinuteOfDay % 60)
        val start = ZonedDateTime.of(attendanceDate, startTime, zone)
        val endDate = if (shift.isOvernight || shift.endMinuteOfDay <= shift.startMinuteOfDay) {
            attendanceDate.plusDays(1)
        } else {
            attendanceDate
        }
        val end = ZonedDateTime.of(endDate, endTime, zone)
        return start to end
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val safe = minuteOfDay.coerceIn(0, 1439)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }

    private fun parseDateOrFallback(raw: String, fallback: LocalDate): LocalDate =
        runCatching { LocalDate.parse(raw) }.getOrDefault(fallback)

    private fun parsePunchType(raw: String): PunchEventType =
        runCatching { PunchEventType.valueOf(raw) }.getOrDefault(PunchEventType.IN)
}
