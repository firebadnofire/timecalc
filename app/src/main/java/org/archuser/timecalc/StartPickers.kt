// SPDX-License-Identifier: GPL-3.0-or-later
package org.archuser.timecalc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartDateDialog(initial: LocalDate, dismiss: () -> Unit, confirm: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = 1..9999
    )
    DatePickerDialog(
        onDismissRequest = dismiss,
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { confirm(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) }
                },
                enabled = state.selectedDateMillis != null
            ) { Text(stringResource(R.string.done)) }
        }
    ) {
        DatePicker(state, modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartTimeDialog(initial: LocalTime, use24Hour: Boolean, dismiss: () -> Unit, confirm: (LocalTime) -> Unit) {
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val state = rememberTimePickerState(initial.hour, initial.minute, use24Hour)
    var input by rememberSaveable { mutableStateOf(windowHeight < 540.dp || density.fontScale > 1.25f) }
    var seconds by rememberSaveable { mutableStateOf(initial.second.toString().padStart(2, '0')) }
    val selectedSeconds = seconds
        .takeIf { it.length in 1..2 && it.all(Char::isDigit) }
        ?.toIntOrNull()?.takeIf { it in 0..59 }

    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.imePadding().padding(16.dp).widthIn(max = 392.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.choose_time), style = MaterialTheme.typography.titleLarge)
                if (input) TimeInput(state) else TimePicker(state)
                OutlinedTextField(
                    value = seconds,
                    onValueChange = { seconds = it },
                    label = { Text(stringResource(R.string.seconds)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = selectedSeconds == null,
                    supportingText = if (selectedSeconds == null) {
                        { Text(stringResource(R.string.invalid_seconds)) }
                    } else null
                )
                TextButton(onClick = { input = !input }) {
                    Text(stringResource(if (input) R.string.use_clock else R.string.type_time))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(
                        enabled = selectedSeconds != null,
                        onClick = { selectedSeconds?.let { confirm(LocalTime.of(state.hour, state.minute, it)) } }
                    ) { Text(stringResource(R.string.done)) }
                }
            }
        }
    }
}
