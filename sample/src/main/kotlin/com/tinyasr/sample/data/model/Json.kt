package com.tinyasr.sample.data.model

internal sealed class JsonValue
internal class JsonObject(val values: Map<String, JsonValue>) : JsonValue() {
    operator fun get(key: String): JsonValue = values[key] ?: throw JsonParseException("missing key: $key")
    fun opt(key: String): JsonValue? = values[key]
}
internal class JsonArray(val items: List<JsonValue>) : JsonValue()
internal class JsonString(val value: String) : JsonValue()
internal class JsonNumber(val raw: String) : JsonValue() {
    val double: Double get() = raw.toDoubleOrNull() ?: throw JsonParseException("bad number: $raw")
    val int: Int get() = raw.toIntOrNull() ?: throw JsonParseException("not an int: $raw")
    val long: Long get() = raw.toLongOrNull() ?: throw JsonParseException("not a long: $raw")
    val float: Float get() = raw.toFloatOrNull() ?: throw JsonParseException("not a float: $raw")
}
internal class JsonBool(val value: Boolean) : JsonValue()
internal object JsonNull : JsonValue()
internal class JsonParseException(message: String) : Exception(message)

internal fun JsonValue.asObject(): JsonObject = this as? JsonObject ?: throw JsonParseException("expected object")
internal fun JsonValue.asArray(): JsonArray = this as? JsonArray ?: throw JsonParseException("expected array")
internal fun JsonValue.asString(): String = (this as? JsonString)?.value ?: throw JsonParseException("expected string")
internal fun JsonValue.asBool(): Boolean = (this as? JsonBool)?.value ?: throw JsonParseException("expected boolean")
internal fun JsonValue.asNumber(): JsonNumber = this as? JsonNumber ?: throw JsonParseException("expected number")
internal fun JsonValue.asInt(): Int = asNumber().int
internal fun JsonValue.asLong(): Long = asNumber().long
internal fun JsonValue.asFloat(): Float = asNumber().float
internal fun JsonValue.asDouble(): Double = asNumber().double

internal fun JsonObject.string(key: String): String = this[key].asString()
internal fun JsonObject.int(key: String): Int = this[key].asInt()
internal fun JsonObject.long(key: String): Long = this[key].asLong()
internal fun JsonObject.float(key: String): Float = this[key].asFloat()
internal fun JsonObject.bool(key: String): Boolean = this[key].asBool()
internal fun JsonObject.obj(key: String): JsonObject = this[key].asObject()
internal fun JsonObject.array(key: String): JsonArray = this[key].asArray()
internal fun JsonObject.optString(key: String): String? = opt(key)?.let { if (it is JsonNull) null else it.asString() }
internal fun JsonObject.optBool(key: String): Boolean? = opt(key)?.let { if (it is JsonNull) null else it.asBool() }
internal fun JsonObject.optLong(key: String): Long? = opt(key)?.let { if (it is JsonNull) null else it.asLong() }
internal fun JsonObject.stringList(key: String): List<String> = array(key).items.map { it.asString() }

internal object Json {
    fun parse(text: String): JsonValue {
        val p = Parser(text)
        val v = p.value(0)
        p.skipWs()
        if (p.pos != text.length) throw JsonParseException("trailing content at ${p.pos}")
        return v
    }

    private class Parser(val s: String) {
        var pos = 0

        fun skipWs() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\t' || s[pos] == '\n' || s[pos] == '\r')) pos++
        }

        fun value(depth: Int): JsonValue {
            if (depth > 64) throw JsonParseException("nesting too deep")
            skipWs()
            if (pos >= s.length) throw JsonParseException("unexpected end")
            return when (val c = s[pos]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> JsonString(str())
                't' -> { literal("true"); JsonBool(true) }
                'f' -> { literal("false"); JsonBool(false) }
                'n' -> { literal("null"); JsonNull }
                else -> if (c == '-' || c in '0'..'9') number() else throw JsonParseException("unexpected '${c}' at $pos")
            }
        }

        fun literal(word: String) {
            if (!s.startsWith(word, pos)) throw JsonParseException("bad literal at $pos")
            pos += word.length
        }

        fun number(): JsonNumber {
            val start = pos
            if (s[pos] == '-') pos++
            if (pos >= s.length) throw JsonParseException("bad number at $start")
            if (s[pos] == '0') {
                pos++
            } else if (s[pos] in '1'..'9') {
                while (pos < s.length && s[pos] in '0'..'9') pos++
            } else throw JsonParseException("bad number at $start")
            if (pos < s.length && s[pos] == '.') {
                pos++
                val d0 = pos
                while (pos < s.length && s[pos] in '0'..'9') pos++
                if (pos == d0) throw JsonParseException("bad fraction at $start")
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                val e0 = pos
                while (pos < s.length && s[pos] in '0'..'9') pos++
                if (pos == e0) throw JsonParseException("bad exponent at $start")
            }
            return JsonNumber(s.substring(start, pos))
        }

        fun str(): String {
            if (s[pos] != '"') throw JsonParseException("expected string at $pos")
            pos++
            val b = StringBuilder()
            while (true) {
                if (pos >= s.length) throw JsonParseException("unterminated string")
                val c = s[pos++]
                when {
                    c == '"' -> return b.toString()
                    c == '\\' -> {
                        if (pos >= s.length) throw JsonParseException("bad escape")
                        when (val e = s[pos++]) {
                            '"' -> b.append('"')
                            '\\' -> b.append('\\')
                            '/' -> b.append('/')
                            'b' -> b.append('\b')
                            'f' -> b.append('\u000c')
                            'n' -> b.append('\n')
                            'r' -> b.append('\r')
                            't' -> b.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw JsonParseException("bad unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: throw JsonParseException("bad unicode escape")
                                b.append(code.toChar())
                                pos += 4
                            }
                            else -> throw JsonParseException("bad escape '\\$e'")
                        }
                    }
                    c < ' ' -> throw JsonParseException("control character in string")
                    else -> b.append(c)
                }
            }
        }

        fun obj(depth: Int): JsonObject {
            pos++ // {
            val m = LinkedHashMap<String, JsonValue>()
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return JsonObject(m) }
            while (true) {
                skipWs()
                if (pos >= s.length || s[pos] != '"') throw JsonParseException("expected key at $pos")
                val k = str()
                if (m.containsKey(k)) throw JsonParseException("duplicate object key: $k")
                skipWs()
                if (pos >= s.length || s[pos] != ':') throw JsonParseException("expected ':' at $pos")
                pos++
                m[k] = value(depth + 1)
                skipWs()
                if (pos >= s.length) throw JsonParseException("unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return JsonObject(m) }
                    else -> throw JsonParseException("expected ',' or '}' at $pos")
                }
            }
        }

        fun arr(depth: Int): JsonArray {
            pos++ // [
            val l = ArrayList<JsonValue>()
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return JsonArray(l) }
            while (true) {
                l.add(value(depth + 1))
                skipWs()
                if (pos >= s.length) throw JsonParseException("unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return JsonArray(l) }
                    else -> throw JsonParseException("expected ',' or ']' at $pos")
                }
            }
        }
    }
}
