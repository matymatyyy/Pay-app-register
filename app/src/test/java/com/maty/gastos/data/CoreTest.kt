package com.maty.gastos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class CoreTest {

    private fun e(id: Long, d: String, cat: String, amt: String, cur: Currency, desc: String = "x") =
        Expense(id, LocalDate.parse(d), desc, cat, BigDecimal(amt), cur, "Efectivo", "")

    @Test fun amounts() {
        assertEquals(BigDecimal("1234.56"), parseAmount("1.234,56"))
        assertEquals(BigDecimal("1234.56"), parseAmount("1234,56"))
        assertEquals(BigDecimal("1234.56"), parseAmount("1234.56"))
        assertEquals(BigDecimal("1234.56"), parseAmount("1,234.56"))
        assertEquals(BigDecimal("1500.00"), parseAmount("$ 1.500"))
        assertEquals(BigDecimal("20.00"), parseAmount("US$ 20"))
        assertEquals(BigDecimal("-5.50"), parseAmount("-5,5"))
        assertNull(parseAmount("abc"))
    }

    @Test fun roundTrip() {
        val list = listOf(
            e(1, "2026-01-05", "Supermercado", "15234.50", Currency.ARS, "Compra & <más>"),
            e(2, "2026-01-09", "Suscripciones", "9.99", Currency.USD, "Streaming \"plus\""),
            Expense(3, LocalDate.parse("2025-12-31"), "", "Otros", BigDecimal("100"), Currency.ARS, "Débito", "línea 1\nlínea 2"),
        )
        val out = ByteArrayOutputStream()
        XlsxWriter.write(list, out)
        val back = XlsxReader.read(ByteArrayInputStream(out.toByteArray()))
        assertTrue(back.problems.isEmpty())
        assertEquals(3, back.expenses.size)
        val sorted = back.expenses
        assertEquals(LocalDate.parse("2025-12-31"), sorted[0].date)
        assertEquals("línea 1\nlínea 2", sorted[0].notes)
        assertEquals(BigDecimal("100.00"), sorted[0].amount)
        assertEquals("Compra & <más>", sorted[1].description)
        assertEquals(BigDecimal("15234.50"), sorted[1].amount)
        assertEquals(Currency.USD, sorted[2].currency)
        assertEquals("Streaming \"plus\"", sorted[2].description)
    }

    /** Excel exportado por Google Sheets: textos en sharedStrings, fecha como número con estilo dd/mm/yyyy. */
    @Test fun readsSheetsStyleFile() {
        val bytes = javaClass.getResourceAsStream("/sheets_export.xlsx")!!.readBytes()
        val r = XlsxReader.read(ByteArrayInputStream(bytes))
        assertEquals(3, r.expenses.size)
        assertEquals(LocalDate.of(2026, 1, 5), r.expenses[0].date)
        assertEquals("Supermercado", r.expenses[0].category)
        assertEquals(BigDecimal("15234.50"), r.expenses[0].amount)
        assertEquals(Currency.USD, r.expenses[1].currency)
        assertEquals(LocalDate.of(2026, 2, 14), r.expenses[2].date)   // fecha escrita como texto
        assertEquals(BigDecimal("1500.00"), r.expenses[2].amount)    // monto escrito como texto
        assertEquals(1, r.problems.size)                              // fila con moneda rara
    }

    @Test fun totals() {
        val l = listOf(
            e(1, "2026-01-05", "A", "100", Currency.ARS),
            e(2, "2026-01-06", "A", "10", Currency.USD),
            e(3, "2026-02-01", "B", "300", Currency.ARS),
            e(4, "2026-02-02", "A", "50.50", Currency.ARS),
        )
        val byCat = l.totalsByCategory()
        assertEquals("B", byCat[0].first)
        assertEquals(BigDecimal("150.50"), byCat[1].second.ars)
        assertEquals(BigDecimal("10"), byCat[1].second.usd)
        val feb = l.totalsByCategory(YearMonth.of(2026, 2))
        assertEquals(2, feb.size)
        val byMonth = l.totalsByMonth()
        assertEquals(YearMonth.of(2026, 2), byMonth[0].first)
        assertEquals(BigDecimal("350.50"), byMonth[0].second.ars)
        assertEquals(BigDecimal.ZERO, byMonth[0].second.usd)
    }
}
