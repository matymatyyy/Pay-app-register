package com.maty.gastos.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Lo que no son gastos sueltos: suscripciones, metas de ahorro y compras en cuotas. */
data class Plan(
    val subscriptions: List<Subscription> = emptyList(),
    val goals: List<SavingsGoal> = emptyList(),
    val installments: List<InstallmentPlan> = emptyList(),
) {
    fun nextId(): Long =
        ((subscriptions.map { it.id } + goals.map { it.id } + installments.map { it.id }).maxOrNull() ?: 0L) + 1
}

fun Money.add(amount: BigDecimal, currency: Currency): Money = when (currency) {
    Currency.ARS -> copy(ars = ars + amount, count = count + 1)
    Currency.USD -> copy(usd = usd + amount, count = count + 1)
}

operator fun Money.plus(o: Money): Money = Money(ars + o.ars, usd + o.usd, count + o.count)

val Money.isZero: Boolean get() = ars.signum() == 0 && usd.signum() == 0

// ---------- Suscripciones ----------

enum class Period(val months: Int, val label: String) {
    MONTHLY(1, "Mensual"),
    BIMONTHLY(2, "Bimestral"),
    QUARTERLY(3, "Trimestral"),
    HALF_YEARLY(6, "Semestral"),
    YEARLY(12, "Anual"),
}

data class Subscription(
    val id: Long,
    val name: String,
    val amount: BigDecimal,
    val currency: Currency,
    val period: Period,
    val next: LocalDate,
    /** Día original de renovación, para que una del 31 vuelva al 31 después de pasar por febrero. */
    val anchorDay: Int,
    val category: String,
    val paymentMethod: String,
    /** Si está activo, el gasto se carga solo el día que se renueva. */
    val auto: Boolean,
    val paused: Boolean,
)

val Subscription.monthlyCost: BigDecimal
    get() = amount.divide(BigDecimal(period.months), 2, RoundingMode.HALF_UP)

fun Subscription.advanced(): Subscription {
    val m = YearMonth.from(next).plusMonths(period.months.toLong())
    return copy(next = m.atDay(minOf(anchorDay, m.lengthOfMonth())))
}

/** Si la fecha ya pasó, la corre hasta la primera renovación de hoy en adelante (sin cargar gastos). */
fun Subscription.rolledTo(today: LocalDate): Subscription {
    var s = this
    while (s.next < today) s = s.advanced()
    return s
}

fun Subscription.isDue(today: LocalDate): Boolean = !paused && next <= today

fun Subscription.toExpense(): Expense =
    Expense(0, next, name, category.ifBlank { "Suscripciones" }, amount, currency, paymentMethod, "")

fun List<Subscription>.monthlyTotal(): Money =
    filterNot { it.paused }.fold(Money()) { acc, s -> acc.add(s.monthlyCost, s.currency) }

/** Carga los gastos de las suscripciones automáticas que ya se renovaron y las deja en su próxima fecha. */
fun processAutoRenewals(subs: List<Subscription>, today: LocalDate): Pair<List<Subscription>, List<Expense>> {
    val created = ArrayList<Expense>()
    val updated = subs.map { sub ->
        var s = sub
        if (s.auto) while (s.isDue(today)) {
            created.add(s.toExpense())
            s = s.advanced()
        }
        s
    }
    return updated to created
}

// ---------- Metas de ahorro ----------

data class SavingMove(val date: LocalDate, val amount: BigDecimal)

data class SavingsGoal(
    val id: Long,
    val name: String,
    val target: BigDecimal,
    val currency: Currency,
    val deadline: LocalDate?,
    val moves: List<SavingMove>,
)

private val DAYS_PER_MONTH = BigDecimal("30.4375")

class GoalStatus(
    val saved: BigDecimal,
    val left: BigDecimal,
    /** De 0 a 1. */
    val progress: Float,
    /** Promedio ahorrado por mes desde el primer aporte; null si todavía no hay aportes. */
    val pace: BigDecimal?,
    /** Cuándo se llega con el ritmo actual; null si no se puede calcular. */
    val eta: LocalDate?,
    /** Cuánto hay que poner por mes para llegar a la fecha límite; null si no hay fecha, ya pasó o ya se llegó. */
    val neededPerMonth: BigDecimal?,
    val overdue: Boolean,
) {
    val done: Boolean get() = left.signum() == 0
}

fun SavingsGoal.status(today: LocalDate): GoalStatus {
    val saved = moves.fold(BigDecimal.ZERO) { a, m -> a + m.amount }.cents()
    val left = (target - saved).max(BigDecimal.ZERO).cents()
    val progress = if (target.signum() <= 0) 1f
    else saved.divide(target, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)
    val first = moves.minOfOrNull { it.date }
    val pace = first?.let {
        // Con menos de un mes de historia, lo ahorrado hasta ahora cuenta como un mes.
        val months = BigDecimal(ChronoUnit.DAYS.between(it, today)).divide(DAYS_PER_MONTH, 6, RoundingMode.HALF_UP).max(BigDecimal.ONE)
        saved.divide(months, 2, RoundingMode.HALF_UP)
    }
    val eta = if (left.signum() > 0 && pace != null && pace.signum() > 0) {
        val days = left.multiply(DAYS_PER_MONTH).divide(pace, 0, RoundingMode.CEILING)
        // Más de 100 años no le sirve a nadie.
        if (days <= BigDecimal(36_500)) today.plusDays(days.toLong()) else null
    } else null
    val overdue = deadline != null && left.signum() > 0 && deadline < today
    val needed = if (deadline != null && left.signum() > 0 && !overdue) {
        val months = BigDecimal(ChronoUnit.DAYS.between(today, deadline)).divide(DAYS_PER_MONTH, 6, RoundingMode.HALF_UP).max(BigDecimal.ONE)
        left.divide(months, 2, RoundingMode.HALF_UP).min(left)
    } else null
    return GoalStatus(saved, left, progress, pace, eta, needed, overdue)
}

// ---------- Cuotas ----------

data class InstallmentPlan(
    val id: Long,
    val name: String,
    val total: BigDecimal,
    val count: Int,
    val paid: Int,
    val firstMonth: YearMonth,
    val currency: Currency,
    val category: String,
    val paymentMethod: String,
)

/** Monto de la cuota [n] (desde 1). La última absorbe los centavos del redondeo. */
fun InstallmentPlan.amountOf(n: Int): BigDecimal {
    val base = total.divide(BigDecimal(count), 2, RoundingMode.DOWN)
    return if (n < count) base else (total - base.multiply(BigDecimal(count - 1))).cents()
}

fun InstallmentPlan.monthOf(n: Int): YearMonth = firstMonth.plusMonths((n - 1).toLong())

val InstallmentPlan.finished: Boolean get() = paid >= count

fun InstallmentPlan.remaining(): BigDecimal =
    (paid + 1..count).fold(BigDecimal.ZERO) { a, n -> a + amountOf(n) }

/** Gasto que corresponde a la próxima cuota sin pagar. */
fun InstallmentPlan.nextExpense(today: LocalDate): Expense {
    val n = paid + 1
    return Expense(0, today, "$name (cuota $n/$count)", category, amountOf(n), currency, paymentMethod, "")
}

class DueItem(val plan: InstallmentPlan, val number: Int, val overdue: Boolean) {
    val amount: BigDecimal get() = plan.amountOf(number)
}

class MonthDue(val month: YearMonth, val total: Money, val items: List<DueItem>)

/**
 * Lo que queda por pagar mes a mes, desde [current] hasta la última cuota.
 * Las cuotas de meses anteriores que siguen sin pagar se suman al mes actual.
 */
fun List<InstallmentPlan>.dueByMonth(current: YearMonth): List<MonthDue> {
    val items = flatMap { p ->
        (p.paid + 1..p.count).map { n ->
            val m = p.monthOf(n)
            maxOf(m, current) to DueItem(p, n, m < current)
        }
    }
    if (items.isEmpty()) return emptyList()
    val byMonth = items.groupBy({ it.first }, { it.second })
    val last = byMonth.keys.max()
    return generateSequence(current) { it.plusMonths(1) }.takeWhile { it <= last }.map { m ->
        val list = byMonth[m].orEmpty()
        MonthDue(m, list.fold(Money()) { a, i -> a.add(i.amount, i.plan.currency) }, list)
    }.toList()
}

// ---------- Resumen y carga rápida ----------

/** Lo que falta pagar en el mes de [today]: cuotas y suscripciones que todavía no se renovaron. */
fun Plan.upcomingThisMonth(today: LocalDate): Money {
    val month = YearMonth.from(today)
    val cuotas = installments.dueByMonth(month).firstOrNull { it.month == month }?.total ?: Money()
    val subs = subscriptions.filter { !it.paused && YearMonth.from(it.next) <= month }
        .fold(Money()) { a, s -> a.add(s.amount, s.currency) }
    return cuotas + subs
}

private val CUOTA = Regex("\\(cuota \\d+/\\d+\\)$")

/** Gastos que se repiten igual (mismo monto, categoría y descripción) para volver a cargarlos con un toque. */
fun List<Expense>.frequent(today: LocalDate, max: Int = 6): List<Expense> =
    filter { it.date >= today.minusDays(120) && it.category != "Suscripciones" && !CUOTA.containsMatchIn(it.description) }
        .groupBy { listOf(it.description, it.category, it.amount.cents(), it.currency) }
        .values
        .filter { it.size >= 2 }
        .sortedWith(compareByDescending<List<Expense>> { it.size }.thenByDescending { l -> l.maxOf { it.date } })
        .take(max)
        .map { l -> l.maxWith(compareBy<Expense> { it.date }.thenBy { it.id }) }

/** Categorías con las más usadas primero. */
fun List<Expense>.categoriesByUse(today: LocalDate): List<String> {
    val uses = filter { it.date >= today.minusDays(120) }.groupingBy { it.category }.eachCount()
    val all = (DEFAULT_CATEGORIES + map { it.category }).filter { it.isNotBlank() }.distinct()
    return all.sortedByDescending { uses[it] ?: 0 }
}

fun List<Expense>.paymentMethods(): List<String> =
    (DEFAULT_PAYMENT_METHODS + map { it.paymentMethod }).filter { it.isNotBlank() }.distinct()
