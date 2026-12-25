package com.maty.gastos.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/** Escribe el archivo completo aparte y lo renombra, así nunca queda a medias. */
internal fun File.writeAtomically(text: String) {
    val tmp = File(parentFile, "$name.tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) {
        delete()
        tmp.renameTo(this)
    }
}

private fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T): List<T> =
    if (this == null) emptyList()
    else (0 until length()).mapNotNull { i -> runCatching { f(getJSONObject(i)) }.getOrNull() }

private fun <T> List<T>.toArray(f: (T) -> JSONObject): JSONArray = JSONArray().also { a -> forEach { a.put(f(it)) } }

private fun currencyOf(o: JSONObject) = Currency.fromCode(o.optString("currency")) ?: Currency.ARS

/** Suscripciones, metas y cuotas en un JSON privado, separado del de gastos (que no cambia de formato). */
class PlanStore(private val file: File) {

    fun load(): Plan {
        if (!file.exists()) return Plan()
        return try {
            val root = JSONObject(file.readText())
            Plan(
                subscriptions = root.optJSONArray("subscriptions").mapObjects { o ->
                    val next = LocalDate.parse(o.getString("next"))
                    Subscription(
                        id = o.getLong("id"),
                        name = o.getString("name"),
                        amount = BigDecimal(o.getString("amount")),
                        currency = currencyOf(o),
                        period = Period.entries.firstOrNull { it.months == o.optInt("months") } ?: Period.MONTHLY,
                        next = next,
                        anchorDay = o.optInt("anchorDay", next.dayOfMonth),
                        category = o.optString("category"),
                        paymentMethod = o.optString("payment"),
                        auto = o.optBoolean("auto"),
                        paused = o.optBoolean("paused"),
                    )
                },
                goals = root.optJSONArray("goals").mapObjects { o ->
                    SavingsGoal(
                        id = o.getLong("id"),
                        name = o.getString("name"),
                        target = BigDecimal(o.getString("target")),
                        currency = currencyOf(o),
                        deadline = o.optString("deadline").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                        moves = o.optJSONArray("moves").mapObjects { m ->
                            SavingMove(LocalDate.parse(m.getString("date")), BigDecimal(m.getString("amount")))
                        },
                    )
                },
                installments = root.optJSONArray("installments").mapObjects { o ->
                    InstallmentPlan(
                        id = o.getLong("id"),
                        name = o.getString("name"),
                        total = BigDecimal(o.getString("total")),
                        count = o.getInt("count"),
                        paid = o.getInt("paid"),
                        firstMonth = YearMonth.parse(o.getString("firstMonth")),
                        currency = currencyOf(o),
                        category = o.optString("category"),
                        paymentMethod = o.optString("payment"),
                    )
                },
            )
        } catch (e: Exception) {
            file.renameTo(File(file.parentFile, file.name + ".corrupto"))
            Plan()
        }
    }

    fun save(plan: Plan) {
        val root = JSONObject()
            .put("subscriptions", plan.subscriptions.toArray { s ->
                JSONObject().put("id", s.id).put("name", s.name).put("amount", s.amount.toPlainString())
                    .put("currency", s.currency.code).put("months", s.period.months).put("next", s.next.toString())
                    .put("anchorDay", s.anchorDay).put("category", s.category).put("payment", s.paymentMethod)
                    .put("auto", s.auto).put("paused", s.paused)
            })
            .put("goals", plan.goals.toArray { g ->
                JSONObject().put("id", g.id).put("name", g.name).put("target", g.target.toPlainString())
                    .put("currency", g.currency.code).put("deadline", g.deadline?.toString().orEmpty())
                    .put("moves", g.moves.toArray { m ->
                        JSONObject().put("date", m.date.toString()).put("amount", m.amount.toPlainString())
                    })
            })
            .put("installments", plan.installments.toArray { p ->
                JSONObject().put("id", p.id).put("name", p.name).put("total", p.total.toPlainString())
                    .put("count", p.count).put("paid", p.paid).put("firstMonth", p.firstMonth.toString())
                    .put("currency", p.currency.code).put("category", p.category).put("payment", p.paymentMethod)
            })
        file.writeAtomically(root.toString())
    }
}
