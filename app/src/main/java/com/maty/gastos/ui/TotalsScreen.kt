package com.maty.gastos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.maty.gastos.data.Currency
import com.maty.gastos.data.Expense
import com.maty.gastos.data.Money
import com.maty.gastos.data.total
import com.maty.gastos.data.totalsByCategory
import com.maty.gastos.data.totalsByMonth
import java.math.BigDecimal
import java.time.YearMonth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TotalsScreen(expenses: List<Expense>) {
    var byMonth by rememberSaveable { mutableStateOf(false) }
    // Mes elegido para el detalle por categoría, como "2026-03"; vacío = todos.
    var monthKey by rememberSaveable { mutableStateOf("") }
    val months = remember(expenses) { expenses.totalsByMonth() }
    val selected: YearMonth? = monthKey.takeIf { it.isNotEmpty() }?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
        ?.takeIf { m -> months.any { it.first == m } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !byMonth, onClick = { byMonth = false }, label = { Text("Por categoría") })
            FilterChip(selected = byMonth, onClick = { byMonth = true }, label = { Text("Por mes") })
        }
        if (expenses.isEmpty()) {
            Text(
                "Cuando cargues gastos vas a ver acá los totales.",
                modifier = Modifier.padding(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }
        if (byMonth) {
            MonthsList(months)
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { FilterChip(selected = selected == null, onClick = { monthKey = "" }, label = { Text("Todos") }) }
                items(months, key = { it.first.toString() }) { (m, _) ->
                    FilterChip(selected = selected == m, onClick = { monthKey = m.toString() }, label = { Text(formatMonth(m)) })
                }
            }
            CategoriesList(expenses, selected)
        }
    }
}

@Composable
private fun MoneyColumns(money: Money, bold: Boolean = false) {
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Column(horizontalAlignment = Alignment.End) {
        Text(amountOrDash(money.ars, Currency.ARS), fontWeight = weight, textAlign = TextAlign.End)
        Text(amountOrDash(money.usd, Currency.USD), fontWeight = weight, textAlign = TextAlign.End)
    }
}

private fun amountOrDash(v: BigDecimal, c: Currency) = if (v.signum() == 0) "—" else formatAmount(v, c)

@Composable
private fun TotalCard(title: String, money: Money) {
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(if (money.count == 1) "1 gasto" else "${money.count} gastos", style = MaterialTheme.typography.bodySmall)
            }
            MoneyColumns(money, bold = true)
        }
    }
}

@Composable
private fun CategoriesList(expenses: List<Expense>, month: YearMonth?) {
    val rows = remember(expenses, month) { expenses.totalsByCategory(month) }
    val total = remember(expenses, month) {
        expenses.filter { month == null || YearMonth.from(it.date) == month }.total()
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TotalCard(if (month == null) "Total general" else "Total de ${formatMonth(month)}", total) }
        items(rows, key = { it.first }) { (cat, money) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(cat, style = MaterialTheme.typography.bodyLarge)
                    Text(if (money.count == 1) "1 gasto" else "${money.count} gastos", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                MoneyColumns(money)
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun MonthsList(months: List<Pair<YearMonth, Money>>) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(months, key = { it.first.toString() }) { (m, money) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(formatMonth(m), style = MaterialTheme.typography.bodyLarge)
                    Text(if (money.count == 1) "1 gasto" else "${money.count} gastos", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                MoneyColumns(money)
            }
            HorizontalDivider()
        }
    }
}
