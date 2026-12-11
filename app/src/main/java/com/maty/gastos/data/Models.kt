package com.maty.gastos.data

import java.math.BigDecimal
import java.time.LocalDate

enum class Currency(val code: String) {
    ARS("ARS"),
    USD("USD");

    companion object {
        fun fromCode(code: String): Currency? = entries.firstOrNull { it.code == code }
    }
}

data class Expense(
    val id: Long,
    val date: LocalDate,
    val description: String,
    val category: String,
    val amount: BigDecimal,
    val currency: Currency,
    val paymentMethod: String,
    val notes: String,
)

/** Listas de la hoja "Categorías" de la planilla, como punto de partida. */
val DEFAULT_CATEGORIES = listOf(
    "Supermercado", "Comida afuera", "Transporte", "Vivienda", "Servicios", "Salud",
    "Educación", "Impuestos", "Suscripciones", "Entretenimiento", "Ropa", "Regalos",
    "Ahorro e inversión", "Otros",
)

val DEFAULT_PAYMENT_METHODS = listOf("Efectivo", "Débito", "Crédito", "Transferencia", "Mercado Pago")
