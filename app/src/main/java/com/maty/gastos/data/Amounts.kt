package com.maty.gastos.data

import java.math.BigDecimal
import java.math.RoundingMode

fun BigDecimal.cents(): BigDecimal = setScale(2, RoundingMode.HALF_UP)

/**
 * Interpreta un monto escrito a mano o guardado como texto, al estilo argentino:
 * "1.234,56", "1234,56", "1234.56", "$ 1.500", "US$ 20".
 * Devuelve null si no hay un número.
 */
fun parseAmount(raw: String): BigDecimal? {
    var s = raw.filter { it.isDigit() || it == '.' || it == ',' || it == '-' }
    val negative = s.startsWith("-")
    s = s.replace("-", "")
    if (s.isEmpty()) return null
    val lastDot = s.lastIndexOf('.')
    val lastComma = s.lastIndexOf(',')
    s = when {
        lastDot >= 0 && lastComma >= 0 ->
            if (lastComma > lastDot) s.replace(".", "").replace(',', '.') else s.replace(",", "")
        lastComma >= 0 ->
            if (s.count { it == ',' } > 1) s.replace(",", "") else s.replace(',', '.')
        lastDot >= 0 ->
            if (s.count { it == '.' } > 1 || Regex("^\\d{1,3}\\.\\d{3}$").matches(s)) s.replace(".", "") else s
        else -> s
    }
    val value = s.toBigDecimalOrNull() ?: return null
    return (if (negative) value.negate() else value).cents()
}
