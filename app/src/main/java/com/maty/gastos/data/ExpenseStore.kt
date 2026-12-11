package com.maty.gastos.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

/** Guarda los gastos en un archivo JSON privado de la app (se escribe completo y se renombra, así no queda a medias). */
class ExpenseStore(private val file: File) {

    fun load(): List<Expense> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                runCatching {
                    val o = arr.getJSONObject(i)
                    Expense(
                        id = o.getLong("id"),
                        date = LocalDate.parse(o.getString("date")),
                        description = o.optString("description"),
                        category = o.optString("category"),
                        amount = BigDecimal(o.getString("amount")),
                        currency = Currency.fromCode(o.optString("currency")) ?: Currency.ARS,
                        paymentMethod = o.optString("payment"),
                        notes = o.optString("notes"),
                    )
                }.getOrNull()
            }
        } catch (e: Exception) {
            // Archivo dañado: lo dejamos aparte en vez de perderlo.
            file.renameTo(File(file.parentFile, file.name + ".corrupto"))
            emptyList()
        }
    }

    fun save(list: List<Expense>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("date", e.date.toString())
                    .put("description", e.description)
                    .put("category", e.category)
                    .put("amount", e.amount.toPlainString())
                    .put("currency", e.currency.code)
                    .put("payment", e.paymentMethod)
                    .put("notes", e.notes),
            )
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
