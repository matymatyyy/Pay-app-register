package com.maty.gastos.data

import java.math.BigDecimal
import java.time.YearMonth

/** Totales en pesos y dólares, siempre por separado (nunca se convierten ni se suman entre sí). */
data class Money(val ars: BigDecimal = BigDecimal.ZERO, val usd: BigDecimal = BigDecimal.ZERO, val count: Int = 0) {
    operator fun plus(e: Expense): Money = when (e.currency) {
        Currency.ARS -> copy(ars = ars + e.amount, count = count + 1)
        Currency.USD -> copy(usd = usd + e.amount, count = count + 1)
    }
}

fun Expense.month(): YearMonth = YearMonth.from(date)

fun List<Expense>.total(): Money = fold(Money()) { acc, e -> acc + e }

/** Total por categoría; con [month] solo cuenta ese mes. Ordenado de mayor a menor en pesos y después en dólares. */
fun List<Expense>.totalsByCategory(month: YearMonth? = null): List<Pair<String, Money>> =
    asSequence()
        .filter { month == null || it.month() == month }
        .groupBy { it.category.ifBlank { "Sin categoría" } }
        .map { (cat, list) -> cat to list.total() }
        .sortedWith(
            compareByDescending<Pair<String, Money>> { it.second.ars }
                .thenByDescending { it.second.usd }
                .thenBy { it.first },
        )
        .toList()

/** Total por mes, del más reciente al más antiguo. */
fun List<Expense>.totalsByMonth(): List<Pair<YearMonth, Money>> =
    groupBy { it.month() }
        .map { (m, list) -> m to list.total() }
        .sortedByDescending { it.first }
