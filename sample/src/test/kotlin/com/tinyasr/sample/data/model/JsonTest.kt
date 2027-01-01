package com.tinyasr.sample.data.model

import org.junit.Assert.*
import org.junit.Test

class JsonTest {
    @Test fun parsesObjectsArraysEscapesAndNumbers() {
        val v = Json.parse("""{"s":"hi\n\"there\"\u263A","i":-42,"l":9007199254740993,"f":1.5,"t":true,"n":null,"a":[1,"x",false],"o":{"k":"v"}}""").asObject()
        assertEquals("hi\n\"there\"\u263A", v.string("s"))
        assertEquals(-42, v.int("i"))
        assertEquals(9007199254740993L, v.long("l"))
        assertEquals(1.5f, v.float("f"), 0f)
        assertEquals(1.5, Json.parse("1.5").asNumber().double, 0.0)
        assertTrue(v.bool("t"))
        assertNull(v.optString("n"))
        assertNull(v.optBool("n"))
        val a = v.array("a")
        assertEquals(3, a.items.size)
        assertEquals("x", a.items[1].asString())
        assertFalse(a.items[2].asBool())
        assertEquals("v", v.obj("o").string("k"))
        assertEquals(listOf("x"), Json.parse("{\"xs\":[\"x\"]}").asObject().stringList("xs"))
        assertEquals(42.0, Json.parse("42").asNumber().double, 0.0)
        assertEquals(42f, Json.parse("42").asNumber().float, 0f)
        assertEquals(42L, Json.parse("42").asNumber().long)
    }

    @Test fun errorsAndEdgeCases() {
        fun bad(s: String, contains: String? = null) {
            try { Json.parse(s); fail("expected error for $s") }
            catch (e: JsonParseException) { if (contains != null) assertTrue(e.message!!.contains(contains)) }
        }
        bad("")
        bad("{")
        bad("{} trailing")
        bad("{\"a\":}")
        bad("{\"a\":\"\\q\"}")
        bad("{\"a\":\"\\u12\"}")
        bad("{\"a\":\"x")
        bad("{\"a\":[1,]}")
        bad("[1 2]")
        bad("{\"a\":1,}")
        bad("{\"a\":1,\"a\":2}", "duplicate")
        bad("tru")
        bad("nul")
        bad("fals")
        bad("01")
        bad("1.")
        bad("1e")
        bad("-")
        bad("[" .repeat(70) + "]".repeat(70))
        val empty = Json.parse("{}").asObject()
        try { empty.string("x"); fail() } catch (_: JsonParseException) {}
        try { empty.int("x"); fail() } catch (_: JsonParseException) {}
        try { empty.long("x"); fail() } catch (_: JsonParseException) {}
        try { empty.float("x"); fail() } catch (_: JsonParseException) {}
        try { empty.bool("x"); fail() } catch (_: JsonParseException) {}
        try { empty.obj("x"); fail() } catch (_: JsonParseException) {}
        try { empty.array("x"); fail() } catch (_: JsonParseException) {}
        try { Json.parse("\"x\"").asObject(); fail() } catch (_: JsonParseException) {}
        try { Json.parse("\"x\"").asInt(); fail() } catch (_: JsonParseException) {}
        try { JsonNumber("x").int; fail() } catch (_: JsonParseException) {}
        try { Json.parse("\"x\"").asNumber(); fail() } catch (_: JsonParseException) {}
        assertTrue(Json.parse("\"\\b\\f\\r\\t\\/\\\\\"").asString().isNotEmpty())
        assertEquals(JsonNull, Json.parse("null"))
        assertEquals("v", Json.parse("{\"a\":null,\"b\":2,\"c\":\"v\"}").asObject().string("c"))
    }
}
