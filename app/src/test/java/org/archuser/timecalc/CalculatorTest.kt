// SPDX-License-Identifier: GPL-3.0-or-later
package org.archuser.timecalc

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CalculatorTest {
    private val fixed = Clock.fixed(Instant.parse("2024-01-31T23:30:45Z"), ZoneOffset.UTC)
    private val utc = Calculator(fixed)
    private val newYork = ZoneId.of("America/New_York")

    @Test fun calendarUnitsAddAndSubtractInDateMode() {
        val cases = listOf(
            Triple(UnitOfTime.YEARS, "2025-01-31", "2023-01-31"),
            Triple(UnitOfTime.MONTHS, "2024-02-29", "2023-12-31"),
            Triple(UnitOfTime.WEEKS, "2024-02-07", "2024-01-24"),
            Triple(UnitOfTime.DAYS, "2024-02-01", "2024-01-30")
        )
        for ((unit, added, subtracted) in cases) {
            assertEquals(unit.name, date(added), calc(Mode.DATE, op(unit)))
            assertEquals(unit.name, date(subtracted), calc(Mode.DATE, op(unit, subtract = true)))
        }
    }

    @Test fun clockUnitsAddAndSubtractInTimeMode() {
        assertEquals(time("00:30:45", 1), calc(Mode.TIME, op(UnitOfTime.HOURS)))
        assertEquals(time("22:30:45"), calc(Mode.TIME, op(UnitOfTime.HOURS, subtract = true)))
        assertEquals(time("23:31:45"), calc(Mode.TIME, op(UnitOfTime.MINUTES)))
        assertEquals(time("23:29:45"), calc(Mode.TIME, op(UnitOfTime.MINUTES, subtract = true)))
        assertEquals(time("23:30:46"), calc(Mode.TIME, op(UnitOfTime.SECONDS)))
        assertEquals(time("23:30:44"), calc(Mode.TIME, op(UnitOfTime.SECONDS, subtract = true)))
    }

    @Test fun operationOrderChangesMonthAdjustment() {
        val month = op(UnitOfTime.MONTHS)
        val day = op(UnitOfTime.DAYS, subtract = true)
        assertEquals(date("2024-02-28"), calc(Mode.DATE, month, day))
        assertEquals(date("2024-02-29"), calc(Mode.DATE, day, month))
    }

    @Test fun javaTimeClampsEndOfMonthAndLeapDay() {
        assertEquals(date("2023-02-28"), calc(Mode.DATE, op(UnitOfTime.MONTHS), start = "2023-01-31T00:00"))
        assertEquals(date("2024-02-29"), calc(Mode.DATE, op(UnitOfTime.MONTHS), start = "2024-01-31T00:00"))
        assertEquals(date("2025-02-28"), calc(Mode.DATE, op(UnitOfTime.YEARS), start = "2024-02-29T00:00"))
        assertEquals(date("2000-02-29"), calc(Mode.DATE, op(UnitOfTime.DAYS), start = "2000-02-28T00:00"))
        assertEquals(date("1900-03-01"), calc(Mode.DATE, op(UnitOfTime.DAYS), start = "1900-02-28T00:00"))
    }

    @Test fun midnightCrossingsKeepSignedDayCount() {
        assertEquals(time("00:00:00", 1), calc(Mode.TIME, op(UnitOfTime.SECONDS), start = "2024-01-31T23:59:59"))
        assertEquals(time("23:59:59", -1), calc(Mode.TIME, op(UnitOfTime.SECONDS, subtract = true), start = "2024-01-31T00:00"))
        assertEquals(time("01:30:45", 4), calc(Mode.TIME, op(UnitOfTime.HOURS, "74")))
        assertEquals(time("21:30:45", -3), calc(Mode.TIME, op(UnitOfTime.HOURS, "74", subtract = true)))
        assertEquals(time("23:30:45", -1), calc(Mode.TIME, op(UnitOfTime.HOURS, "24", subtract = true)))
    }

    @Test fun combinedModeRunsMixedOperationsInSequence() {
        assertEquals(
            Result.DateTime(ZonedDateTime.parse("2024-02-15T02:15:45Z")),
            calc(Mode.DATE_TIME, op(UnitOfTime.WEEKS, "2"), op(UnitOfTime.HOURS, "3"), op(UnitOfTime.MINUTES, "15", true))
        )
    }

    @Test fun elapsedHoursSpringForwardAndFallBack() {
        assertEquals(
            "2024-03-10T03:30-04:00[America/New_York]",
            inNewYork("2024-03-10T01:30", op(UnitOfTime.HOURS)).toString()
        )
        assertEquals(
            "2024-11-03T01:30-05:00[America/New_York]",
            inNewYork("2024-11-03T01:30", op(UnitOfTime.HOURS)).toString()
        )
        assertEquals(
            "2024-11-03T01:30-04:00[America/New_York]",
            inNewYork("2024-11-03T02:30", op(UnitOfTime.HOURS, "2", true)).toString()
        )
    }

    @Test fun addingOneCalendarDayAndTwentyFourHoursDifferAtBothTransitions() {
        assertEquals(LocalTime.NOON, inNewYork("2024-03-09T12:00", op(UnitOfTime.DAYS)).toLocalTime())
        assertEquals(LocalTime.of(13, 0), inNewYork("2024-03-09T12:00", op(UnitOfTime.HOURS, "24")).toLocalTime())
        assertEquals(LocalTime.NOON, inNewYork("2024-11-02T12:00", op(UnitOfTime.DAYS)).toLocalTime())
        assertEquals(LocalTime.of(11, 0), inNewYork("2024-11-02T12:00", op(UnitOfTime.HOURS, "24")).toLocalTime())
    }

    @Test fun dynamicUsesInjectedClockAndCurrentZoneWhileStaticKeepsItsWallTime() {
        var zone: ZoneId = ZoneOffset.UTC
        val engine = Calculator(fixed) { zone }
        val dynamic = Calculation()
        val snapshot = dynamic.useDynamic(false, engine.now())
        zone = ZoneId.of("Asia/Tokyo")
        assertEquals(time("08:30:45"), engine.calculate(Mode.TIME, dynamic))
        assertEquals(time("23:30:45"), engine.calculate(Mode.TIME, snapshot))
        assertEquals(date("2024-02-01"), engine.calculate(Mode.DATE, dynamic))
        assertEquals(date("2024-01-31"), engine.calculate(Mode.DATE, snapshot))
        val restored = snapshot.useDynamic(true, engine.now()).useDynamic(false, engine.now())
        assertEquals(snapshot, restored)
        assertFalse(snapshot.dynamic)
    }

    @Test fun freezingTheSecondOccurrenceKeepsItsOffset() {
        val clock = Clock.fixed(Instant.parse("2024-11-03T06:30:00Z"), newYork)
        val engine = Calculator(clock)
        val frozen = Calculation().useDynamic(false, engine.now())
        assertEquals(engine.calculate(Mode.DATE_TIME, Calculation()), engine.calculate(Mode.DATE_TIME, frozen))
    }

    @Test fun nonexistentWallTimeResolvesOnlyForCombinedMode() {
        assertEquals(
            "2024-03-10T03:30-04:00[America/New_York]",
            inNewYork("2024-03-10T02:30").toString()
        )
        assertEquals(
            time("02:30"),
            Calculator(fixed) { newYork }.calculate(Mode.TIME, static("2024-03-10T02:30"))
        )
        assertEquals(
            date("2011-12-30"),
            Calculator(fixed) { ZoneId.of("Pacific/Apia") }.calculate(Mode.DATE, static("2011-12-30T00:00"))
        )
    }

    @Test fun invalidAndOverflowingStepsIdentifyTheResponsibleOperation() {
        for (value in listOf("", "-1", "+1", "1.5", "1e3", " 2", "9223372036854775808")) {
            val op = op(UnitOfTime.DAYS, value)
            val reason = if (value.isEmpty()) Result.Reason.MISSING else Result.Reason.INVALID_NUMBER
            assertEquals(value, Result.Invalid(op.id, reason), calc(Mode.DATE, op))
        }
        val hours = op(UnitOfTime.HOURS, Long.MAX_VALUE.toString())
        val days = op(UnitOfTime.DAYS, Long.MAX_VALUE.toString())
        val seconds = op(UnitOfTime.SECONDS, Long.MAX_VALUE.toString())
        assertEquals(Result.Invalid(hours.id, Result.Reason.OUT_OF_RANGE), calc(Mode.TIME, hours))
        assertEquals(Result.Invalid(days.id, Result.Reason.OUT_OF_RANGE), calc(Mode.DATE, days))
        assertEquals(Result.Invalid(hours.id, Result.Reason.OUT_OF_RANGE), calc(Mode.DATE_TIME, hours))
        assertEquals(Result.Invalid(seconds.id, Result.Reason.OUT_OF_RANGE), calc(Mode.TIME, seconds))
        assertEquals(Result.Invalid(days.id, Result.Reason.UNSUPPORTED_UNIT), calc(Mode.TIME, days))
        assertEquals(date("2024-02-02"), calc(Mode.DATE, op(UnitOfTime.DAYS, "٠٢")))
        assertEquals(date("2024-01-31"), calc(Mode.DATE, op(UnitOfTime.DAYS, "0", true)))
    }

    private fun calc(mode: Mode, vararg operations: Operation, start: String? = null): Result {
        val calculation = if (start == null) Calculation() else static(start)
        return utc.calculate(mode, calculation.copy(operations = operations.toList()))
    }

    private fun inNewYork(start: String, vararg operations: Operation): ZonedDateTime {
        val calculation = static(start).copy(operations = operations.toList())
        return (Calculator(fixed) { newYork }.calculate(Mode.DATE_TIME, calculation) as Result.DateTime).dateTime
    }

    private fun static(start: String) = Calculation(dynamic = false, staticStart = LocalDateTime.parse(start))
    private fun op(unit: UnitOfTime, magnitude: String = "1", subtract: Boolean = false) =
        Operation(unit, magnitude, subtract)

    private fun time(value: String, offset: Long = 0) = Result.Time(LocalTime.parse(value), offset)
    private fun date(value: String) = Result.Date(LocalDate.parse(value))
}
