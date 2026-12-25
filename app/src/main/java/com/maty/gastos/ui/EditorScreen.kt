package com.maty.gastos.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import com.maty.gastos.data.Expense
import com.maty.gastos.data.categoriesByUse
import com.maty.gastos.data.parseAmount
import com.maty.gastos.data.paymentMethods
import java.math.BigDecimal
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    initial: Expense?,
    /** Datos ya puestos en la carga rápida, para un gasto nuevo. */
    prefill: Expense?,
    allExpenses: List<Expense>,
    onSave: (Expense) -> Unit,
    onDelete: (Expense) -> Unit,
    onBack: () -> Unit,
) {
    val start = initial ?: prefill
    var epochDay by rememberSaveable { mutableStateOf((start?.date ?: LocalDate.now()).toEpochDay()) }
    var description by rememberSaveable { mutableStateOf(start?.description.orEmpty()) }
    var category by rememberSaveable { mutableStateOf(start?.category.orEmpty()) }
    var amountText by rememberSaveable {
        mutableStateOf(start?.amount?.takeIf { it.signum() != 0 }?.toPlainString()?.replace('.', ',').orEmpty())
    }
    var currency by rememberSaveable { mutableStateOf((start?.currency ?: Currency.ARS).code) }
    var payment by rememberSaveable { mutableStateOf(start?.paymentMethod.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(start?.notes.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var triedSave by remember { mutableStateOf(false) }

    val categories = remember(allExpenses) { allExpenses.categoriesByUse(LocalDate.now()) }
    val payments = remember(allExpenses) { allExpenses.paymentMethods() }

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
            DateField("Fecha", LocalDate.ofEpochDay(epochDay), { epochDay = it.toEpochDay() })
            OutlinedTextField(
                value = description, onValueChange = { description = it },
                label = { Text("Descripción") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            SuggestField("Categoría", category, { category = it }, categories, if (categoryError) "Elegí o escribí una categoría" else null)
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
            SuggestField("Medio de pago", payment, { payment = it }, payments)
            OutlinedTextField(
                value = notes, onValueChange = { notes = it },
                label = { Text("Notas") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
            )
        }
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
