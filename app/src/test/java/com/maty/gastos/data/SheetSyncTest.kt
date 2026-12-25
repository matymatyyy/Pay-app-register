package com.maty.gastos.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.net.InetAddress
import java.net.ServerSocket
import java.time.LocalDate
import kotlin.concurrent.thread

class SheetSyncTest {
    private val e = Expense(7, LocalDate.of(2026, 12, 25), "Pan dulce ñ", "Supermercado", BigDecimal("1500.5"), Currency.ARS, "Débito", "")

    @Test fun urls() {
        val ok = "https://script.google.com/macros/s/AKfy_cb-123/exec"
        assertEquals(ok, cleanScriptUrl("  $ok?x=1 "))
        assertEquals("https://script.google.com/a/macros/mail.com/s/AK/exec", cleanScriptUrl("https://script.google.com/a/macros/mail.com/s/AK/exec"))
        assertNull(cleanScriptUrl("https://script.google.com/macros/s/AK/dev"))
        assertNull(cleanScriptUrl("http://script.google.com/macros/s/AK/exec"))
        assertNull(cleanScriptUrl("https://script.google.com.malo.com/macros/s/AK/exec"))
        assertNull(cleanScriptUrl("https://docs.google.com/spreadsheets/d/1/edit"))
    }

    @Test fun stateRoundTrip() {
        val f = File.createTempFile("sync", ".json")
        val st = SyncStore(f)
        st.save(SyncState("u", "k", listOf(SyncOp("a", OpType.UPDATE, listOf(e), e.copy(amount = BigDecimal("2")))), 5, "x"))
        val b = st.load()
        assertEquals("k", b.key); assertEquals(5L, b.lastOk)
        assertEquals(e.copy(id = 0, amount = BigDecimal("1500.50")), b.ops.single().rows.single())
        assertEquals(BigDecimal("2.00"), b.ops.single().old!!.amount)
        f.delete()
    }

    /** Imita a Apps Script: el POST contesta 302 y la respuesta se lee con GET en otra dirección. */
    private fun withServer(reply: String, status: Int = 200, block: (String, List<String>) -> Unit) {
        val log = java.util.Collections.synchronizedList(ArrayList<String>())
        val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                s.use {
                    val input = it.getInputStream()
                    fun line(): String {
                        val sb = StringBuilder()
                        while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }
                        return sb.toString()
                    }
                    val request = line().split(" ")
                    var length = 0
                    while (true) {
                        val h = line()
                        if (h.isEmpty()) break
                        if (h.startsWith("Content-Length:", ignoreCase = true)) length = h.substringAfter(':').trim().toInt()
                    }
                    val body = ByteArray(length)
                    var n = 0
                    while (n < length) { val r = input.read(body, n, length - n); if (r < 0) break; n += r }
                    log.add(request[0] + " " + body.toString(Charsets.UTF_8))
                    val out = it.getOutputStream()
                    if (request[1] == "/exec") {
                        out.write("HTTP/1.1 302 Found\r\nLocation: /echo\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    } else {
                        val b = reply.toByteArray()
                        out.write("HTTP/1.1 $status X\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(b)
                    }
                    out.flush()
                }
            }
        }
        server.use { block("http://127.0.0.1:${it.localPort}/exec", log) }
    }

    @Test fun sendsAndFollowsRedirect() = withServer("""{"ok":true,"resultados":[{"id":"a","agregadas":2},{"id":"b","problema":"no está"}]}""") { url, log ->
        val r = SheetClient(3000).send(url, "clave", listOf(SyncOp("a", OpType.ADD, listOf(e))))
        assertEquals(2, r.added); assertEquals(listOf("no está"), r.problems)
        val sent = JSONObject(log[0].removePrefix("POST "))
        assertEquals("clave", sent.getString("key"))
        val row = sent.getJSONArray("ops").getJSONObject(0).getJSONArray("filas").getJSONObject(0)
        assertEquals("1500.50", row.getString("monto")); assertEquals("2026-12-25", row.getString("fecha")); assertEquals("Pan dulce ñ", row.getString("descripcion"))
        assertEquals("GET ", log[1])   // la clave no viaja en la redirección
    }

    private fun errorOf(url: String): String = try {
        SheetClient(1500).send(url, "k", emptyList()); fail("debía fallar"); ""
    } catch (x: SheetException) { x.message!! }

    @Test fun errors() {
        withServer("""{"ok":false,"error":"clave"}""") { u, _ -> assertTrue(errorOf(u).startsWith("La clave no coincide")) }
        withServer("<html>error</html>") { u, _ -> assertTrue(errorOf(u).contains("no entiendo")) }
        withServer("", 404) { u, _ -> assertTrue(errorOf(u).contains("/exec")) }
        withServer("", 403) { u, _ -> assertTrue(errorOf(u).contains("Cualquier persona")) }
        assertTrue(errorOf("http://127.0.0.1:1/exec").startsWith("Sin conexión"))
    }
}
