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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.maty.gastos.data.Currency
import com.maty.gastos.data.Expense
import com.maty.gastos.data.InstallmentPlan
import com.maty.gastos.data.Money
import com.maty.gastos.data.amountOf
import com.maty.gastos.data.categoriesByUse
import com.maty.gastos.data.cents
import com.maty.gastos.data.dueByMonth
import com.maty.gastos.data.finished
import com.maty.gastos.data.monthOf
import com.maty.gastos.data.parseAmount
import com.maty.gastos.data.paymentMethods
import com.maty.gastos.data.plus
import com.maty.gastos.data.remaining
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun InstallmentsScreen(
    plans: List<InstallmentPlan>,
    today: LocalDate,
    onOpen: (InstallmentPlan) -> Unit,
    onPay: (InstallmentPlan) -> Unit,
    onPayMonth: () -> Unit,
) {
    if (plans.isEmpty()) {
        EmptyState("Todavía no hay cuotas", "Cargá una compra en cuotas con el botón + y vas a ver cuánto te queda por pagar cada mes.")
        return
    }
    val current = YearMonth.from(today)
    val months = remember(plans, current) { plans.dueByMonth(current) }
    val ordered = remember(plans) { plans.sortedWith(compareBy<InstallmentPlan> { it.finished }.thenBy { it.monthOf(it.paid + 1) }) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            val now = months.firstOrNull()
            Card(
                Modifier.fillMaxWidth().padding(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Te queda por pagar en ${monthName(current)}", style = MaterialTheme.typography.bodyMedium)
                    Text(formatMoney(now?.total ?: Money()), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val total = months.fold(Money()) { a, m -> a + m.total }
                    Text("Entre todas las cuotas debés ${formatMoney(total)}", style = MaterialTheme.typography.bodySmall)
                    val n = now?.items?.size ?: 0
                    val late = now?.items?.count { it.overdue } ?: 0
                    if (late > 0) Text(if (late == 1) "Hay 1 cuota de un mes anterior" else "Hay $late cuotas de meses anteriores", style = MaterialTheme.typography.bodySmall)
                    if (n > 0) Button(onClick = onPayMonth, modifier = Modifier.padding(top = 8.dp)) {
                        Text(if (n == 1) "Ya pagué la cuota del mes" else "Ya pagué las $n cuotas del mes")
                    }
                }
            }
        }
        if (months.size > 1) {
            item { Text("Los próximos meses", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.titleSmall) }
            items(months.drop(1), key = { "m" + it.month }) { m ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(formatMonth(m.month))
                        if (m.items.isNotEmpty()) Text(
                            m.items.joinToString(", ") { it.plan.name }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(formatMoney(m.total), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp))
                }
                HorizontalDivider()
            }
        }
        item { Text("Compras", Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall) }
        items(ordered, key = { it.id }) { p ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(p) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (p.finished) Muted("Terminaste de pagar las ${p.count} cuotas")
                    else {
                        val n = p.paid + 1
                        Muted("Cuota $n de ${p.count}, en ${monthName(p.monthOf(n))}: ${formatAmount(p.amountOf(n), p.currency)}")
                        Muted("Quedan ${formatAmount(p.remaining(), p.currency)}")
                    }
                    LinearProgressIndicator(progress = { p.paid.toFloat() / p.count }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                if (!p.finished) OutlinedButton(onClick = { onPay(p) }, modifier = Modifier.padding(start = 12.dp)) { Text("Pagar") }
            }
            HorizontalDivider()
        }
        item { Box(Modifier.padding(40.dp)) }
    }
}

@Composable
fun InstallmentEditor(
    initial: InstallmentPlan?,
    expenses: List<Expense>,
    today: LocalDate,
    onSave: (InstallmentPlan) -> Unit,
    onDelete: (InstallmentPlan) -> Unit,
    onBack: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var perInstallment by rememberSaveable { mutableStateOf(false) }
    var amountText by rememberSaveable { mutableStateOf(initial?.total?.toPlainString()?.replace('.', ',').orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(initial?.currency ?: Currency.ARS) }
    var countText by rememberSaveable { mutableStateOf(initial?.count?.toString().orEmpty()) }
    var paidText by rememberSaveable { mutableStateOf((initial?.paid ?: 0).toString()) }
    // Mes de la próxima cuota, contado desde el actual. Lo comprado con tarjeta suele empezar el mes que viene.
    val current = YearMonth.from(today)
    var next by rememberSaveable { mutableStateOf((initial?.let { it.monthOf(it.paid + 1) } ?: current.plusMonths(1)).toString()) }
    var category by rememberSaveable { mutableStateOf(initial?.category.orEmpty()) }
    var payment by rememberSaveable { mutableStateOf(initial?.paymentMethod ?: "Crédito") }
    var tried by remember { mutableStateOf(false) }

    val amount = parseAmount(amountText)?.takeIf { it.signum() > 0 }
    val count = countText.toIntOrNull()?.takeIf { it in 1..120 }
    val paid = (if (paidText.isBlank()) 0 else paidText.toIntOrNull())?.takeIf { it >= 0 && it <= (count ?: 120) }
    val total = if (amount == null || count == null) null else if (perInstallment) amount.multiply(BigDecimal(count)).cents() else amount

    FormScaffold(
        title = if (initial == null) "Compra en cuotas" else "Editar cuotas",
        onBack = onBack,
        onSave = {
            tried = true
            if (name.isNotBlank() && total != null && count != null && paid != null && category.isNotBlank()) {
                onSave(
                    InstallmentPlan(
                        id = initial?.id ?: 0L, name = name.trim(), total = total, count = count, paid = paid,
                        firstMonth = YearMonth.parse(next).minusMonths(paid.toLong()), currency = currency,
                        category = category.trim(), paymentMethod = payment.trim(),
                    ),
                )
            }
        },
        deleteQuestion = if (initial != null) "¿Eliminar ${initial.name}?" else null,
        onDelete = { initial?.let(onDelete) },
    ) {
        NameField("¿Qué compraste?", name, { name = it }, tried && name.isBlank())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !perInstallment, onClick = { perInstallment = false }, label = { Text("Precio total") })
            FilterChip(selected = perInstallment, onClick = { perInstallment = true }, label = { Text("Valor de cada cuota") })
        }
        AmountRow(if (perInstallment) "Cada cuota" else "Total", amountText, { amountText = it }, currency, { currency = it }, tried && amount == null)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField("Cuotas", countText, { countText = it }, tried && count == null, "De 1 a 120", Modifier.weight(1f))
            NumberField("Ya pagadas", paidText, { paidText = it }, paid == null, "Revisá el número", Modifier.weight(1f))
        }
        if (total != null && count != null) {
            Muted(
                if (perInstallment) "En total son ${formatAmount(total, currency)}"
                else "Cada cuota es de ${formatAmount(InstallmentPlan(0, "", total, count, 0, current, currency, "", "").amountOf(1), currency)}",
            )
        }
        Text("Próxima cuota")
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { next = YearMonth.parse(next).minusMonths(1).toString() }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Mes anterior")
            }
            Text(formatMonth(YearMonth.parse(next)), Modifier.weight(1f), textAlign = TextAlign.Center)
            IconButton(onClick = { next = YearMonth.parse(next).plusMonths(1).toString() }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Mes siguiente")
            }
        }
        SuggestField(
            "Categoría", category, { category = it }, remember(expenses) { expenses.categoriesByUse(today) },
            if (tried && category.isBlank()) "Elegí o escribí una categoría" else null,
        )
        SuggestField("Medio de pago", payment, { payment = it }, remember(expenses) { expenses.paymentMethods() })
        Muted("No cargues la compra entera como gasto: cada cuota se suma a tus gastos cuando la marcás como pagada.")
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, isError: Boolean, error: String, modifier: Modifier) {
    OutlinedTextField(
        value = value, onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(3)) },
        label = { Text(label) }, singleLine = true, isError = isError,
        supportingText = if (isError) ({ Text(error) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
