package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertEquals
import org.junit.Test

class JsonTest {
    @Test fun parsesNested() {
        val v = Json.parseObject("""{"a":[1,2.5,"xé\n"],"b":{"c":true,"d":null}}""")
        assertEquals(listOf(1.0, 2.5, "xé\n"), v["a"])
        assertEquals(mapOf("c" to true, "d" to null), v["b"])
    }

    @Test fun roundTrip() {
        val m = mapOf("s" to "a\"b\\c\u0001", "n" to 3, "l" to listOf(true, null), "o" to mapOf("k" to "ש"))
        assertEquals(m.toString(), Json.parseObject(Json.write(m)).let {
            mapOf("s" to it["s"], "n" to (it["n"] as Double).toInt(), "l" to it["l"], "o" to it["o"])
        }.toString())
    }

    @Test fun byteOrderMarkAllowed() { assertEquals(mapOf<String, Any?>(), Json.parse("﻿{}")) }

    @Test(expected = JsonException::class) fun trailingGarbage() { Json.parse("{} x") }
    @Test(expected = JsonException::class) fun unterminated() { Json.parse("{\"a\":\"b") }
    @Test(expected = JsonException::class) fun tooDeep() { Json.parse("[".repeat(100) + "]".repeat(100)) }
}
