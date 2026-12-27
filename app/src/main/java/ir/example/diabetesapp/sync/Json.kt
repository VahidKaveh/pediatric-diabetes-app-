package ir.example.diabetesapp.sync

/**
 * Minimal strict JSON codec, pure Kotlin (no Android, no third-party dep).
 *
 * Why not org.json: it is an Android stub in JVM unit tests, and the queue /
 * migration / backup logic must be unit-testable off-device. Why not a
 * serialization library: payloads are open-ended maps that must round-trip
 * unknown fields exactly (server may add fields the app does not model).
 *
 * Value model: Map<String, Any?>, List<Any?>, String, Boolean, null and
 * [JsonNumber]. Numbers keep their raw lexeme so an integer id or a dose
 * like 1.20 never silently becomes 1.2000000001 or 21.0 on re-serialize.
 */
class JsonNumber(val raw: String) {
    fun toDoubleOrNull(): Double? = raw.toDoubleOrNull()
    fun toLongOrNull(): Long? = raw.toLongOrNull()
    override fun equals(other: Any?): Boolean =
        other is JsonNumber && raw == other.raw
    override fun hashCode(): Int = raw.hashCode()
    override fun toString(): String = raw
}

class JsonParseException(message: String) : Exception(message)

object Json {
    private const val MAX_DEPTH = 200
    private const val MAX_LENGTH = 20_000_000

    fun parse(text: String): Any? {
        if (text.length > MAX_LENGTH) throw JsonParseException("JSON too large")
        val p = Parser(text)
        p.skipWs()
        val v = p.value(0)
        p.skipWs()
        if (!p.atEnd()) throw JsonParseException("trailing data at ${p.pos}")
        return v
    }

    /** Parse or null; never throws. For untrusted/legacy bytes. */
    fun parseOrNull(text: String?): Any? =
        if (text.isNullOrBlank()) null
        else try { parse(text) } catch (e: Exception) { null }

    fun stringify(value: Any?, canonical: Boolean = false): String {
        val sb = StringBuilder()
        write(sb, value, canonical, 0)
        return sb.toString()
    }

    private fun write(sb: StringBuilder, v: Any?, canonical: Boolean, depth: Int) {
        if (depth > MAX_DEPTH) throw JsonParseException("JSON too deep")
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (v) "true" else "false")
            is JsonNumber -> sb.append(v.raw)
            is Number -> sb.append(numberLexeme(v))
            is String -> writeString(sb, v)
            is Map<*, *> -> {
                sb.append('{')
                val entries = v.entries.map { it.key.toString() to it.value }
                val ordered = if (canonical) entries.sortedBy { it.first } else entries
                ordered.forEachIndexed { i, (k, value) ->
                    if (i > 0) sb.append(',')
                    writeString(sb, k); sb.append(':')
                    write(sb, value, canonical, depth + 1)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                v.forEachIndexed { i, item ->
                    if (i > 0) sb.append(',')
                    write(sb, item, canonical, depth + 1)
                }
                sb.append(']')
            }
            is Array<*> -> write(sb, v.asList(), canonical, depth)
            else -> writeString(sb, v.toString())
        }
    }

    private fun numberLexeme(n: Number): String = when (n) {
        is Double, is Float -> {
            val d = n.toDouble()
            require(d.isFinite()) { "non-finite number is not JSON" }
            if (d == d.toLong().toDouble() && kotlin.math.abs(d) < 1e15) {
                d.toLong().toString()
            } else d.toString()
        }
        else -> n.toString()
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            else -> if (c.code < 0x20) {
                sb.append("\\u%04x".format(c.code))
            } else sb.append(c)
        }
        sb.append('"')
    }

    private class Parser(private val s: String) {
        var pos = 0
        fun atEnd() = pos >= s.length
        fun skipWs() { while (pos < s.length && s[pos] in " \t\n\r") pos++ }
        private fun err(msg: String) = JsonParseException("$msg at $pos")

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw err("too deep")
            if (atEnd()) throw err("unexpected end")
            return when (s[pos]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) throw err("bad literal")
            pos += word.length
            return v
        }

        private fun obj(depth: Int): Map<String, Any?> {
            pos++ // {
            val out = LinkedHashMap<String, Any?>()
            skipWs()
            if (!atEnd() && s[pos] == '}') { pos++; return out }
            while (true) {
                skipWs()
                if (atEnd() || s[pos] != '"') throw err("expected object key")
                val key = string()
                skipWs()
                if (atEnd() || s[pos] != ':') throw err("expected ':'")
                pos++; skipWs()
                out[key] = value(depth + 1)
                skipWs()
                if (atEnd()) throw err("unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return out }
                    else -> throw err("expected ',' or '}'")
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            pos++ // [
            val out = ArrayList<Any?>()
            skipWs()
            if (!atEnd() && s[pos] == ']') { pos++; return out }
            while (true) {
                skipWs()
                out.add(value(depth + 1))
                skipWs()
                if (atEnd()) throw err("unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return out }
                    else -> throw err("expected ',' or ']'")
                }
            }
        }

        private fun string(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw err("unterminated string")
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) throw err("bad escape")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hi = hex4()
                                if (hi in 0xD800..0xDBFF &&
                                    pos + 1 < s.length && s[pos] == '\\' && s[pos + 1] == 'u'
                                ) {
                                    pos += 2
                                    val lo = hex4()
                                    if (lo in 0xDC00..0xDFFF) {
                                        sb.appendCodePoint(
                                            0x10000 + ((hi - 0xD800) shl 10) + (lo - 0xDC00),
                                        )
                                    } else { sb.append(hi.toChar()); sb.append(lo.toChar()) }
                                } else sb.append(hi.toChar())
                            }
                            else -> throw err("bad escape \\$e")
                        }
                    }
                    else -> {
                        if (c.code < 0x20) throw err("control char in string")
                        sb.append(c)
                    }
                }
            }
        }

        private fun hex4(): Int {
            if (pos + 4 > s.length) throw err("bad \\u escape")
            val v = s.substring(pos, pos + 4).toIntOrNull(16)
                ?: throw err("bad \\u escape")
            pos += 4
            return v
        }

        private fun number(): JsonNumber {
            val start = pos
            if (!atEnd() && s[pos] == '-') pos++
            if (atEnd() || !s[pos].isDigit()) throw err("bad number")
            if (s[pos] == '0') pos++ else while (!atEnd() && s[pos].isDigit()) pos++
            if (!atEnd() && s[pos] == '.') {
                pos++
                if (atEnd() || !s[pos].isDigit()) throw err("bad fraction")
                while (!atEnd() && s[pos].isDigit()) pos++
            }
            if (!atEnd() && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (!atEnd() && (s[pos] == '+' || s[pos] == '-')) pos++
                if (atEnd() || !s[pos].isDigit()) throw err("bad exponent")
                while (!atEnd() && s[pos].isDigit()) pos++
            }
            return JsonNumber(s.substring(start, pos))
        }
    }
}

/* ---- typed accessors over the value model ---- */

@Suppress("UNCHECKED_CAST")
fun Any?.asObject(): Map<String, Any?>? = this as? Map<String, Any?>
fun Any?.asList(): List<Any?>? = this as? List<Any?>
fun Map<String, Any?>.str(key: String): String? = this[key] as? String
fun Map<String, Any?>.bool(key: String): Boolean? = this[key] as? Boolean
fun Map<String, Any?>.num(key: String): Double? = when (val v = this[key]) {
    is JsonNumber -> v.toDoubleOrNull()
    is Number -> v.toDouble()
    else -> null
}
fun Map<String, Any?>.obj(key: String): Map<String, Any?>? = this[key].asObject()
fun Map<String, Any?>.list(key: String): List<Any?>? = this[key].asList()
