package com.tinyasr.android

import com.tinyasr.android.internal.*
import org.junit.Assert.*
import org.junit.Test

class JsonTest {
    @Test fun parsesScalarsAndStructures() {
        val v = Json.parse("""{"a":1,"b":-2.5,"c":"x\n\u00e9\ud83d\ude00","d":true,"e":null,"f":[1,2,3],"g":{"h":"سلام"}}""")
        val o = v.asObject()
        assertEquals(1, o["a"].asInt())
        assertEquals(-2.5, o["b"].asDouble(), 0.0)
        assertEquals("x\né😀", o["c"].asString())
        assertTrue(o["d"].asBool())
        assertNull(o.opt("e")?.takeIf { it !is JsonNull })
        assertTrue(o["e"] is JsonNull)
        assertEquals(listOf(1, 2, 3), o["f"].asArray().items.map { it.asInt() })
        assertEquals("سلام", o["g"].asObject()["h"].asString())
        assertEquals(1, o["a"].asLong())
        assertEquals(1f, o["a"].asFloat())
        assertThrows(JsonParseException::class.java) { o["missing"] }
        assertThrows(JsonParseException::class.java) { o["c"].asInt() }
        assertThrows(JsonParseException::class.java) { o["g"].asArray() }
        assertThrows(JsonParseException::class.java) { o["a"].asObject() }
        assertThrows(JsonParseException::class.java) { o["a"].asString() }
        assertThrows(JsonParseException::class.java) { o["a"].asBool() }
    }

    @Test fun rejectsBadInput() {
        for (bad in listOf("", " ", "{", "[1,]", "\"abc", "{\"a\":}", "tru", "01", "{\"a\":1,}", "\"\\u12\"", "[\"\\x\"]", "{\"a\" 1}")) {
            try { Json.parse(bad); fail("parsed: $bad") } catch (e: JsonParseException) { assertTrue(e.message!!.isNotEmpty()) }
        }
        // nesting limit
        val deep = "[".repeat(100) + "]".repeat(100)
        assertThrows(JsonParseException::class.java) { Json.parse(deep) }
    }

    @Test fun escapesAndErrorPaths() {
        assertEquals("\"\\/\b\u000c\n\r\t", Json.parse("\"\\\"\\\\\\/\\b\\f\\n\\r\\t\"").asString())
        assertEquals(JsonNull, Json.parse("null"))
        assertEquals(-0.25f, Json.parse("-0.25").asFloat())
        assertThrows(JsonParseException::class.java) { Json.parse("{\"a\":1} trailing") }
        assertThrows(JsonParseException::class.java) { Json.parse("{\"a\":1").asObject() }
        assertThrows(JsonParseException::class.java) { Json.parse("\"\\uZZZZ\"") }
        assertThrows(JsonParseException::class.java) { Json.parse("[\"a\"") }
        assertThrows(JsonParseException::class.java) { Json.parse("123abc") }
        assertThrows(JsonParseException::class.java) { Json.parse("1.") }
        assertEquals("\u0000", Json.parse("\"\\u0000\"").asString())
    }
}
