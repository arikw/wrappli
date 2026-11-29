package net.wzmn.wrappli.webmanifest

/**
 * A small JSON reader and writer, so this module (and the template app that uses it) needs no
 * JSON library. Objects become [Map], arrays [List], numbers [Double].
 */
object Json {
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipWs()
        val v = p.value()
        p.skipWs()
        if (!p.atEnd()) throw JsonException("trailing data at ${p.pos}")
        return v
    }

    fun parseObject(text: String): Map<String, Any?> =
        parse(text) as? Map<String, Any?> ?: throw JsonException("not a JSON object")

    fun write(value: Any?): String = StringBuilder().also { write(it, value) }.toString()

    private fun write(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v)
            is Number -> {
                val d = v.toDouble()
                if (d.isNaN() || d.isInfinite()) sb.append("null")
                else if (d == Math.rint(d) && Math.abs(d) < 1e15) sb.append(d.toLong()) else sb.append(d)
            }
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, value) in v) {
                    if (!first) sb.append(',')
                    first = false
                    quote(sb, k.toString()); sb.append(':'); write(sb, value)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in v) { if (!first) sb.append(','); first = false; write(sb, item) }
                sb.append(']')
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000c' -> sb.append("\\f")
                else -> if (c < ' ' || c == ' ' || c == ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var pos = 0
        private var depth = 0

        fun atEnd() = pos >= s.length
        fun skipWs() { while (pos < s.length && s[pos] in " \t\r\n﻿") pos++ }

        fun value(): Any? {
            if (atEnd()) throw JsonException("unexpected end")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw JsonException("unexpected '$c' at $pos")
            }
        }

        private fun enter() { if (++depth > 64) throw JsonException("too deep") }

        private fun obj(): Map<String, Any?> {
            enter(); pos++
            val m = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') { pos++; depth--; return m }
            while (true) {
                skipWs()
                if (peek() != '"') throw JsonException("expected key at $pos")
                val k = str()
                skipWs(); expect(':'); skipWs()
                m[k] = value()
                skipWs()
                when (next()) {
                    ',' -> continue
                    '}' -> { depth--; return m }
                    else -> throw JsonException("expected , or } at ${pos - 1}")
                }
            }
        }

        private fun arr(): List<Any?> {
            enter(); pos++
            val l = ArrayList<Any?>()
            skipWs()
            if (peek() == ']') { pos++; depth--; return l }
            while (true) {
                skipWs(); l += value(); skipWs()
                when (next()) {
                    ',' -> continue
                    ']' -> { depth--; return l }
                    else -> throw JsonException("expected , or ] at ${pos - 1}")
                }
            }
        }

        private fun str(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw JsonException("unterminated string")
                when (val c = s[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) throw JsonException("bad escape")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000c'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw JsonException("bad \\u escape")
                                sb.append(s.substring(pos, pos + 4).toInt(16).toChar()); pos += 4
                            }
                            else -> throw JsonException("bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun num(): Double {
            val start = pos
            if (peek() == '-') pos++
            while (!atEnd() && (s[pos].isDigit() || s[pos] in ".eE+-")) pos++
            return s.substring(start, pos).toDoubleOrNull() ?: throw JsonException("bad number at $start")
        }

        private fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) throw JsonException("unexpected token at $pos")
            pos += word.length
            return v
        }

        private fun peek(): Char? = if (atEnd()) null else s[pos]
        private fun next(): Char? = if (atEnd()) null else s[pos++]
        private fun expect(c: Char) { if (next() != c) throw JsonException("expected '$c' at ${pos - 1}") }
    }
}

class JsonException(message: String) : Exception(message)
