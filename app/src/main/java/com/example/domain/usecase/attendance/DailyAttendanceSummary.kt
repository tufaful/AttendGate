package com.example.domain.usecase.attendance

import com.example.core.database.EmployeeEntity
import com.example.core.database.EmploymentStatus
import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class DailyAttendanceStatus {
    PRESENT,
    LATE,
    MISSING_OUT,
    MISSING_IN,
    ABSENT
}

data class DailyAttendanceSummary(
    val attendanceDate: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val employeeNameBn: String,
    val department: String,
    val shiftName: String,
    val firstIn: PunchEventEntity?,
    val lastOut: PunchEventEntity?,
    val workedMinutes: Int,
    val isLate: Boolean,
    val lateMinutes: Int,
    val isEarlyLeave: Boolean,
    val earlyLeaveMinutes: Int,
    val overtimeMinutes: Int,
    val rawPunchCount: Int,
    val outUpdateCount: Int,
    val status: DailyAttendanceStatus,
    val inTerminalId: String,
    val outTerminalId: String
)

data class EffectivePunchIndex(
    val summaries: List<DailyAttendanceSummary>,
    val effectiveInUuids: Set<String>,
    val effectiveOutUuids: Set<String>,
    val supersededInUuids: Set<String>,
    val supersededOutUuids: Set<String>
) {
    fun isSuperseded(eventUuid: String): Boolean =
        eventUuid in supersededInUuids || eventUuid in supersededOutUuids

    fun isEffective(event: PunchEventEntity): Boolean = when (event.eventType) {
        PunchEventType.IN.name -> event.eventUuid in effectiveInUuids
        PunchEventType.OUT.name -> event.eventUuid in effectiveOutUuids
        else -> true
    }
}

/**
 * Pure First-IN / Last-OUT daily attendance aggregator over the immutable [PunchEventEntity] ledger.
 * Ensures earliest IN governs arrival/lateness and latest OUT governs departure/early-leave/overtime
 * without ever mutating raw captured punches.
 */
object DailyAttendanceAggregator {

    private const val MAX_ABSENCE_EXPANSION_DAYS = 90L

    fun index(punches: List<PunchEventEntity>): EffectivePunchIndex {
        val effectiveIns = mutableSetOf<String>()
        val effectiveOuts = mutableSetOf<String>()
        val supersededIns = mutableSetOf<String>()
        val supersededOuts = mutableSetOf<String>()
        val summaries = mutableListOf<DailyAttendanceSummary>()

        val grouped = punches.groupBy { it.employeeId to it.attendanceDateLocal }
        for ((_, dayEvents) in grouped) {
            val ordered = dayEvents.sortedBy { it.captureTimestampUtcMs }
            val ins = ordered.filter { it.eventType == PunchEventType.IN.name }
            val outs = ordered.filter { it.eventType == PunchEventType.OUT.name }
            val firstIn = ins.firstOrNull()
            val lastOut = outs.lastOrNull()

            firstIn?.let { effectiveIns += it.eventUuid }
            ins.drop(1).forEach { supersededIns += it.eventUuid }
            lastOut?.let { effectiveOuts += it.eventUuid }
            if (outs.size > 1) {
                outs.dropLast(1).forEach { supersededOuts += it.eventUuid }
            }

            val anchor = firstIn ?: lastOut ?: ordered.first()
            val workedMinutes = if (firstIn != null && lastOut != null && lastOut.captureTimestampUtcMs >= firstIn.captureTimestampUtcMs) {
                ((lastOut.captureTimestampUtcMs - firstIn.captureTimestampUtcMs) / 60_000L).toInt()
            } else {
                0
            }
            val isLate = firstIn?.isLate == true
            val lateMinutes = if (isLate) firstIn?.lateMinutes ?: 0 else 0
            val isEarlyLeave = lastOut?.isEarlyLeave == true
            val earlyLeaveMinutes = if (isEarlyLeave) lastOut?.earlyLeaveMinutes ?: 0 else 0
            val overtimeMinutes = lastOut?.overtimeMinutes ?: 0
            val outUpdateCount = (outs.size - 1).coerceAtLeast(0)

            val status = when {
                firstIn != null && lastOut != null -> if (isLate) DailyAttendanceStatus.LATE else DailyAttendanceStatus.PRESENT
                firstIn != null -> DailyAttendanceStatus.MISSING_OUT
                lastOut != null -> DailyAttendanceStatus.MISSING_IN
                else -> DailyAttendanceStatus.ABSENT
            }

            summaries += DailyAttendanceSummary(
                attendanceDate = anchor.attendanceDateLocal,
                employeeId = anchor.employeeId,
                employeeCode = anchor.employeeCodeSnapshot,
                employeeName = anchor.employeeNameSnapshot,
                employeeNameBn = anchor.employeeNameBnSnapshot,
                department = anchor.departmentSnapshot,
                shiftName = anchor.shiftNameSnapshot ?: "",
                firstIn = firstIn,
                lastOut = lastOut,
                workedMinutes = workedMinutes,
                isLate = isLate,
                lateMinutes = lateMinutes,
                isEarlyLeave = isEarlyLeave,
                earlyLeaveMinutes = earlyLeaveMinutes,
                overtimeMinutes = overtimeMinutes,
                rawPunchCount = ordered.size,
                outUpdateCount = outUpdateCount,
                status = status,
                inTerminalId = firstIn?.terminalId ?: "",
                outTerminalId = lastOut?.terminalId ?: ""
            )
        }

        summaries.sortWith(compareBy<DailyAttendanceSummary> { it.attendanceDate }.thenBy { it.employeeCode })
        return EffectivePunchIndex(
            summaries = summaries,
            effectiveInUuids = effectiveIns,
            effectiveOutUuids = effectiveOuts,
            supersededInUuids = supersededIns,
            supersededOutUuids = supersededOuts
        )
    }

    /**
     * Builds payroll-ready daily rows across [startDate]..[endDate], adding [DailyAttendanceStatus.ABSENT]
     * rows for active employees with no punches on a given date when the span is <= 90 days.
     */
    fun buildDailyGrid(
        startDate: String,
        endDate: String,
        employees: List<EmployeeEntity>,
        punches: List<PunchEventEntity>
    ): List<DailyAttendanceSummary> {
        val base = index(punches).summaries
        val start = runCatching { LocalDate.parse(startDate) }.getOrNull() ?: return base
        val end = runCatching { LocalDate.parse(endDate) }.getOrNull() ?: return base
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) > MAX_ABSENCE_EXPANSION_DAYS) {
            return base
        }

        val activeEmployees = employees.filter { it.status == EmploymentStatus.ACTIVE.name }
        val byKey = base.associateBy { it.employeeId to it.attendanceDate }
        val result = base.toMutableList()

        var cursor = start
        while (!cursor.isAfter(end)) {
            val dateStr = cursor.toString()
            for (emp in activeEmployees) {
                if ((emp.id to dateStr) !in byKey) {
                    result += DailyAttendanceSummary(
                        attendanceDate = dateStr,
                        employeeId = emp.id,
                        employeeCode = emp.employeeCode,
                        employeeName = emp.fullName,
                        employeeNameBn = emp.fullNameBn,
                        department = emp.departmentName,
                        shiftName = "",
                        firstIn = null,
                        lastOut = null,
                        workedMinutes = 0,
                        isLate = false,
                        lateMinutes = 0,
                        isEarlyLeave = false,
                        earlyLeaveMinutes = 0,
                        overtimeMinutes = 0,
                        rawPunchCount = 0,
                        outUpdateCount = 0,
                        status = DailyAttendanceStatus.ABSENT,
                        inTerminalId = "",
                        outTerminalId = ""
                    )
                }
            }
            cursor = cursor.plusDays(1)
        }
        result.sortWith(compareBy<DailyAttendanceSummary> { it.attendanceDate }.thenBy { it.employeeCode })
        return result
    }
}
