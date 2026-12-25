package com.maty.gastos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class PlanTest {
    private val today = LocalDate.of(2026, 12, 25)
    private fun d(s: String) = BigDecimal(s)

    private fun sub(amount: String, period: Period, next: LocalDate, auto: Boolean = false, paused: Boolean = false, cur: Currency = Currency.ARS) =
        Subscription(1, "Streaming", d(amount), cur, period, next, next.dayOfMonth, "Suscripciones", "Crédito", auto, paused)

    private fun cuotas(total: String, count: Int, paid: Int, first: YearMonth, id: Long = 1) =
        InstallmentPlan(id, "Heladera", d(total), count, paid, first, Currency.ARS, "Vivienda", "Crédito")

    @Test fun subscriptionMonthlyCost() {
        val list = listOf(
            sub("6000", Period.MONTHLY, today), sub("120", Period.YEARLY, today, cur = Currency.USD),
            sub("9999", Period.MONTHLY, today, paused = true), sub("100", Period.QUARTERLY, today),
        )
        val m = list.monthlyTotal()
        assertEquals(d("6033.33"), m.ars)
        assertEquals(d("10.00"), m.usd)
    }

    @Test fun renewalKeepsDay31() {
        val jan = sub("1", Period.MONTHLY, LocalDate.of(2027, 1, 31))
        val feb = jan.advanced()
        assertEquals(LocalDate.of(2027, 2, 28), feb.next)
        assertEquals(LocalDate.of(2027, 3, 31), feb.advanced().next)
        assertEquals(LocalDate.of(2026, 12, 31), sub("1", Period.MONTHLY, LocalDate.of(2026, 8, 31)).rolledTo(today).next)
        assertEquals(today, sub("1", Period.MONTHLY, LocalDate.of(2026, 11, 25)).rolledTo(today).next)
    }

    @Test fun autoRenewalsCatchUp() {
        val (subs, created) = processAutoRenewals(
            listOf(
                sub("10", Period.MONTHLY, LocalDate.of(2026, 10, 25), auto = true),
                sub("20", Period.MONTHLY, LocalDate.of(2026, 10, 25), auto = false),
                sub("30", Period.MONTHLY, LocalDate.of(2026, 10, 25), auto = true, paused = true),
            ), today,
        )
        assertEquals(listOf("2026-10-25", "2026-11-25", "2026-12-25"), created.map { it.date.toString() })
        assertEquals(LocalDate.of(2027, 1, 25), subs[0].next)
        assertEquals(LocalDate.of(2026, 10, 25), subs[1].next)
        assertTrue(subs[1].isDue(today))
        assertFalse(subs[2].isDue(today))
    }

    @Test fun goalPace() {
        val g = SavingsGoal(
            1, "Moto", d("1200"), Currency.USD, today.plusDays(183),
            listOf(SavingMove(today.minusDays(61), d("100")), SavingMove(today, d("100"))),
        )
        val s = g.status(today)
        assertEquals(d("200.00"), s.saved)
        assertEquals(d("1000.00"), s.left)
        assertEquals(d("99.80"), s.pace)            // 200 en ~2 meses
        assertEquals(10.0, java.time.temporal.ChronoUnit.DAYS.between(today, s.eta) / 30.4375, 0.1)
        assertEquals(d("166.33"), s.neededPerMonth) // 1000 en ~6 meses
        assertFalse(s.done)
        val empty = g.copy(moves = emptyList(), deadline = null).status(today)
        assertNull(empty.pace); assertNull(empty.eta); assertNull(empty.neededPerMonth)
        val done = g.copy(moves = listOf(SavingMove(today, d("1500")))).status(today)
        assertTrue(done.done); assertEquals(1f, done.progress); assertNull(done.eta)
        assertTrue(g.copy(deadline = today.minusDays(1)).status(today).overdue)
        // El primer día no exagera el ritmo.
        assertEquals(d("50.00"), g.copy(moves = listOf(SavingMove(today, d("50")))).status(today).pace)
    }

    @Test fun installmentAmountsAddUp() {
        val p = cuotas("100", 3, 0, YearMonth.of(2026, 12))
        assertEquals(listOf("33.33", "33.33", "33.34"), (1..3).map { p.amountOf(it).toPlainString() })
        assertEquals(0, p.remaining().compareTo(d("100")))
        assertEquals("66.67", p.copy(paid = 1).remaining().toPlainString())
        val e = p.copy(paid = 1).nextExpense(today)
        assertEquals("Heladera (cuota 2/3)", e.description)
        assertTrue(p.copy(paid = 3).finished)
    }

    @Test fun dueByMonthGroupsOverdue() {
        val now = YearMonth.of(2026, 12)
        val list = listOf(
            cuotas("600", 6, 1, YearMonth.of(2026, 10), 1),  // debe nov (atrasada), dic, ene, feb, mar
            cuotas("50", 1, 0, YearMonth.of(2027, 5), 2),
        )
        val months = list.dueByMonth(now)
        assertEquals(6, months.size)                          // dic..may, con abril en cero
        assertEquals(d("200.00"), months[0].total.ars)
        assertEquals(listOf(true, false), months[0].items.map { it.overdue })
        assertEquals(d("100.00"), months[1].total.ars)
        assertTrue(months[4].total.isZero)
        assertEquals(YearMonth.of(2027, 5), months[5].month)
        assertTrue(listOf(cuotas("1", 1, 1, now)).dueByMonth(now).isEmpty())
    }

    @Test fun upcoming() {
        val plan = Plan(
            subscriptions = listOf(
                sub("10", Period.MONTHLY, LocalDate.of(2026, 12, 30)), sub("99", Period.MONTHLY, LocalDate.of(2027, 1, 2)),
            ),
            installments = listOf(cuotas("300", 3, 0, YearMonth.of(2026, 12))),
        )
        assertEquals(0, plan.upcomingThisMonth(today).ars.compareTo(d("110")))
        assertTrue(Plan(installments = listOf(cuotas("300", 3, 0, YearMonth.of(2027, 2)))).upcomingThisMonth(today).isZero)
    }

    @Test fun frequents() {
        fun e(id: Long, desc: String, amt: String, day: Long, cat: String = "Transporte") =
            Expense(id, today.minusDays(day), desc, cat, d(amt), Currency.ARS, "Débito", "")
        val l = listOf(
            e(1, "SUBE", "1000", 1), e(2, "SUBE", "1000.00", 2), e(3, "SUBE", "1000", 3),
            e(4, "Café", "2500", 1, "Comida afuera"), e(5, "Café", "2500", 5, "Comida afuera"),
            e(6, "Una vez", "10", 1), e(7, "Viejo", "5", 200), e(8, "Viejo", "5", 201),
            e(9, "Tele (cuota 1/3)", "5", 1), e(10, "Tele (cuota 1/3)", "5", 2),
        )
        assertEquals(listOf("SUBE", "Café"), l.frequent(today).map { it.description })
        assertEquals("Transporte", l.categoriesByUse(today).first())
        assertEquals(DEFAULT_CATEGORIES, emptyList<Expense>().categoriesByUse(today))
    }

    @Test fun storeRoundTrip() {
        val f = File.createTempFile("plan", ".json").also { it.delete() }
        val store = PlanStore(f)
        assertEquals(Plan(), store.load())
        val plan = Plan(
            listOf(sub("10.50", Period.HALF_YEARLY, LocalDate.of(2027, 1, 31), auto = true).copy(next = LocalDate.of(2027, 2, 28))),
            listOf(
                SavingsGoal(2, "Viaje \"ñ\"", d("1000.00"), Currency.USD, null, listOf(SavingMove(today, d("-5.00")))),
                SavingsGoal(3, "Fondo", d("5.00"), Currency.ARS, today, emptyList()),
            ),
            listOf(cuotas("99.99", 12, 4, YearMonth.of(2026, 9), 4)),
        )
        store.save(plan)
        assertEquals(plan, store.load())
        assertEquals(5L, plan.nextId())
        f.writeText("{roto")
        assertEquals(Plan(), store.load())
        assertTrue(File(f.parentFile, f.name + ".corrupto").delete())
    }

    /** El archivo de gastos de la versión 1.0 se tiene que seguir leyendo igual. */
    @Test fun readsVersion1File() {
        val f = File.createTempFile("gastos", ".json")
        f.writeText("""[{"id":1,"date":"2026-12-11","description":"Pan","category":"Supermercado","amount":"1500.00","currency":"ARS","payment":"Efectivo","notes":""}]""")
        val list = ExpenseStore(f).load()
        assertEquals(Expense(1, LocalDate.of(2026, 12, 11), "Pan", "Supermercado", d("1500.00"), Currency.ARS, "Efectivo", ""), list.single())
        ExpenseStore(f).save(list)
        assertEquals(list, ExpenseStore(f).load())
        f.delete()
    }
}
