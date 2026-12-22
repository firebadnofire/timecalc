// SPDX-License-Identifier: GPL-3.0-or-later
package org.archuser.timecalc

import android.content.ClipData
import android.content.ClipboardManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

private enum class DialogType { DATE, TIME, ABOUT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculatorScreen(state: CalculatorScreenState, model: CalculatorViewModel) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val locale = config.locales[0]
    val use24Hour = is24HourFormat()
    val dateFormat = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).withDecimalStyle(DecimalStyle.of(locale))
    }
    val calendarFormat = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).withDecimalStyle(DecimalStyle.of(locale))
    }
    val weekdayFormat = remember(locale) { DateTimeFormatter.ofPattern("EEEE", locale) }
    val offsetFormat = remember(locale) { DateTimeFormatter.ofPattern("OOOO", locale) }
    val timeFormat = remember(locale, use24Hour) {
        val pattern = DateFormat.getBestDateTimePattern(locale, if (use24Hour) "Hms" else "hms")
        DateTimeFormatter.ofPattern(pattern, locale).withDecimalStyle(DecimalStyle.of(locale))
    }
    val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val mode = state.calculator.mode
    val calculation = state.calculator.active
    val operations = calculation.operations
    var dialog by rememberSaveable { mutableStateOf<DialogType?>(null) }
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.copied)
    val copyLabel = stringResource(R.string.result)
    var scrollToOperation by remember { mutableStateOf(false) }

    LaunchedEffect(operations.size) {
        if (scrollToOperation) {
            // Four items precede the operation rows. Keep the new row and add action in view.
            list.animateScrollToItem(4 + operations.size)
            scrollToOperation = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { dialog = DialogType.ABOUT }) {
                        AppIcon(R.drawable.ic_info, stringResource(R.string.about))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.imePadding()
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = list,
                modifier = Modifier.widthIn(max = 600.dp).fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Choices(Mode.entries.map { stringResource(it.label) }, mode.ordinal) { index ->
                        focus.clearFocus()
                        model.selectMode(Mode.entries[index])
                    }
                }
                item {
                    val result = when (val value = state.result) {
                        is Result.Date -> DisplayResult(
                            value.date.format(calendarFormat),
                            value.date.format(weekdayFormat),
                            copyText = value.date.format(dateFormat)
                        )
                        is Result.Time -> DisplayResult(
                            value.time.format(timeFormat),
                            dayOffsetLabel(value.dayOffset, numbers)
                        )
                        is Result.DateTime -> DisplayResult(
                            value.dateTime.format(timeFormat),
                            value.dateTime.format(dateFormat),
                            value.dateTime.format(offsetFormat)
                        )
                        is Result.Invalid -> {
                            val number = operations.indexOfFirst { it.id == value.operationId } + 1
                            val label = if (value.reason == Result.Reason.MISSING) R.string.result_pending
                            else R.string.result_invalid
                            DisplayResult(stringResource(label, number), valid = false)
                        }
                    }
                    ResultCard(result) {
                        focus.clearFocus()
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard.setPrimaryClip(ClipData.newPlainText(copyLabel, result.asText()))
                        if (Build.VERSION.SDK_INT < 33) scope.launch { snackbar.showSnackbar(copied) }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionTitle(stringResource(R.string.starting_point))
                        Choices(
                            listOf(stringResource(R.string.dynamic), stringResource(R.string.static_start)),
                            if (calculation.dynamic) 0 else 1
                        ) { index ->
                            focus.clearFocus()
                            model.selectDynamic(index == 0)
                        }

                        val start = state.startingPoint
                        val date = start.format(dateFormat)
                        val time = start.format(timeFormat)
                        if (calculation.dynamic) {
                            val label = when (mode) {
                                Mode.DATE -> date
                                Mode.TIME -> time
                                Mode.DATE_TIME -> listOf(date, time).joinToString(" · ")
                            }
                            Text(label, Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            if (mode != Mode.TIME) {
                                StartButton(date, R.drawable.ic_date, R.string.choose_date) {
                                    focus.clearFocus()
                                    dialog = DialogType.DATE
                                }
                            }
                            if (mode != Mode.DATE) {
                                StartButton(time, R.drawable.ic_time, R.string.choose_time) {
                                    focus.clearFocus()
                                    dialog = DialogType.TIME
                                }
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.operations)) }
                        if (operations.isNotEmpty()) {
                            TextButton(onClick = {
                                focus.clearFocus()
                                model.clearOperations()
                            }) { Text(stringResource(R.string.clear)) }
                        }
                    }
                }
                itemsIndexed(operations, key = { _, operation -> operation.id }) { index, operation ->
                    val error = (state.result as? Result.Invalid)?.takeIf { it.operationId == operation.id }?.reason
                    OperationRow(
                        operation = operation,
                        mode = mode,
                        index = index + 1,
                        error = error,
                        numbers = numbers,
                        onEdit = model::updateOperation,
                        onRemove = {
                            focus.clearFocus()
                            model.removeOperation(operation.id)
                        }
                    )
                }
                item {
                    Button(
                        onClick = {
                            scrollToOperation = true
                            model.addOperation()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AppIcon(R.drawable.ic_add)
                        Text(stringResource(R.string.add_operation), Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }

    when (dialog) {
        DialogType.DATE -> StartDateDialog(
            calculation.staticStart?.toLocalDate() ?: state.startingPoint.toLocalDate(),
            dismiss = { dialog = null },
            confirm = { date ->
                model.setDate(date)
                dialog = null
            }
        )
        DialogType.TIME -> StartTimeDialog(
            calculation.staticStart?.toLocalTime() ?: state.startingPoint.toLocalTime(),
            use24Hour,
            dismiss = { dialog = null },
            confirm = { time ->
                model.setTime(time)
                dialog = null
            }
        )
        DialogType.ABOUT -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.about)) },
            text = { Text(stringResource(R.string.about_message, BuildConfig.VERSION_NAME)) },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.close)) } }
        )
        null -> Unit
    }
}

private data class DisplayResult(
    val main: String,
    val detail: String? = null,
    val offset: String? = null,
    val valid: Boolean = true,
    val copyText: String? = null
) {
    fun asText(): String = copyText ?: listOfNotNull(main, detail, offset).joinToString(" · ")
}

@Composable
private fun is24HourFormat(): Boolean {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var use24Hour by remember(context, configuration) { mutableStateOf(DateFormat.is24HourFormat(context)) }
    DisposableEffect(context, configuration) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                use24Hour = DateFormat.is24HourFormat(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.TIME_12_24), false, observer
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return use24Hour
}

@Composable
private fun ResultCard(result: DisplayResult, onCopy: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, top = 6.dp, end = 12.dp, bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.result),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge
                )
                IconButton(onClick = onCopy, enabled = result.valid) {
                    AppIcon(R.drawable.ic_copy, stringResource(R.string.copy_result))
                }
            }
            Text(
                result.main,
                Modifier.padding(end = 8.dp),
                style = if (result.valid) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall
            )
            result.detail?.let {
                Text(it, Modifier.padding(top = 5.dp, end = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
            result.offset?.let {
                Text(it, Modifier.padding(top = 3.dp, end = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choices(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        labels.forEachIndexed { index, label ->
            SegmentedButton(
                selected = selected == index,
                onClick = { onSelect(index) },
                shape = SegmentedButtonDefaults.itemShape(index, labels.size),
                modifier = Modifier.fillMaxHeight(),
                icon = {}
            ) {
                Text(label, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun StartButton(label: String, icon: Int, description: Int, onClick: () -> Unit) {
    val action = stringResource(description)
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = action }
    ) {
        AppIcon(icon)
        Text(label, Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun OperationRow(
    operation: Operation,
    mode: Mode,
    index: Int,
    error: Result.Reason?,
    numbers: NumberFormat,
    onEdit: (Operation) -> Unit,
    onRemove: () -> Unit
) {
    val focus = LocalFocusManager.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val narrow = maxWidth < 292.dp || LocalDensity.current.fontScale > 1.25f
                val amount: @Composable (Modifier) -> Unit = { modifier ->
                    val label = stringResource(R.string.amount_for_operation, index)
                    OutlinedTextField(
                        value = operation.magnitude,
                        onValueChange = { onEdit(operation.copy(magnitude = it)) },
                        modifier = modifier.semantics { contentDescription = label },
                        label = { Text(stringResource(R.string.amount)) },
                        isError = error != null && error != Result.Reason.MISSING,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() })
                    )
                }
                val unit: @Composable () -> Unit = { UnitSelector(operation, mode, index, onEdit) }
                val remove: @Composable () -> Unit = {
                    IconButton(onClick = onRemove) {
                        AppIcon(R.drawable.ic_close, stringResource(R.string.remove_operation, index))
                    }
                }
                val sign: @Composable () -> Unit = {
                    val description = stringResource(
                        R.string.operator_description,
                        stringResource(if (operation.subtract) R.string.subtract else R.string.add),
                        index
                    )
                    FilledTonalButton(
                        onClick = { onEdit(operation.copy(subtract = !operation.subtract)) },
                        modifier = Modifier.semantics { contentDescription = description },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)
                    ) { Text(if (operation.subtract) "−" else "+", style = MaterialTheme.typography.titleLarge) }
                }

                if (narrow) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            sign()
                            amount(Modifier.weight(1f))
                            remove()
                        }
                        unit()
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        sign()
                        amount(Modifier.weight(1f))
                        unit()
                        remove()
                    }
                }
            }
            if (error != null) {
                val message = when (error) {
                    Result.Reason.MISSING -> stringResource(R.string.missing_amount)
                    Result.Reason.INVALID_NUMBER -> stringResource(R.string.invalid_number, numbers.format(Long.MAX_VALUE))
                    Result.Reason.OUT_OF_RANGE -> stringResource(R.string.out_of_range)
                    Result.Reason.UNSUPPORTED_UNIT -> stringResource(R.string.unsupported_unit)
                }
                Text(
                    message,
                    Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error == Result.Reason.MISSING) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun UnitSelector(operation: Operation, mode: Mode, index: Int, onEdit: (Operation) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(operation.unit.label)
    val description = stringResource(R.string.unit_description, index, label)
    Box {
        TextButton(
            onClick = { expanded = true },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
            modifier = Modifier.semantics { contentDescription = description }
        ) {
            Text(label)
            AppIcon(R.drawable.ic_down)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            mode.units.forEach { unit ->
                DropdownMenuItem(text = { Text(stringResource(unit.label)) }, onClick = {
                    expanded = false
                    onEdit(operation.copy(unit = unit))
                })
            }
        }
    }
}

@Composable
private fun dayOffsetLabel(offset: Long, numbers: NumberFormat): String = if (offset == 0L) {
    stringResource(R.string.same_day)
} else {
    val days = kotlin.math.abs(offset)
    pluralStringResource(
        if (offset > 0) R.plurals.days_later else R.plurals.days_earlier,
        if (days == 1L) 1 else 2,
        numbers.format(days)
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun AppIcon(resource: Int, description: String? = null) {
    Icon(painterResource(resource), contentDescription = description)
}

private val Mode.label: Int
    get() = when (this) {
        Mode.DATE -> R.string.mode_date
        Mode.TIME -> R.string.mode_time
        Mode.DATE_TIME -> R.string.mode_date_time
    }

private val UnitOfTime.label: Int
    get() = when (this) {
        UnitOfTime.YEARS -> R.string.years
        UnitOfTime.MONTHS -> R.string.months
        UnitOfTime.WEEKS -> R.string.weeks
        UnitOfTime.DAYS -> R.string.days
        UnitOfTime.HOURS -> R.string.hours
        UnitOfTime.MINUTES -> R.string.minutes
        UnitOfTime.SECONDS -> R.string.seconds
    }
