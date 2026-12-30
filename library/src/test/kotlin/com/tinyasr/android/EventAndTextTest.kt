package com.tinyasr.android

import com.tinyasr.android.internal.*
import org.junit.Assert.*
import org.junit.Test

class EventAndTextTest {
    private fun w(t: String, s: Float = 0f, e: Float = 1f, j: Boolean = false) = TranscriptionWord(t, s, e, j)

    @Test fun parsesNativeEvents() {
        val json = """[{"type":"commit","words":[{"text":"Hello,","start":0.52,"end":0.90}]},{"type":"replace","words":[{"text":"سلام","start":0.00,"end":0.40,"join":true}]},{"type":"partial","open":[{"text":"a","start":0.10,"end":0.20}],"tail":[{"text":"b","start":0.21,"end":0.30,"join":true}]},{"type":"eou","at":3.10,"p":0.930},{"type":"future","x":1}]"""
        val ev = NativeEventParser.parseEvents(json)
        assertEquals(4, ev.size)
        val c = ev[0] as NativeEvent.Commit
        assertEquals(listOf(w("Hello,", 0.52f, 0.90f)), c.words)
        val r = ev[1] as NativeEvent.Replace
        assertEquals("سلام", r.words[0].text); assertTrue(r.words[0].join)
        val p = ev[2] as NativeEvent.Partial
        assertEquals("a", p.open[0].text); assertEquals("b", p.tail[0].text); assertTrue(p.tail[0].join)
        val e = ev[3] as NativeEvent.Eou
        assertEquals(3.10f, e.atSeconds, 1e-4f); assertEquals(0.930f, e.probability, 1e-4f)
        assertEquals(emptyList<NativeEvent>(), NativeEventParser.parseEvents("[]"))
        assertEquals(listOf(w("x", 1f, 2f)), NativeEventParser.parseWords("""[{"text":"x","start":1.00,"end":2.00}]"""))
        assertThrows(JsonParseException::class.java) { NativeEventParser.parseEvents("{\"type\":\"commit\"}") }
        assertThrows(JsonParseException::class.java) { NativeEventParser.parseEvents("[{\"type\":\"commit\",\"words\":{}}]") }
        assertThrows(JsonParseException::class.java) { NativeEventParser.parseEvents("[{\"type\":\"eou\",\"at\":1}]") }
        assertThrows(JsonParseException::class.java) { NativeEventParser.parseWords("[{\"text\":\"x\"}]") }
        assertThrows(JsonParseException::class.java) { NativeEventParser.parseWords("[{\"text\":1,\"start\":0,\"end\":1}]") }
        assertThrows(JsonParseException::class.java) { NativeEventParser.parseWords("[{\"text\":\"x\",\"start\":\"bad\",\"end\":1}]") }
    }

    @Test fun textAssemblySpacingAndNewlines() {
        val words = listOf(w("Hello,"), w("world."), w("「"), w("你", j = true), w("好", j = true), w("」", j = true), w("\n"), w("\n\n"), w("next"))
        assertEquals("Hello, world. 「你好」", TextAssembler.textOf(words.take(6)))
        assertEquals("Hello,\nnext", TextAssembler.textOf(listOf(w("Hello,"), w("\n"), w("next"))))
        assertEquals("a\n\nb", TextAssembler.textOf(listOf(w("a"), w("\n\n"), w("b"))))
        assertEquals("hello world", TextAssembler.textOf(listOf(w("hello "), w("world"))))
        assertEquals("aب", TextAssembler.textOf(listOf(w("a"), w("ب", j = true))))
        assertEquals("", TextAssembler.textOf(emptyList()))
        assertEquals("x", TextAssembler.appendWord("", w("x")))
        assertEquals("x y", TextAssembler.appendWord("x", w("y")))
        assertEquals("xy", TextAssembler.appendWord("x", w("y", j = true)))
        assertEquals("x\n", TextAssembler.appendWord("x", w("\n")))
        assertEquals("x\n\ny", TextAssembler.appendWord("x\n\n", w("y")))
    }
}
