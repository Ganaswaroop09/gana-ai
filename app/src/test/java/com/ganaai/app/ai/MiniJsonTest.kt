package com.ganaai.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for the hand-written JSON used by the Gemini client. Pure JVM, no Android deps.
 */
class MiniJsonTest {

    @Test
    fun escapeHandlesQuotesAndNewlines() {
        assertEquals("a\\\"b", MiniJson.escape("a\"b"))
        assertEquals("line1\\nline2", MiniJson.escape("line1\nline2"))
        assertEquals("back\\\\slash", MiniJson.escape("back\\slash"))
    }

    @Test
    fun quoteWrapsAndEscapes() {
        assertEquals("\"hi there\"", MiniJson.quote("hi there"))
    }

    @Test
    fun parsesAFlatObject() {
        val parsed = MiniJson.parseObject("""{"reply":"hello","requiresConfirmation":false}""")
        assertEquals("hello", parsed?.get("reply"))
        assertEquals(false, parsed?.get("requiresConfirmation"))
    }

    @Test
    fun parsesNestedArraysAndObjects() {
        val parsed = MiniJson.parseObject(
            """{"actions":[{"type":"OPEN_APP","target":"WhatsApp"}],"count":2}""",
        )
        val actions = parsed?.get("actions") as? List<*>
        assertEquals(1, actions?.size ?: -1)
        val first = actions?.first() as? Map<*, *>
        assertEquals("OPEN_APP", first?.get("type"))
        assertEquals("WhatsApp", first?.get("target"))
        assertEquals(2.0, (parsed?.get("count") as? Number)?.toDouble() ?: -1.0, 0.0001)
    }

    @Test
    fun malformedInputReturnsNullInsteadOfThrowing() {
        assertNull(MiniJson.parseObject("not json at all"))
        assertNull(MiniJson.parseObject("""{"unterminated": """))
    }

    @Test
    fun quotedStringsSurviveARoundTrip() {
        val payload = """{"reply":${MiniJson.quote("he said \"hi\"\nbye")}}"""
        val parsed = MiniJson.parseObject(payload)
        assertEquals("he said \"hi\"\nbye", parsed?.get("reply"))
    }
}
