package com.maty.gastos.ui

import com.maty.gastos.data.Currency
import com.maty.gastos.data.Money
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private val AR = Locale("es", "AR")

private fun numberFormat() = DecimalFormat("#,##0.00", DecimalFormatSymbols(AR))

fun formatAmount(value: BigDecimal, currency: Currency): String {
    val prefix = if (currency == Currency.USD) "US$ " else "$ "
    return prefix + numberFormat().format(value)
}

fun formatDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))

fun formatMonth(month: YearMonth): String =
    month.month.getDisplayName(TextStyle.FULL, AR).replaceFirstChar { it.uppercase() } + " " + month.year

/** Total en pesos y dólares sin mezclarlos: "$ 1.000,00 y US$ 5,00". */
fun formatMoney(m: Money): String {
    val parts = buildList {
        if (m.ars.signum() != 0) add(formatAmount(m.ars, Currency.ARS))
        if (m.usd.signum() != 0) add(formatAmount(m.usd, Currency.USD))
    }
    return if (parts.isEmpty()) formatAmount(BigDecimal.ZERO, Currency.ARS) else parts.joinToString(" y ")
}

fun monthName(month: YearMonth): String = month.month.getDisplayName(TextStyle.FULL, AR)

/** "hoy", "mañana", "en 5 días", "hace 2 días". */
fun relativeDay(date: LocalDate, today: LocalDate): String {
    val d = ChronoUnit.DAYS.between(today, date)
    return when {
        d == 0L -> "hoy"
        d == 1L -> "mañana"
        d == -1L -> "ayer"
        d > 0 -> "en $d días"
        else -> "hace ${-d} días"
    }
}
