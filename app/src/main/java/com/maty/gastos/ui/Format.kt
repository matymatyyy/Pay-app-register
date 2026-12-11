package com.maty.gastos.ui

import com.maty.gastos.data.Currency
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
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
