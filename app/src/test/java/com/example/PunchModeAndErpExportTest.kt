package com.example

import com.example.core.database.EmployeeEntity
import com.example.core.database.PunchEventEntity
import com.example.core.database.PunchEventType
import com.example.core.database.ShiftEntity
import com.example.core.database.TerminalPunchMode
import com.example.core.localization.AppLanguage
import com.example.domain.usecase.attendance.AttendancePolicy
import com.example.domain.usecase.attendance.AttendanceStateMachine
import com.example.domain.usecase.attendance.DailyAttendanceAggregator
import com.example.domain.usecase.attendance.DailyAttendanceStatus
import com.example.domain.usecase.attendance.DuplicateReason
import com.example.domain.usecase.attendance.PunchDecision
import com.example.feature.reports.ErpExportFormat
import com.example.feature.reports.ReportGenerator
import com.example.feature.reports.ReportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class PunchModeAndErpExportTest {
    private val dhaka = ZoneId.of("Asia/Dhaka")

    private val dayShift = ShiftEntity(
        id = "shift-day",
        name = "Day Shift",
        startMinuteOfDay = 9 * 60,
        endMinuteOfDay = 17 * 60,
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

    private fun punch(
        uuid: String,
        type: PunchEventType,
        tsMs: Long,
        date: String,
        terminalId: String = "T1",
        method: String = "FACE",
        empId: String = "emp-1",
        empCode: String = "E101",
        isLate: Boolean = false,
        lateMin: Int = 0,
        isEarly: Boolean = false,
        earlyMin: Int = 0,
        otMin: Int = 0
    ) = PunchEventEntity(
        eventUuid = uuid,
        idempotencyKey = "k-$uuid",
        employeeId = empId,
        employeeCodeSnapshot = empCode,
        employeeNameSnapshot = "Rahim Uddin",
        employeeNameBnSnapshot = "রহিম উদ্দিন",
        departmentSnapshot = "Production",
        terminalId = terminalId,
        eventType = type.name,
        verificationMethod = method,
        verificationStatus = "VERIFIED_OFFLINE",
        livenessResult = "PASSED",
        captureTimestampUtcMs = tsMs,
        attendanceDateLocal = date,
        shiftNameSnapshot = "Day Shift",
        isLate = isLate,
        lateMinutes = lateMin,
        isEarlyLeave = isEarly,
        earlyLeaveMinutes = earlyMin,
        overtimeMinutes = otMin,
        createdAtUtcMs = tsMs
    )

    private fun employee(id: String, code: String, name: String) = EmployeeEntity(
        id = id,
        employeeCode = code,
        fullName = name,
        departmentName = "Production",
        designationTitle = "Operator",
        joiningDate = "2025-01-01",
        qrSecretEncrypted = "enc",
        createdAtUtcMs = 0L,
        updatedAtUtcMs = 0L
    )

    @Test
    fun `auto mode rejects second punch before customizable min IN to OUT gap`() {
        val policy = AttendancePolicy(
            organizationZoneId = dhaka,
            duplicateCooldownSeconds = 60,
            duplicateWindowSeconds = 180,
            terminalPunchMode = TerminalPunchMode.AUTO,
            minInToOutGapMinutes = 45,
            firstInLastOutEnabled = true
        )
        val inMs = utc(2026, 6, 1, 9, 0)
        val tooEarlyMs = utc(2026, 6, 1, 9, 20)
        val decision = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", tooEarlyMs, listOf(punch("p1", PunchEventType.IN, inMs, "2026-06-01")), dayShift, policy
        ) as PunchDecision.DuplicateRejected

        assertEquals(DuplicateReason.MIN_OUT_GAP, decision.reason)
        assertEquals(25 * 60, decision.retryAfterSeconds)
    }

    @Test
    fun `auto mode allows OUT once min gap elapses or when gap is zero`() {
        val zeroGapPolicy = AttendancePolicy(
            organizationZoneId = dhaka,
            duplicateCooldownSeconds = 60,
            duplicateWindowSeconds = 180,
            terminalPunchMode = TerminalPunchMode.AUTO,
            minInToOutGapMinutes = 0
        )
        val inMs = utc(2026, 6, 1, 9, 0)
        val outMs = utc(2026, 6, 1, 9, 4)
        val rec = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", outMs, listOf(punch("p1", PunchEventType.IN, inMs, "2026-06-01")), dayShift, zeroGapPolicy
        ) as PunchDecision.Record
        assertEquals(PunchEventType.OUT, rec.eventType)
    }

    @Test
    fun `auto mode with First-IN Last-OUT updates OUT 5 minutes after accidental early OUT`() {
        val policy = AttendancePolicy(
            organizationZoneId = dhaka,
            duplicateCooldownSeconds = 60,
            duplicateWindowSeconds = 180,
            terminalPunchMode = TerminalPunchMode.AUTO,
            minInToOutGapMinutes = 30,
            firstInLastOutEnabled = true
        )
        val inP = punch("p1", PunchEventType.IN, utc(2026, 6, 1, 9, 0), "2026-06-01")
        val earlyOutMs = utc(2026, 6, 1, 16, 40)
        val earlyOutP = punch("p2", PunchEventType.OUT, earlyOutMs, "2026-06-01", isEarly = true, earlyMin = 20)
        val correctedOutMs = utc(2026, 6, 1, 17, 0)

        val rec = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", correctedOutMs, listOf(earlyOutP, inP), dayShift, policy
        ) as PunchDecision.Record

        assertEquals(PunchEventType.OUT, rec.eventType)
        assertEquals(earlyOutMs, rec.replacedPreviousOutUtcMs)
        assertFalse(rec.isEarlyLeave)
        assertEquals(0, rec.earlyLeaveMinutes)
        assertFalse(rec.missingPreviousInFlag)
    }

    @Test
    fun `auto mode with First-IN Last-OUT disabled allows opening second IN session`() {
        val policy = AttendancePolicy(
            organizationZoneId = dhaka,
            duplicateCooldownSeconds = 60,
            duplicateWindowSeconds = 180,
            terminalPunchMode = TerminalPunchMode.AUTO,
            minInToOutGapMinutes = 30,
            firstInLastOutEnabled = false
        )
        val inP = punch("p1", PunchEventType.IN, utc(2026, 6, 1, 9, 0), "2026-06-01")
        val outP = punch("p2", PunchEventType.OUT, utc(2026, 6, 1, 13, 0), "2026-06-01")
        val secondIn = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "T1", utc(2026, 6, 1, 14, 0), listOf(outP, inP), dayShift, policy
        ) as PunchDecision.Record

        assertEquals(PunchEventType.IN, secondIn.eventType)
        assertNull(secondIn.replacedPreviousOutUtcMs)
    }

    @Test
    fun `IN_ONLY records first IN and blocks repeat IN on same attendance date`() {
        val policy = AttendancePolicy(
            organizationZoneId = dhaka,
            duplicateCooldownSeconds = 60,
            terminalPunchMode = TerminalPunchMode.IN_ONLY,
            firstInLastOutEnabled = true
        )
        val firstMs = utc(2026, 6, 1, 8, 55)
        val first = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "GATE-IN", firstMs, emptyList(), dayShift, policy
        ) as PunchDecision.Record
        assertEquals(PunchEventType.IN, first.eventType)

        val repeat = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "GATE-IN", utc(2026, 6, 1, 12, 30),
            listOf(punch("p1", PunchEventType.IN, firstMs, "2026-06-01", terminalId = "GATE-IN")),
            dayShift, policy
        ) as PunchDecision.DuplicateRejected
        assertEquals(DuplicateReason.ALREADY_CHECKED_IN, repeat.reason)
        assertNull(repeat.retryAfterSeconds)
    }

    @Test
    fun `OUT_ONLY records flagged OUT without local IN and updates on later scan past cooldown`() {
        val policy = AttendancePolicy(
            organizationZoneId = dhaka,
            duplicateCooldownSeconds = 60,
            duplicateWindowSeconds = 180,
            terminalPunchMode = TerminalPunchMode.OUT_ONLY,
            firstInLastOutEnabled = true
        )
        val firstOutMs = utc(2026, 6, 1, 16, 55)
        val firstOut = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "GATE-OUT", firstOutMs, emptyList(), dayShift, policy
        ) as PunchDecision.Record
        assertEquals(PunchEventType.OUT, firstOut.eventType)
        assertTrue(firstOut.missingPreviousInFlag)
        assertNull(firstOut.replacedPreviousOutUtcMs)

        // 20 seconds later -> blocked by short cooldown
        val existing = listOf(punch("o1", PunchEventType.OUT, firstOutMs, "2026-06-01", terminalId = "GATE-OUT"))
        val tooSoon = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "GATE-OUT", utc(2026, 6, 1, 16, 55, 20), existing, dayShift, policy
        ) as PunchDecision.DuplicateRejected
        assertEquals(DuplicateReason.COOLDOWN, tooSoon.reason)

        // 5 minutes later -> updates OUT cleanly
        val updatedOutMs = utc(2026, 6, 1, 17, 0)
        val updated = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "GATE-OUT", updatedOutMs, existing, dayShift, policy
        ) as PunchDecision.Record
        assertEquals(PunchEventType.OUT, updated.eventType)
        assertEquals(firstOutMs, updated.replacedPreviousOutUtcMs)
        assertTrue(updated.missingPreviousInFlag)

        // When First-IN / Last-OUT is disabled, second OUT on OUT_ONLY is rejected
        val strictPolicy = policy.copy(firstInLastOutEnabled = false)
        val blocked = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "GATE-OUT", updatedOutMs, existing, dayShift, strictPolicy
        ) as PunchDecision.DuplicateRejected
        assertEquals(DuplicateReason.ALREADY_CHECKED_OUT, blocked.reason)
    }

    @Test
    fun `OUT_ONLY overnight shift binds early morning exit to previous business date`() {
        val policy = AttendancePolicy(organizationZoneId = dhaka, terminalPunchMode = TerminalPunchMode.OUT_ONLY)
        val morningExit = utc(2026, 6, 2, 5, 50)
        val rec = AttendanceStateMachine.evaluateNextPunch(
            "emp-1", "GATE-OUT", morningExit, emptyList(), nightShift, policy
        ) as PunchDecision.Record
        assertEquals(LocalDate.of(2026, 6, 1), rec.attendanceDateLocal)
        assertTrue(rec.missingPreviousInFlag)
    }

    @Test
    fun `aggregator and reports use First-IN Last-OUT without double counting OT or false exceptions`() {
        val emp1 = employee("emp-1", "E101", "Rahim Uddin")
        val emp2 = employee("emp-2", "E102", "Karim Mia")
        val pIn = punch("i1", PunchEventType.IN, utc(2026, 6, 1, 9, 20), "2026-06-01", terminalId = "GATE-IN", isLate = true, lateMin = 20)
        val pOutOld = punch("o1", PunchEventType.OUT, utc(2026, 6, 1, 17, 40), "2026-06-01", terminalId = "GATE-OUT", otMin = 40)
        val pOutNew = punch("o2", PunchEventType.OUT, utc(2026, 6, 1, 18, 0), "2026-06-01", terminalId = "GATE-OUT", method = "PIN", otMin = 60)
        val all = listOf(pOutNew, pOutOld, pIn)

        val idx = DailyAttendanceAggregator.index(all)
        assertEquals(1, idx.summaries.size)
        val summary = idx.summaries.first()
        assertEquals("i1", summary.firstIn?.eventUuid)
        assertEquals("o2", summary.lastOut?.eventUuid)
        assertEquals(1, summary.outUpdateCount)
        assertEquals(60, summary.overtimeMinutes)
        assertEquals(DailyAttendanceStatus.LATE, summary.status)
        assertTrue(idx.isSuperseded("o1"))
        assertFalse(idx.isSuperseded("o2"))

        val otRows = ReportGenerator.buildRows(ReportType.OVERTIME, "2026-06-01", "2026-06-01", listOf(emp1, emp2), all, dhaka, AppLanguage.ENGLISH)
        assertEquals(1, otRows.size)
        assertEquals("+60 min OT", otRows.first().metricB)

        val exceptionRows = ReportGenerator.buildRows(ReportType.EXCEPTIONS, "2026-06-01", "2026-06-01", listOf(emp1, emp2), all, dhaka, AppLanguage.ENGLISH)
        assertTrue("Updated OUT must not create a false Missing IN exception", exceptionRows.isEmpty())

        val dailyRows = ReportGenerator.buildRows(ReportType.DAILY, "2026-06-01", "2026-06-01", listOf(emp1, emp2), all, dhaka, AppLanguage.ENGLISH)
        assertEquals("SUPERSEDED", dailyRows.first { it.metricB.contains("Superseded") }.status)
    }

    @Test
    fun `ERP exports stay ASCII ISO-8601 under Bengali default locale with ZKTeco codes and BOM`() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("bn-BD"))
            val emp1 = employee("emp-1", "E101", "Rahim Uddin")
            val emp2 = employee("emp-2", "E102", "Karim Mia")
            val pIn = punch("i1", PunchEventType.IN, utc(2026, 6, 1, 9, 0, 5), "2026-06-01", terminalId = "GATE-IN", method = "FACE")
            val pOutOld = punch("o1", PunchEventType.OUT, utc(2026, 6, 1, 16, 55, 0), "2026-06-01", terminalId = "GATE-OUT", method = "QR")
            val pOutNew = punch("o2", PunchEventType.OUT, utc(2026, 6, 1, 17, 0, 12), "2026-06-01", terminalId = "GATE-OUT", method = "PIN")
            val punches = listOf(pIn, pOutOld, pOutNew)

            assertEquals("1_attlog.dat", ReportGenerator.suggestedErpFileName(ErpExportFormat.ZKTECO_DAT, "2026-06-01", "2026-06-01"))
            val dat = ReportGenerator.toZktecoAttLogBytes(punches, dhaka).toString(Charsets.UTF_8)
            val datLines = dat.split("\r\n").filter { it.isNotEmpty() }
            assertEquals(3, datLines.size)
            assertEquals("\tE101\t2026-06-01 09:00:05\t1\t0\t15\t0", datLines[0])
            assertEquals("\tE101\t2026-06-01 16:55:00\t1\t1\t4\t0", datLines[1])
            assertEquals("\tE101\t2026-06-01 17:00:12\t1\t1\t2\t0", datLines[2])

            val rawCsv = ReportGenerator.toErpRawPunchesCsvBytes(punches, dhaka).toString(Charsets.UTF_8)
            assertTrue(rawCsv.startsWith("\uFEFFevent_uuid,idempotency_key,employee_code,"))
            val rawLines = rawCsv.trim().lines()
            assertEquals(4, rawLines.size)
            assertTrue(rawLines[2].contains("\"o1\"") && rawLines[2].contains("\"false\""))
            assertTrue(rawLines[3].contains("\"o2\"") && rawLines[3].contains("\"true\""))

            val summaryCsv = ReportGenerator.toErpDailySummaryCsvBytes("2026-06-01", "2026-06-01", listOf(emp1, emp2), punches, dhaka).toString(Charsets.UTF_8)
            assertTrue(summaryCsv.startsWith("\uFEFFattendance_date,employee_code,"))
            val sumLines = summaryCsv.trim().lines()
            assertEquals(3, sumLines.size) // header + E101 PRESENT + E102 ABSENT
            assertNotNull(sumLines.firstOrNull { it.contains("\"E101\"") && it.contains("\"09:00:05\"") && it.contains("\"17:00:12\"") && it.contains("\"PRESENT\"") && it.contains("\"GATE-IN\"") && it.contains("\"GATE-OUT\"") })
            assertNotNull(sumLines.firstOrNull { it.contains("\"E102\"") && it.contains("\"ABSENT\"") })
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
