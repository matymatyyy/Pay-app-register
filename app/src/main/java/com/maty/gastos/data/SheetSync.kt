package com.maty.gastos.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/*
 * Conexión opcional con la planilla de Google, sin cuenta de Google Cloud: el usuario pega en su planilla
 * un código de Apps Script (assets/planilla.gs) con una clave propia, y la app le manda los cambios.
 */

enum class OpType(val code: String) { ADD("add"), UPDATE("update"), DELETE("delete"), MISSING("missing") }

/** Un cambio para la planilla. MISSING lleva todos los gastos, y la planilla agrega solo los que no tiene. */
class SyncOp(val id: String, val type: OpType, val rows: List<Expense>, val old: Expense? = null)

data class SyncState(
    val url: String = "",
    val key: String = "",
    val ops: List<SyncOp> = emptyList(),
    /** Momento del último envío correcto (epoch ms), 0 si nunca. */
    val lastOk: Long = 0,
    val error: String = "",
) {
    val connected: Boolean get() = url.isNotEmpty()
}

private val random = SecureRandom()

fun randomToken(bytes: Int): String =
    ByteArray(bytes).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

/** Acepta solo la dirección de una aplicación web de Apps Script ya publicada. */
fun cleanScriptUrl(raw: String): String? {
    val s = raw.trim().substringBefore('?').substringBefore('#').trimEnd('/')
    return s.takeIf { Regex("https://script\\.google\\.com/(a/macros/[^/\\s]+|macros)/s/[A-Za-z0-9_-]+/exec").matches(it) }
}

private fun Expense.toRow(): JSONObject = JSONObject()
    .put("fecha", date.toString())
    .put("descripcion", description)
    .put("categoria", category)
    .put("monto", amount.cents().toPlainString())
    .put("moneda", currency.code)
    .put("medio", paymentMethod)
    .put("notas", notes)

private fun rowToExpense(o: JSONObject): Expense = Expense(
    0, java.time.LocalDate.parse(o.getString("fecha")), o.optString("descripcion"), o.optString("categoria"),
    java.math.BigDecimal(o.getString("monto")), Currency.fromCode(o.optString("moneda")) ?: Currency.ARS,
    o.optString("medio"), o.optString("notas"),
)

private fun SyncOp.toJson(): JSONObject {
    val o = JSONObject().put("id", id).put("tipo", type.code)
        .put("filas", JSONArray().also { a -> rows.forEach { a.put(it.toRow()) } })
    if (old != null) o.put("antes", old.toRow())
    return o
}

class SyncStore(private val file: File) {
    fun load(): SyncState {
        if (!file.exists()) return SyncState()
        return runCatching {
            val o = JSONObject(file.readText())
            val ops = o.optJSONArray("ops") ?: JSONArray()
            SyncState(
                url = o.optString("url"),
                key = o.optString("key"),
                lastOk = o.optLong("lastOk"),
                error = o.optString("error"),
                ops = (0 until ops.length()).mapNotNull { i ->
                    runCatching {
                        val p = ops.getJSONObject(i)
                        val rows = p.getJSONArray("filas")
                        SyncOp(
                            p.getString("id"),
                            OpType.entries.first { it.code == p.getString("tipo") },
                            (0 until rows.length()).map { rowToExpense(rows.getJSONObject(it)) },
                            p.optJSONObject("antes")?.let(::rowToExpense),
                        )
                    }.getOrNull()
                },
            )
        }.getOrDefault(SyncState())
    }

    fun save(s: SyncState) {
        val o = JSONObject().put("url", s.url).put("key", s.key).put("lastOk", s.lastOk).put("error", s.error)
            .put("ops", JSONArray().also { a -> s.ops.forEach { a.put(it.toJson()) } })
        file.writeAtomically(o.toString())
    }
}

class SheetException(message: String) : Exception(message)

/** Resultado de un envío: cuántas filas nuevas quedaron y qué cambios no se pudieron aplicar. */
class SheetReply(val added: Int, val problems: List<String>)

/** Habla con el Apps Script. Apps Script contesta con una redirección, que se lee con GET y sin reenviar la clave. */
class SheetClient(private val timeoutMs: Int = 30_000) {

    fun send(url: String, key: String, ops: List<SyncOp>): SheetReply {
        val body = JSONObject().put("key", key)
            .put("ops", JSONArray().also { a -> ops.forEach { a.put(it.toJson()) } })
        val text = post(url, body.toString())
        val o = runCatching { JSONObject(text) }.getOrNull()
            ?: throw SheetException("La planilla contestó algo que no entiendo. Revisá que el código esté implementado como aplicación web.")
        if (!o.optBoolean("ok")) throw SheetException(
            when (o.optString("error")) {
                "clave" -> "La clave no coincide. Volvé a copiar el código en la planilla e implementá una versión nueva."
                "ocupada" -> "La planilla está ocupada. Se reintenta solo."
                else -> "La planilla avisó un error: ${o.optString("error").take(160)}"
            },
        )
        var added = 0
        val problems = ArrayList<String>()
        val results = o.optJSONArray("resultados") ?: JSONArray()
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            added += r.optInt("agregadas")
            r.optString("problema").takeIf { it.isNotEmpty() }?.let(problems::add)
        }
        return SheetReply(added, problems)
    }

    private fun post(url: String, body: String): String {
        try {
            var c = open(url)
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            var hops = 0
            var current = URL(url)
            while (c.responseCode in 300..399) {
                val next = URL(current, c.getHeaderField("Location") ?: throw SheetException("La planilla no contestó."))
                c.disconnect()
                if (next.host == "accounts.google.com") throw SheetException(NOT_PUBLIC)
                if (++hops > 4 || next.protocol != current.protocol) throw SheetException("La planilla no contestó.")
                current = next
                c = open(next.toString())
            }
            val code = c.responseCode
            if (code == 401 || code == 403) throw SheetException(NOT_PUBLIC)
            if (code == 404) throw SheetException("No existe esa dirección. Revisá la URL que termina en /exec.")
            if (code != 200) throw SheetException("Google contestó con un error ($code). Se reintenta solo.")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.also { c.disconnect() }
        } catch (e: IOException) {
            throw SheetException("Sin conexión con la planilla. Se manda cuando vuelva internet y abras la app.")
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        useCaches = false
    }

    private companion object {
        const val NOT_PUBLIC = "La planilla pide iniciar sesión. En la implementación elegí Quién tiene acceso: Cualquier persona."
    }
}
