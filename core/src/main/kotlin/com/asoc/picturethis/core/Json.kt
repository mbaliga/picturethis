package com.asoc.picturethis.core

/** A small strict JSON reader and writer, so project files need no library. */
object Json {
    class ParseException(message: String) : Exception(message)

    fun write(value: Any?): String = StringBuilder().also { put(it, value) }.toString()

    private fun put(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v)
            is Float -> { require(!v.isNaN() && !v.isInfinite()); sb.append(v) }
            is Double -> { require(!v.isNaN() && !v.isInfinite()); sb.append(v) }
            is Number -> sb.append(v)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, x) in v) {
                    if (!first) sb.append(',')
                    first = false
                    quote(sb, k as String); sb.append(':'); put(sb, x)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                v.forEachIndexed { i, x -> if (i > 0) sb.append(','); put(sb, x) }
                sb.append(']')
            }
            else -> throw IllegalArgumentException("cannot write ${v::class}")
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c < ' ' -> sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> sb.append(c)
        }
        sb.append('"')
    }

    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value(0)
        p.space()
        if (p.i != text.length) throw ParseException("extra text at ${p.i}")
        return v
    }

    private class Parser(val s: String) {
        var i = 0
        fun space() { while (i < s.length && s[i] in " \t\r\n") i++ }
        fun fail(): Nothing = throw ParseException("unexpected input at $i")
        fun expect(c: Char) { if (i >= s.length || s[i] != c) fail(); i++ }

        fun value(depth: Int): Any? {
            if (depth > 32) throw ParseException("nested too deep")
            space()
            if (i >= s.length) fail()
            return when (s[i]) {
                '{' -> {
                    i++
                    val m = LinkedHashMap<String, Any?>()
                    space()
                    if (i < s.length && s[i] == '}') { i++; return m }
                    while (true) {
                        space(); val k = string(); space(); expect(':')
                        m[k] = value(depth + 1)
                        space()
                        if (i < s.length && s[i] == ',') { i++; continue }
                        expect('}'); return m
                    }
                    @Suppress("UNREACHABLE_CODE") m
                }
                '[' -> {
                    i++
                    val l = ArrayList<Any?>()
                    space()
                    if (i < s.length && s[i] == ']') { i++; return l }
                    while (true) {
                        l += value(depth + 1)
                        space()
                        if (i < s.length && s[i] == ',') { i++; continue }
                        expect(']'); return l
                    }
                    @Suppress("UNREACHABLE_CODE") l
                }
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        fun word(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) fail(); i += w.length; return v }

        fun number(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDoubleOrNull()?.takeIf { !it.isInfinite() && !it.isNaN() } ?: fail()
        }

        fun string(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) fail()
                when (val c = s[i++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) fail()
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                            'u' -> {
                                if (i + 4 > s.length) fail()
                                sb.append((s.substring(i, i + 4).toIntOrNull(16) ?: fail()).toChar()); i += 4
                            }
                            '"', '\\', '/' -> sb.append(e)
                            else -> fail()
                        }
                    }
                    else -> { if (c < ' ') fail(); sb.append(c) }
                }
            }
        }
    }
}
