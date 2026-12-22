// SPDX-License-Identifier: GPL-3.0-or-later
package org.archuser.timecalc

import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class Mode(val units: List<UnitOfTime>) {
    DATE(UnitOfTime.entries.take(4)),
    TIME(UnitOfTime.entries.drop(4)),
    DATE_TIME(UnitOfTime.entries)
}

enum class UnitOfTime(val chronoUnit: ChronoUnit) {
    YEARS(ChronoUnit.YEARS),
    MONTHS(ChronoUnit.MONTHS),
    WEEKS(ChronoUnit.WEEKS),
    DAYS(ChronoUnit.DAYS),
    HOURS(ChronoUnit.HOURS),
    MINUTES(ChronoUnit.MINUTES),
    SECONDS(ChronoUnit.SECONDS)
}

data class Operation(
    val unit: UnitOfTime,
    val magnitude: String = "",
    val subtract: Boolean = false,
    val id: String = UUID.randomUUID().toString()
) {
    fun amount(): Long? = magnitude
        .takeIf { value -> value.isNotEmpty() && value.all { it.isDigit() } }
        ?.toLongOrNull()
        ?.let { if (subtract) -it else it }
}

data class Calculation(
    val dynamic: Boolean = true,
    val staticStart: LocalDateTime? = null,
    val preferredOffset: ZoneOffset? = null,
    val operations: List<Operation> = emptyList()
) {
    fun startingPoint(now: ZonedDateTime): LocalDateTime =
        if (dynamic) now.toLocalDateTime() else staticStart ?: now.toLocalDateTime()

    fun useDynamic(dynamic: Boolean, now: ZonedDateTime): Calculation =
        if (dynamic || staticStart != null) copy(dynamic = dynamic)
        else copy(dynamic = false, staticStart = now.toLocalDateTime(), preferredOffset = now.offset)
}

data class CalculatorState(
    val mode: Mode = Mode.DATE,
    val calculations: Map<Mode, Calculation> = emptyMap()
) {
    val active: Calculation get() = calculations[mode] ?: Calculation()
}

sealed interface Result {
    data class Date(val date: LocalDate) : Result
    data class Time(val time: LocalTime, val dayOffset: Long) : Result
    data class DateTime(val dateTime: ZonedDateTime) : Result
    data class Invalid(val operationId: String, val reason: Reason) : Result

    enum class Reason { MISSING, INVALID_NUMBER, OUT_OF_RANGE, UNSUPPORTED_UNIT }
}

class Calculator(private val clock: Clock, private val zone: () -> ZoneId = { clock.zone }) {
    fun now(): ZonedDateTime = clock.instant().atZone(zone()).truncatedTo(ChronoUnit.SECONDS)

    fun calculate(mode: Mode, calculation: Calculation, now: ZonedDateTime = now()): Result {
        val start = calculation.startingPoint(now)
        var date = start.toLocalDate()
        var seconds = start.toLocalTime().toSecondOfDay().toLong()
        var dateTime = if (mode == Mode.DATE_TIME && !calculation.dynamic) {
            ZonedDateTime.ofLocal(start, now.zone, calculation.preferredOffset)
        } else {
            now
        }

        for (operation in calculation.operations) {
            val unit = operation.unit
            if (unit !in mode.units) return Result.Invalid(operation.id, Result.Reason.UNSUPPORTED_UNIT)
            val amount = operation.amount() ?: return Result.Invalid(
                operation.id,
                if (operation.magnitude.isEmpty()) Result.Reason.MISSING else Result.Reason.INVALID_NUMBER
            )
            try {
                when (mode) {
                    Mode.DATE -> date = date.plus(amount, unit.chronoUnit)
                    Mode.TIME -> seconds = Math.addExact(seconds, Math.multiplyExact(amount, unit.chronoUnit.duration.seconds))
                    Mode.DATE_TIME -> dateTime = dateTime.plus(amount, unit.chronoUnit)
                }
            } catch (_: ArithmeticException) {
                return Result.Invalid(operation.id, Result.Reason.OUT_OF_RANGE)
            } catch (_: DateTimeException) {
                return Result.Invalid(operation.id, Result.Reason.OUT_OF_RANGE)
            }
        }

        return when (mode) {
            Mode.DATE -> Result.Date(date)
            Mode.TIME -> Result.Time(
                LocalTime.ofSecondOfDay(Math.floorMod(seconds, 86_400L)),
                Math.floorDiv(seconds, 86_400L)
            )
            Mode.DATE_TIME -> Result.DateTime(dateTime)
        }
    }
}
