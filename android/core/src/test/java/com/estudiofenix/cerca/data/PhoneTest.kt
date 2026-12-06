package com.estudiofenix.cerca.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Los mismos casos que server/test/phone.test.js: el móvil y el servidor tienen que dar la misma clave. */
class PhoneTest {
    private fun same(a: String, b: String) = assertEquals("$a == $b", Phone.matchKey(a), Phone.matchKey(b))

    @Test
    fun mismoNumeroEnCualquierPais() {
        same("+34 600 11 22 33", "600112233")
        same("0034 600 11 22 33", "600 11 22 33")
        same("+34 91 123 45 67", "911234567")
        same("+502 5123 4567", "5123 4567")
        same("+506 8312 3456", "83123456")
        same("+45 12 34 56 78", "12345678")
        same("+598 99 123 456", "099 123 456")
        same("+44 7911 123456", "07911 123456")
        same("+39 06 1234 5678", "06 1234 5678")
        same("+1 (212) 555-1234", "212-555-1234")
        same("+52 55 1234 5678", "55 1234 5678")
        same("+7 912 345 67 89", "8 912 345 67 89")
        assertNotEquals(Phone.matchKey("+34 600 11 22 33"), Phone.matchKey("+34 700 11 22 33"))
    }

    @Test
    fun lasClavesDeEspanaNoCambian() {
        for (n in listOf("+34 600 11 22 33", "600112233", "0034600112233", "+34 977 12 34 56", "91 123 45 67")) {
            assertEquals(n, n.filter { it.isDigit() }.takeLast(9), Phone.matchKey(n))
        }
        assertEquals("091", Phone.matchKey("091"))
        assertEquals("112", Phone.matchKey("112"))
        assertNull(Phone.matchKey("12"))
        assertNull(Phone.matchKey(null))
    }
}
