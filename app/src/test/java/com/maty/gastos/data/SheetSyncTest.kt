package com.maty.gastos.data

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.time.LocalDate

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
        val log = ArrayList<String>()
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/exec") { x ->
            log.add(x.requestMethod + " " + x.requestBody.readBytes().toString(Charsets.UTF_8))
            x.responseHeaders.add("Location", "/echo"); x.sendResponseHeaders(302, -1); x.close()
        }
        s.createContext("/echo") { x ->
            log.add(x.requestMethod + " " + x.requestBody.readBytes().toString(Charsets.UTF_8))
            val b = reply.toByteArray(); x.sendResponseHeaders(status, b.size.toLong()); x.responseBody.use { it.write(b) }
        }
        s.start()
        try { block("http://127.0.0.1:${s.address.port}/exec", log) } finally { s.stop(0) }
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
