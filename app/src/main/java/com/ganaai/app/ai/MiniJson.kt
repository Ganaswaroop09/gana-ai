package com.ganaai.app.ai

/**
 * Lightweight pure-Kotlin JSON parser and string escaper used by the ai/ module
 * so Gemini request/response handling works identically on Android and JVM unit tests
 * without extra dependencies or org.json Android-stub failures.
 */
object MiniJson {

    fun escape(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u")
                    append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
    }

    fun quote(value: String): String = "\"${escape(value)}\""

    fun parse(input: String): Any? {
        val parser = Parser(input)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.isAtEnd()) {
            throw IllegalArgumentException("Unexpected trailing JSON content at index ${parser.index}")
        }
        return value
    }

    @Suppress("UNCHECKED_CAST")
    fun parseObject(input: String): Map<String, Any?>? {
        return try {
            parse(input) as? Map<String, Any?>
        } catch (_: Exception) {
            null
        }
    }

    private class Parser(private val src: String) {
        var index = 0

        fun isAtEnd(): Boolean = index >= src.length

        fun skipWhitespace() {
            while (index < src.length && src[index].isWhitespace()) {
                index++
            }
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (isAtEnd()) throw IllegalArgumentException("Unexpected end of JSON")
            return when (src[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '${src[index]}' at index $index")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (!isAtEnd() && src[index] == '}') {
                index++
                return map
            }
            while (true) {
                skipWhitespace()
                if (isAtEnd() || src[index] != '"') {
                    throw IllegalArgumentException("Expected string key at index $index")
                }
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (isAtEnd()) throw IllegalArgumentException("Unterminated JSON object")
                when (src[index]) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $index")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (!isAtEnd() && src[index] == ']') {
                index++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (isAtEnd()) throw IllegalArgumentException("Unterminated JSON array")
                when (src[index]) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $index")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (index < src.length) {
                val ch = src[index++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (isAtEnd()) throw IllegalArgumentException("Unterminated escape sequence")
                        when (val esc = src[index++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (index + 4 > src.length) {
                                    throw IllegalArgumentException("Invalid unicode escape at index $index")
                                }
                                val hex = src.substring(index, index + 4)
                                sb.append(hex.toInt(16).toChar())
                                index += 4
                            }
                            else -> throw IllegalArgumentException("Unknown escape '\\$esc'")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (src.startsWith(literal, startIndex = index)) {
                index += literal.length
                return value
            }
            throw IllegalArgumentException("Expected '$literal' at index $index")
        }

        private fun parseNumber(): Number {
            val start = index
            if (src[index] == '-') index++
            while (index < src.length && src[index].isDigit()) index++
            var isFloat = false
            if (index < src.length && src[index] == '.') {
                isFloat = true
                index++
                while (index < src.length && src[index].isDigit()) index++
            }
            if (index < src.length && (src[index] == 'e' || src[index] == 'E')) {
                isFloat = true
                index++
                if (index < src.length && (src[index] == '+' || src[index] == '-')) index++
                while (index < src.length && src[index].isDigit()) index++
            }
            val token = src.substring(start, index)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun expect(expected: Char) {
            if (isAtEnd() || src[index] != expected) {
                throw IllegalArgumentException("Expected '$expected' at index $index")
            }
            index++
        }
    }
}
