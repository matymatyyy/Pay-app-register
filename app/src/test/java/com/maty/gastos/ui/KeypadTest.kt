package com.maty.gastos.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class KeypadTest {
    private fun type(vararg keys: String) = keys.fold("") { a, k -> typeKey(a, k) }

    @Test fun keys() {
        assertEquals("15000", type("1", "5", "000"))
        assertEquals("5", type("0", "000", "5"))
        assertEquals("0,5", type(",", "5"))
        assertEquals("12,34", type("1", "2", ",", "3", ",", "4", "5"))
        assertEquals("1,00", type("1", ",", "000"))
        assertEquals("1000000000", type("1", "000", "000", "000", "000"))
    }
}
