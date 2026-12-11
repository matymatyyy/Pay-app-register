package com.maty.gastos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.maty.gastos.data.Currency
import com.maty.gastos.data.DEFAULT_CATEGORIES
import com.maty.gastos.data.DEFAULT_PAYMENT_METHODS
import com.maty.gastos.data.Expense
import com.maty.gastos.data.parseAmount
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    initial: Expense?,
    allExpenses: List<Expense>,
    onSave: (Expense) -> Unit,
    onDelete: (Expense) -> Unit,
    onBack: () -> Unit,
) {
    var epochDay by rememberSaveable { mutableStateOf((initial?.date ?: LocalDate.now()).toEpochDay()) }
    var description by rememberSaveable { mutableStateOf(initial?.description.orEmpty()) }
    var category by rememberSaveable { mutableStateOf(initial?.category.orEmpty()) }
    var amountText by rememberSaveable {
        mutableStateOf(initial?.amount?.toPlainString()?.replace('.', ',').orEmpty())
    }
    var currency by rememberSaveable { mutableStateOf((initial?.currency ?: Currency.ARS).code) }
    var payment by rememberSaveable { mutableStateOf(initial?.paymentMethod.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(initial?.notes.orEmpty()) }
    var showDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var triedSave by remember { mutableStateOf(false) }

    val categories = remember(allExpenses) { (DEFAULT_CATEGORIES + allExpenses.map { it.category }).filter { it.isNotBlank() }.distinct() }
    val payments = remember(allExpenses) { (DEFAULT_PAYMENT_METHODS + allExpenses.map { it.paymentMethod }).filter { it.isNotBlank() }.distinct() }

    val amount: BigDecimal? = parseAmount(amountText)?.takeIf { it.signum() > 0 }
    val amountError = triedSave && amount == null
    val categoryError = triedSave && category.isBlank()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (initial == null) "Nuevo gasto" else "Editar gasto") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver") }
                },
                actions = {
                    if (initial != null) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Eliminar") }
                    }
                    TextButton(onClick = {
                        triedSave = true
                        if (amount != null && category.isNotBlank()) {
                            onSave(
                                Expense(
                                    id = initial?.id ?: 0L,
                                    date = LocalDate.ofEpochDay(epochDay),
                                    description = description.trim(),
                                    category = category.trim(),
                                    amount = amount,
                                    currency = Currency.fromCode(currency) ?: Currency.ARS,
                                    paymentMethod = payment.trim(),
                                    notes = notes.trim(),
                                ),
                            )
                        }
                    }) { Text("Guardar") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box {
                OutlinedTextField(
                    value = formatDate(LocalDate.ofEpochDay(epochDay)),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Fecha") },
                    modifier = Modifier.fillMaxWidth(),
                )
                // Capa transparente para abrir el calendario al tocar el campo.
                Box(Modifier.matchParentSize().clickable { showDate = true })
            }
            OutlinedTextField(
                value = description, onValueChange = { description = it },
                label = { Text("Descripción") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            SuggestField("Categoría", category, { category = it }, categories, categoryError)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = amountText, onValueChange = { amountText = it },
                    label = { Text("Monto") }, singleLine = true, isError = amountError,
                    supportingText = if (amountError) ({ Text("Ingresá un monto mayor a 0") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Currency.entries.forEach { c ->
                        FilterChip(selected = currency == c.code, onClick = { currency = c.code }, label = { Text(c.code) })
                    }
                }
            }
            SuggestField("Medio de pago", payment, { payment = it }, payments, false)
            OutlinedTextField(
                value = notes, onValueChange = { notes = it },
                label = { Text("Notas") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = epochDay * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { epochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }
                    showDate = false
                }) { Text("Aceptar") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancelar") } },
        ) { DatePicker(state = state) }
    }

    if (confirmDelete && initial != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("¿Eliminar este gasto?") },
            text = { Text("Se borra del teléfono y no se puede deshacer.") },
            confirmButton = { TextButton(onClick = { onDelete(initial) }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

/** Campo de texto libre con una lista de sugerencias que se despliega con la flecha. */
@Composable
private fun SuggestField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    options: List<String>,
    isError: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value, onValueChange = onChange,
            label = { Text(label) }, singleLine = true, isError = isError,
            supportingText = if (isError) ({ Text("Elegí o escribí una categoría") }) else null,
            trailingIcon = {
                IconButton(onClick = { open = true }) { Icon(Icons.Filled.ArrowDropDown, contentDescription = "Ver opciones") }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(o) }, onClick = { onChange(o); open = false })
            }
        }
    }
}
