// SPDX-License-Identifier: GPL-3.0-or-later
package org.archuser.timecalc

import android.content.Context
import androidx.lifecycle.ViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class CalculatorScreenState(
    val calculator: CalculatorState,
    val startingPoint: LocalDateTime,
    val result: Result
)

class CalculatorViewModel(context: Context) : ViewModel() {
    private val store = CalculationStore(context.applicationContext)
    private val engine = Calculator(Clock.systemUTC(), ZoneId::systemDefault)
    private val display = MutableStateFlow(screen(store.load()))
    val state = display.asStateFlow()

    fun refresh() = display.update { screen(it.calculator) }

    fun selectMode(mode: Mode) = change { copy(mode = mode) }

    fun selectDynamic(dynamic: Boolean) = edit { useDynamic(dynamic, engine.now()) }

    fun setDate(date: LocalDate) = edit {
        val local = staticStart ?: engine.now().toLocalDateTime()
        copy(staticStart = local.with(date), preferredOffset = null)
    }

    fun setTime(time: LocalTime) = edit {
        val local = staticStart ?: engine.now().toLocalDateTime()
        copy(staticStart = local.with(time), preferredOffset = null)
    }

    fun addOperation() = change {
        val unit = active.operations.lastOrNull()?.unit ?: when (mode) {
            Mode.DATE, Mode.DATE_TIME -> UnitOfTime.DAYS
            Mode.TIME -> UnitOfTime.HOURS
        }
        copy(calculations = calculations + (mode to active.copy(operations = active.operations + Operation(unit))))
    }

    fun updateOperation(operation: Operation) = edit {
        copy(operations = operations.map { if (it.id == operation.id) operation else it })
    }

    fun removeOperation(id: String) = edit { copy(operations = operations.filterNot { it.id == id }) }

    fun clearOperations() = edit { copy(operations = emptyList()) }

    private fun edit(transform: Calculation.() -> Calculation) =
        change { copy(calculations = calculations + (mode to active.transform())) }

    private fun change(transform: CalculatorState.() -> CalculatorState) {
        val updated = display.value.calculator.transform()
        store.save(updated)
        display.value = screen(updated)
    }

    private fun screen(state: CalculatorState): CalculatorScreenState {
        val now = engine.now()
        return CalculatorScreenState(
            state,
            state.active.startingPoint(now),
            engine.calculate(state.mode, state.active, now)
        )
    }
}

private class CalculationStore(context: Context) {
    private val preferences = context.getSharedPreferences("calculator", Context.MODE_PRIVATE)

    fun load(): CalculatorState {
        val data = preferences.getString("state", null) ?: return CalculatorState()
        return try {
            val root = JSONObject(data)
            val activeMode = Mode.valueOf(root.getString("mode"))
            val calculations = Mode.entries.mapNotNull { mode ->
                val value = root.optJSONObject(mode.name) ?: return@mapNotNull null
                val operations = value.getJSONArray("operations")
                mode to Calculation(
                    dynamic = value.getBoolean("dynamic"),
                    staticStart = value.optString("staticStart").takeIf { it.isNotEmpty() }?.let(LocalDateTime::parse),
                    preferredOffset = value.optString("preferredOffset").takeIf { it.isNotEmpty() }?.let(ZoneOffset::of),
                    operations = List(operations.length()) { index ->
                        val operation = operations.getJSONObject(index)
                        Operation(
                            UnitOfTime.valueOf(operation.getString("unit")),
                            operation.getString("magnitude"),
                            operation.getBoolean("subtract"),
                            operation.getString("id")
                        )
                    }
                )
            }.toMap()
            CalculatorState(activeMode, calculations)
        } catch (_: JSONException) {
            CalculatorState()
        } catch (_: IllegalArgumentException) {
            CalculatorState()
        } catch (_: java.time.DateTimeException) {
            CalculatorState()
        }
    }

    fun save(state: CalculatorState) {
        val root = JSONObject().put("mode", state.mode.name)
        state.calculations.forEach { (mode, calculation) ->
            val operations = JSONArray()
            calculation.operations.forEach { operation ->
                operations.put(
                    JSONObject()
                        .put("id", operation.id)
                        .put("unit", operation.unit.name)
                        .put("magnitude", operation.magnitude)
                        .put("subtract", operation.subtract)
                )
            }
            root.put(
                mode.name,
                JSONObject()
                    .put("dynamic", calculation.dynamic)
                    .put("staticStart", calculation.staticStart?.toString())
                    .put("preferredOffset", calculation.preferredOffset?.toString())
                    .put("operations", operations)
            )
        }
        preferences.edit().putString("state", root.toString()).apply()
    }
}
