package ir.example.diabetesapp.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonTest {
    @Test fun roundTripPreservesUnknownFieldsAndNumbers() {
        val src = """{"a":1,"dose":1.20,"big":1234567890123,"s":"متن \"x\"","n":null,"arr":[true,2.5]}"""
        val parsed = Json.parse(src).asObject()!!
        assertEquals("1.20", (parsed["dose"] as JsonNumber).raw)
        assertEquals(src, Json.stringify(parsed))
    }

    @Test fun canonicalSortsKeys() {
        val v = Json.parse("""{"b":1,"a":{"d":4,"c":3}}""")
        assertEquals("""{"a":{"c":3,"d":4},"b":1}""", Json.stringify(v, canonical = true))
    }

    @Test fun rejectsGarbage() {
        assertNull(Json.parseOrNull("{oops"))
        assertNull(Json.parseOrNull(""))
        assertNull(Json.parseOrNull(null))
        assertTrue(runCatching { Json.parse("[1,]") }.isFailure)
        assertTrue(runCatching { Json.parse("""{"a":01}""") }.isFailure)
    }

    @Test fun unicodeEscapesAndSurrogates() {
        val v = Json.parse("""{"s":"\u0633\u0644\u0627\u0645 \ud83d\ude00"}""")
            .asObject()!!.str("s")!!
        assertTrue(v.startsWith("سلام"))
        assertEquals(v, Json.parse(Json.stringify(mapOf("s" to v))).asObject()!!.str("s"))
    }
}
