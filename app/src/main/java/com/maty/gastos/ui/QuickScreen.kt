package com.maty.gastos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.maty.gastos.data.Currency
import com.maty.gastos.data.Expense
import com.maty.gastos.data.categoriesByUse
import com.maty.gastos.data.frequent
import com.maty.gastos.data.parseAmount
import com.maty.gastos.data.paymentMethods
import java.math.BigDecimal
import java.time.LocalDate

/** Suma una tecla al monto: hasta 10 enteros y 2 decimales. */
internal fun typeKey(current: String, key: String): String {
    if (key == ",") return if (',' in current) current else current.ifEmpty { "0" } + ","
    val (int, dec) = current.substringBefore(',') to current.substringAfter(',', "")
    return if (',' in current) {
        "$int," + (dec + key).take(2)
    } else {
        val s = (int + key).trimStart('0')
        when {
            s.length > 10 -> current
            s.isEmpty() -> "0"
            else -> s
        }
    }
}

private fun pretty(raw: String): String {
    if (raw.isEmpty()) return "0"
    val int = raw.substringBefore(',').reversed().chunked(3).joinToString(".").reversed()
    return if (',' in raw) int + "," + raw.substringAfter(',') else int
}

/**
 * Carga rápida: se escribe el monto y al tocar la categoría queda guardado.
 * Lo que se repite aparece arriba y se guarda con un solo toque.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickScreen(
    expenses: List<Expense>,
    today: LocalDate,
    onSave: (Expense) -> Unit,
    onFull: (Expense) -> Unit,
    onBack: () -> Unit,
) {
    val frequent = remember(expenses, today) { expenses.frequent(today) }
    val categories = remember(expenses, today) { expenses.categoriesByUse(today) }
    val payments = remember(expenses) { expenses.paymentMethods() }
    var raw by rememberSaveable { mutableStateOf("") }
    var usd by rememberSaveable { mutableStateOf(false) }
    var description by rememberSaveable { mutableStateOf("") }
    var payment by rememberSaveable {
        mutableStateOf(expenses.maxByOrNull { it.id }?.paymentMethod?.takeIf { it.isNotBlank() } ?: payments.first())
    }
    var missing by remember { mutableStateOf(false) }

    val currency = if (usd) Currency.USD else Currency.ARS
    val amount = parseAmount(raw.replace(".", "").ifEmpty { "0" }) ?: BigDecimal.ZERO
    fun build(category: String) = Expense(0, today, description.trim(), category, amount, currency, payment, "")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Carga rápida") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver") }
                },
                actions = { TextButton(onClick = { onFull(build("")) }) { Text("Más datos") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Currency.entries.forEach { c ->
                    FilterChip(
                        selected = currency == c, onClick = { usd = c == Currency.USD },
                        label = { Text(c.code) }, modifier = Modifier.padding(end = 8.dp),
                    )
                }
                Text(
                    (if (usd) "US$ " else "$ ") + pretty(raw),
                    style = MaterialTheme.typography.headlineLarge,
                    textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { raw = raw.dropLast(1) }) {
                    Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = "Borrar")
                }
            }
            if (frequent.isNotEmpty()) {
                Muted("Repetir con un toque", Modifier.padding(start = 16.dp, top = 4.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(frequent, key = { it.id }) { e ->
                        AssistChip(
                            onClick = { onSave(e.copy(id = 0, date = today)) },
                            label = { Text("${e.description.ifBlank { e.category }} · ${formatAmount(e.amount, e.currency)}") },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = description, onValueChange = { description = it }, singleLine = true,
                placeholder = { Text("¿Qué fue? (opcional)") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(payments) { p -> FilterChip(selected = payment == p, onClick = { payment = p }, label = { Text(p) }) }
            }
            Text(
                if (missing) "Primero poné el monto" else "Poné el monto y tocá la categoría para guardar",
                style = MaterialTheme.typography.bodySmall,
                color = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            FlowRow(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                categories.forEach { c ->
                    SuggestionChip(
                        onClick = { if (amount.signum() > 0) onSave(build(c)) else missing = true },
                        label = { Text(c, style = MaterialTheme.typography.bodyLarge) },
                    )
                }
            }
            if (!WindowInsets.isImeVisible) Keypad { raw = typeKey(raw, it); missing = false }
        }
    }
}

private val KEYS = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(",", "0", "000"))

@Composable
private fun Keypad(onKey: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        KEYS.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Box(Modifier.fillMaxSize().clickable { onKey(k) }, contentAlignment = Alignment.Center) {
                            Text(k, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
    }
}
