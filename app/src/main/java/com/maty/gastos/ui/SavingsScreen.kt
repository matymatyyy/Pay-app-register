package com.maty.gastos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.maty.gastos.data.Currency
import com.maty.gastos.data.SavingMove
import com.maty.gastos.data.SavingsGoal
import com.maty.gastos.data.parseAmount
import com.maty.gastos.data.status
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.floor

@Composable
fun SavingsScreen(
    goals: List<SavingsGoal>,
    today: LocalDate,
    onOpen: (SavingsGoal) -> Unit,
    onMove: (SavingsGoal, BigDecimal, Boolean) -> Unit,
) {
    var moving by remember { mutableStateOf<SavingsGoal?>(null) }
    if (goals.isEmpty()) {
        EmptyState("Todavía no hay metas", "Creá una con el botón +, anotá cada aporte y vas a ver cuánto te falta y cuándo llegás.")
    } else {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Box(Modifier) }
            items(goals, key = { it.id }) { g ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.clickable { onOpen(g) }.padding(16.dp)) {
                        GoalSummary(g, today)
                        FilledTonalButton(onClick = { moving = g }, modifier = Modifier.padding(top = 8.dp)) { Text("Anotar aporte") }
                    }
                }
            }
            item { Box(Modifier.padding(40.dp)) }
        }
    }
    moving?.let { g -> MoveDialog(g, onDismiss = { moving = null }) { amount, asExpense -> moving = null; onMove(g, amount, asExpense) } }
}

@Composable
private fun GoalSummary(g: SavingsGoal, today: LocalDate) {
    val s = remember(g, today) { g.status(today) }
    fun f(v: BigDecimal) = formatAmount(v, g.currency)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(g.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text("${floor(s.progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
    }
    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
    Muted("Tenés ${f(s.saved)} de ${f(g.target)}")
    if (s.done) {
        Text("¡Llegaste a la meta!", color = MaterialTheme.colorScheme.primary)
        return
    }
    Text("Te faltan ${f(s.left)}", style = MaterialTheme.typography.bodyLarge)
    if (s.pace != null && s.pace.signum() > 0) {
        val eta = s.eta
        Text(
            "Vas a ${f(s.pace)} por mes" + if (eta != null) " y a ese ritmo llegás en ${monthName(YearMonth.from(eta))} de ${eta.year}" else "",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (g.deadline != null) {
        if (s.overdue) Muted("La fecha era el ${formatDate(g.deadline)}")
        else if (s.neededPerMonth != null) Muted("Para llegar al ${formatDate(g.deadline)} necesitás ${f(s.neededPerMonth)} por mes")
    }
}

@Composable
private fun MoveDialog(goal: SavingsGoal, onDismiss: () -> Unit, onConfirm: (BigDecimal, Boolean) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var withdraw by rememberSaveable { mutableStateOf(false) }
    var asExpense by rememberSaveable { mutableStateOf(false) }
    val amount = parseAmount(text)?.takeIf { it.signum() > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(goal.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !withdraw, onClick = { withdraw = false }, label = { Text("Aporte") })
                    FilterChip(selected = withdraw, onClick = { withdraw = true }, label = { Text("Retiro") })
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    label = { Text("Monto en ${if (goal.currency == Currency.USD) "dólares" else "pesos"}") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (!withdraw) {
                    Row(Modifier.clickable { asExpense = !asExpense }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = asExpense, onCheckedChange = { asExpense = it })
                        Text("Cargarlo también como gasto, en Ahorro e inversión", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = amount != null,
                onClick = { amount?.let { onConfirm(if (withdraw) it.negate() else it, asExpense && !withdraw) } },
            ) { Text("Anotar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun GoalEditor(
    initial: SavingsGoal?,
    onSave: (SavingsGoal) -> Unit,
    onDelete: (SavingsGoal) -> Unit,
    onRemoveMove: (SavingsGoal, SavingMove) -> Unit,
    onBack: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var targetText by rememberSaveable { mutableStateOf(initial?.target?.toPlainString()?.replace('.', ',').orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(initial?.currency ?: Currency.ARS) }
    var deadline by rememberSaveable { mutableStateOf(initial?.deadline?.toEpochDay()) }
    var tried by remember { mutableStateOf(false) }
    val target = parseAmount(targetText)?.takeIf { it.signum() > 0 }

    FormScaffold(
        title = if (initial == null) "Nueva meta" else "Editar meta",
        onBack = onBack,
        onSave = {
            tried = true
            if (target != null && name.isNotBlank()) {
                onSave(SavingsGoal(initial?.id ?: 0L, name.trim(), target, currency, deadline?.let(LocalDate::ofEpochDay), initial?.moves.orEmpty()))
            }
        },
        deleteQuestion = if (initial != null) "¿Eliminar ${initial.name}?" else null,
        onDelete = { initial?.let(onDelete) },
    ) {
        NameField("¿Para qué ahorrás?", name, { name = it }, tried && name.isBlank())
        AmountRow("Cuánto necesitás", targetText, { targetText = it }, currency, { currency = it }, tried && target == null)
        DateField("Para cuándo (opcional)", deadline?.let(LocalDate::ofEpochDay), { deadline = it.toEpochDay() }, onClear = { deadline = null })
        if (initial != null && initial.moves.isNotEmpty()) {
            Text("Movimientos", style = MaterialTheme.typography.titleSmall)
            initial.moves.sortedByDescending { it.date }.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDate(m.date), Modifier.weight(1f))
                    Text(formatAmount(m.amount, initial.currency))
                    IconButton(onClick = { onRemoveMove(initial, m) }) { Icon(Icons.Filled.Clear, contentDescription = "Quitar movimiento") }
                }
                HorizontalDivider()
            }
        }
    }
}
