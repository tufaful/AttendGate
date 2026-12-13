package com.example

import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.core.database.ShiftEntity
import com.example.domain.usecase.attendance.AttendancePolicy
import com.example.domain.usecase.attendance.AttendanceStateMachine
import com.example.domain.usecase.attendance.PunchDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AttendanceStateMachineTest {
    private val dhaka = ZoneId.of("Asia/Dhaka")
    private val policy = AttendancePolicy(
        organizationZoneId = dhaka,
        duplicateCooldownSeconds = 60,
        duplicateWindowSeconds = 180
    )

    private val dayShift = ShiftEntity(
        id = "shift-day",
        name = "Day Shift",
        startMinuteOfDay = 9 * 60,
        endMinuteOfDay = 18 * 60,
        isOvernight = false,
        graceMinutes = 15,
        earlyLeaveGraceMinutes = 10,
        breakEnabled = false,
        overtimeThresholdMinutes = 30,
        maxSessionHours = 16,
        isDefault = true,
        createdAtUtcMs = 0L
    )

    private val nightShift = ShiftEntity(
        id = "shift-night",
        name = "Night Shift",
        startMinuteOfDay = 22 * 60,
        endMinuteOfDay = 6 * 60,
        isOvernight = true,
        graceMinutes = 15,
        earlyLeaveGraceMinutes = 10,
        breakEnabled = false,
        overtimeThresholdMinutes = 30,
        maxSessionHours = 14,
        isDefault = false,
        createdAtUtcMs = 0L
    )

    private fun utc(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, min, sec, 0, dhaka).toInstant().toEpochMilli()

    private fun fakePunch(type: PunchEventType, tsMs: Long, date: String, terminalId: String = "T1") =
        PunchEventEntity(
            eventUuid = "u-$tsMs",
            idempotencyKey = "k-$tsMs",
            employeeId = "emp-1",
            employeeCodeSnapshot = "E001",
            employeeNameSnapshot = "Test Staff",
            departmentSnapshot = "Ops",
            terminalId = terminalId,
            eventType = type.name,
            verificationMethod = "FACE",
            verificationStatus = "VERIFIED_OFFLINE",
            livenessResult = "PASSED",
            captureTimestampUtcMs = tsMs,
            attendanceDateLocal = date,
            createdAtUtcMs = tsMs
        )

    @Test
    fun `first punch of day records IN with late detection`() {
        val ts = utc(2026, 5, 10, 9, 25)
        val result = AttendanceStateMachine.evaluateNextPunch("emp-1", "T1", ts, emptyList(), dayShift, policy)
        val rec = result as PunchDecision.Record
        assertEquals(PunchEventType.IN, rec.eventType)
        assertEquals(LocalDate.of(2026, 5, 10), rec.attendanceDateLocal)
        assertTrue(rec.isLate)
        assertEquals(25, rec.lateMinutes)
    }

    @Test
    fun `second punch after window records OUT and overtime`() {
        val inMs = utc(2026, 5, 10, 9, 5)
        val outMs = utc(2026, 5, 10, 18, 45)
        val result = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", outMs,
            listOf(fakePunch(PunchEventType.IN, inMs, "2026-05-10")),
            dayShift, policy
        )
        val rec = result as PunchDecision.Record
        assertEquals(PunchEventType.OUT, rec.eventType)
        assertFalse(rec.isEarlyLeave)
        assertEquals(45, rec.overtimeMinutes)
    }

    @Test
    fun `overnight shift OUT after midnight stays bound to previous business date`() {
        val inMs = utc(2026, 5, 10, 21, 55)
        val outMs = utc(2026, 5, 11, 6, 10)
        val result = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", outMs,
            listOf(fakePunch(PunchEventType.IN, inMs, "2026-05-10")),
            nightShift, policy
        )
        val rec = result as PunchDecision.Record
        assertEquals(PunchEventType.OUT, rec.eventType)
        assertEquals(LocalDate.of(2026, 5, 10), rec.attendanceDateLocal)
        assertFalse(rec.isEarlyLeave)
    }

    @Test
    fun `duplicate punch inside cooldown window is rejected with retryAfter`() {
        val inMs = utc(2026, 5, 10, 9, 0, 0)
        val dupMs = utc(2026, 5, 10, 9, 0, 25)
        val result = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", dupMs,
            listOf(fakePunch(PunchEventType.IN, inMs, "2026-05-10")),
            dayShift, policy
        )
        assertTrue(result is PunchDecision.DuplicateRejected)
        assertEquals(35, (result as PunchDecision.DuplicateRejected).retryAfterSeconds)
    }

    @Test
    fun `stale open session beyond max hours opens new IN and flags missing OUT`() {
        val staleIn = utc(2026, 5, 9, 9, 0)
        val nextDayIn = utc(2026, 5, 10, 9, 2)
        val result = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", nextDayIn,
            listOf(fakePunch(PunchEventType.IN, staleIn, "2026-05-09")),
            dayShift, policy
        )
        val rec = result as PunchDecision.Record
        assertEquals(PunchEventType.IN, rec.eventType)
        assertTrue(rec.missingPreviousOutFlag)
        assertEquals(LocalDate.of(2026, 5, 10), rec.attendanceDateLocal)
    }

    @Test
    fun `break enabled shift transitions IN to BREAK_OUT to BREAK_IN to OUT`() {
        val shiftWithBreak = dayShift.copy(breakEnabled = true, expectedBreakMinutes = 60)
        val p1 = fakePunch(PunchEventType.IN, utc(2026, 5, 10, 9, 0), "2026-05-10")
        val d2 = AttendanceStateMachine.evaluateNextPunch("emp-1", "T1", utc(2026, 5, 10, 13, 0), listOf(p1), shiftWithBreak, policy) as PunchDecision.Record
        assertEquals(PunchEventType.BREAK_OUT, d2.eventType)

        val p2 = fakePunch(PunchEventType.BREAK_OUT, utc(2026, 5, 10, 13, 0), "2026-05-10")
        val d3 = AttendanceStateMachine.evaluateNextPunch("emp-1", "T1", utc(2026, 5, 10, 14, 0), listOf(p2, p1), shiftWithBreak, policy) as PunchDecision.Record
        assertEquals(PunchEventType.BREAK_IN, d3.eventType)

        val p3 = fakePunch(PunchEventType.BREAK_IN, utc(2026, 5, 10, 14, 0), "2026-05-10")
        val d4 = AttendanceStateMachine.evaluateNextPunch("emp-1", "T1", utc(2026, 5, 10, 18, 0), listOf(p3, p2, p1), shiftWithBreak, policy) as PunchDecision.Record
        assertEquals(PunchEventType.OUT, d4.eventType)
    }

    @Test
    fun `early leave is recorded before grace threshold`() {
        val inMs = utc(2026, 5, 10, 9, 0)
        val earlyOutMs = utc(2026, 5, 10, 17, 20)
        val rec = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", earlyOutMs,
            listOf(fakePunch(PunchEventType.IN, inMs, "2026-05-10")),
            dayShift, policy
        ) as PunchDecision.Record
        assertTrue(rec.isEarlyLeave)
        assertEquals(40, rec.earlyLeaveMinutes)
    }
}
