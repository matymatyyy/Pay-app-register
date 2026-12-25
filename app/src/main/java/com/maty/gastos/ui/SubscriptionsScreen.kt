package com.maty.gastos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.maty.gastos.data.Currency
import com.maty.gastos.data.Expense
import com.maty.gastos.data.Money
import com.maty.gastos.data.Period
import com.maty.gastos.data.Subscription
import com.maty.gastos.data.categoriesByUse
import com.maty.gastos.data.isDue
import com.maty.gastos.data.monthlyCost
import com.maty.gastos.data.monthlyTotal
import com.maty.gastos.data.parseAmount
import com.maty.gastos.data.paymentMethods
import com.maty.gastos.data.rolledTo
import java.math.BigDecimal
import java.time.LocalDate

@Composable
fun SubscriptionsScreen(
    subs: List<Subscription>,
    today: LocalDate,
    onOpen: (Subscription) -> Unit,
    onRenew: (Subscription, Boolean) -> Unit,
) {
    if (subs.isEmpty()) {
        EmptyState("Todavía no hay suscripciones", "Cargá Netflix, Spotify, el gimnasio o lo que pagues seguido con el botón +, y vas a ver cuánto te cuestan por mes y cuándo se renuevan.")
        return
    }
    val total = remember(subs) { subs.monthlyTotal() }
    val due = remember(subs, today) { subs.filter { it.isDue(today) }.sortedBy { it.next } }
    val rest = remember(subs, today) { subs.filterNot { it.isDue(today) }.sortedWith(compareBy<Subscription> { it.paused }.thenBy { it.next }) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Card(
                Modifier.fillMaxWidth().padding(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Pagás por mes", style = MaterialTheme.typography.bodyMedium)
                    Text(formatMoney(total), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val twelve = BigDecimal(12)
                    Text("Son ${formatMoney(Money(total.ars * twelve, total.usd * twelve))} por año", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(due, key = { it.id }) { s ->
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Column(Modifier.clickable { onOpen(s) }.padding(16.dp)) {
                    Text("${s.name} se renovó ${relativeDay(s.next, today)}", style = MaterialTheme.typography.titleSmall)
                    Muted("${formatAmount(s.amount, s.currency)} · ${formatDate(s.next)}")
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onRenew(s, true) }) { Text("Cargar gasto") }
                        TextButton(onClick = { onRenew(s, false) }) { Text("Saltear") }
                    }
                }
            }
        }
        items(rest, key = { it.id }) { s ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(s) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Muted(if (s.paused) "En pausa" else "Se renueva ${relativeDay(s.next, today)}, el ${formatDate(s.next)}")
                }
                Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
                    Text(formatAmount(s.amount, s.currency), style = MaterialTheme.typography.titleSmall)
                    Muted(if (s.period == Period.MONTHLY) "por mes" else "${s.period.label.lowercase()}, ${formatAmount(s.monthlyCost, s.currency)} por mes")
                }
            }
            HorizontalDivider()
        }
        item { Box(Modifier.padding(40.dp)) }
    }
}

@Composable
fun SubscriptionEditor(
    initial: Subscription?,
    expenses: List<Expense>,
    today: LocalDate,
    onSave: (Subscription) -> Unit,
    onDelete: (Subscription) -> Unit,
    onBack: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var amountText by rememberSaveable { mutableStateOf(initial?.amount?.toPlainString()?.replace('.', ',').orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(initial?.currency ?: Currency.ARS) }
    var period by rememberSaveable { mutableStateOf(initial?.period ?: Period.MONTHLY) }
    var nextDay by rememberSaveable { mutableStateOf((initial?.next ?: today.plusMonths(1)).toEpochDay()) }
    var category by rememberSaveable { mutableStateOf(initial?.category ?: "Suscripciones") }
    var payment by rememberSaveable { mutableStateOf(initial?.paymentMethod.orEmpty()) }
    var auto by rememberSaveable { mutableStateOf(initial?.auto ?: false) }
    var paused by rememberSaveable { mutableStateOf(initial?.paused ?: false) }
    var tried by remember { mutableStateOf(false) }
    val amount = parseAmount(amountText)?.takeIf { it.signum() > 0 }

    FormScaffold(
        title = if (initial == null) "Nueva suscripción" else "Editar suscripción",
        onBack = onBack,
        onSave = {
            tried = true
            if (amount != null && name.isNotBlank()) {
                val next = LocalDate.ofEpochDay(nextDay)
                val sameDate = initial != null && initial.next == next
                val s = Subscription(
                    id = initial?.id ?: 0L, name = name.trim(), amount = amount, currency = currency, period = period,
                    next = next, anchorDay = if (sameDate) initial!!.anchorDay else next.dayOfMonth,
                    category = category.trim(), paymentMethod = payment.trim(), auto = auto, paused = paused,
                )
                // Una fecha vieja se corre a la próxima renovación, salvo que ya estuviera esperando confirmación.
                onSave(if (sameDate && !initial!!.paused) s else s.rolledTo(today))
            }
        },
        deleteQuestion = if (initial != null) "¿Eliminar ${initial.name}?" else null,
        onDelete = { initial?.let(onDelete) },
    ) {
        NameField("Nombre", name, { name = it }, tried && name.isBlank())
        AmountRow("Monto", amountText, { amountText = it }, currency, { currency = it }, tried && amount == null)
        Text("Se paga")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Period.entries.forEach { p -> FilterChip(selected = period == p, onClick = { period = p }, label = { Text(p.label) }) }
        }
        DateField("Próxima renovación", LocalDate.ofEpochDay(nextDay), { nextDay = it.toEpochDay() })
        SuggestField("Categoría", category, { category = it }, remember(expenses) { expenses.categoriesByUse(today) })
        SuggestField("Medio de pago", payment, { payment = it }, remember(expenses) { expenses.paymentMethods() })
        SwitchRow("Cargar el gasto solo", "Cuando se renueva, el gasto se suma al abrir la app. Apagado, te lo pregunta.", auto) { auto = it }
        SwitchRow("En pausa", "No cuenta en el total ni se renueva.", paused) { paused = it }
    }
}
