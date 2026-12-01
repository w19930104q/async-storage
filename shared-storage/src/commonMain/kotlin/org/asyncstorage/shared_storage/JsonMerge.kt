package org.asyncstorage.shared_storage

/**
 * Minimal JSON object deep-merge for use inside atomic storage transactions.
 *
 * Contract (matches legacy Android AsyncStorage merge):
 * - Only JSON objects ({...}) are deep-merged; everything else is overwritten.
 * - Keys present only in `old` are preserved.
 * - Keys in `new` replace keys in `old` unless both values are objects, in which
 *   case they are recursively merged.
 * - A null value in `new` overwrites the old value with null (field deletion).
 * - If either string is not a valid JSON object the result is `new`.
 */
internal object JsonMerge {

    fun merge(oldJson: String?, newJson: String?): String? {
        if (oldJson == null) return newJson
        if (newJson == null) return null
        val oldObj = tryParseObject(oldJson) ?: return newJson
        val newObj = tryParseObject(newJson) ?: return newJson
        return mergeObjects(oldObj, newObj).render()
    }

    private sealed class JsonValue {
        data class Str(val s: String) : JsonValue()
        data class Num(val s: String) : JsonValue()
        data object BoolTrue : JsonValue()
        data object BoolFalse : JsonValue()
        data object Null : JsonValue()
        data class Obj(val fields: Map<String, JsonValue>) : JsonValue()
    }

    private fun JsonValue.render(): String = when (this) {
        is JsonValue.Str -> "\"${escape(s)}\""
        is JsonValue.Num -> s
        JsonValue.BoolTrue -> "true"
        JsonValue.BoolFalse -> "false"
        JsonValue.Null -> "null"
        is JsonValue.Obj -> fields.entries.joinToString(
            separator = ",",
            prefix = "{",
            postfix = "}"
        ) { (k, v) -> "\"${escape(k)}\":${v.render()}" }
    }

    private fun mergeObjects(old: JsonValue.Obj, new: JsonValue.Obj): JsonValue.Obj {
        val merged = old.fields.toMutableMap()
        for ((key, value) in new.fields) {
            val existing = merged[key]
            merged[key] = if (existing is JsonValue.Obj && value is JsonValue.Obj) {
                mergeObjects(existing, value)
            } else {
                value
            }
        }
        return JsonValue.Obj(merged)
    }

    private fun tryParseObject(raw: String): JsonValue.Obj? {
        val s = raw.trim()
        if (!s.startsWith("{")) return null
        var pos = 1
        val fields = linkedMapOf<String, JsonValue>()
        pos = skipWhitespace(s, pos)
        if (pos < s.length && s[pos] == '}') return JsonValue.Obj(fields)
        while (true) {
            pos = skipWhitespace(s, pos)
            if (pos >= s.length || s[pos] != '"') return null
            val key = parseString(s, pos) ?: return null
            pos = key.second
            pos = skipWhitespace(s, pos)
            if (pos >= s.length || s[pos] != ':') return null
            pos = skipWhitespace(s, pos + 1)
            val value = parseValue(s, pos) ?: return null
            pos = value.second
            fields[key.first] = value.first
            pos = skipWhitespace(s, pos)
            if (pos >= s.length) return null
            when (s[pos]) {
                ',' -> pos++
                '}' -> return JsonValue.Obj(fields)
                else -> return null
            }
        }
    }

    private fun parseValue(s: String, start: Int): Pair<JsonValue, Int>? {
        if (start >= s.length) return null
        return when (s[start]) {
            '"' -> {
                val r = parseString(s, start) ?: return null
                JsonValue.Str(r.first) to r.second
            }
            '{' -> {
                val obj = tryParseObject(s.substring(start)) ?: return null
                var depth = 1
                var i = start + 1
                var inString = false
                var escaped = false
                while (i < s.length && depth > 0) {
                    val c = s[i]
                    if (inString) {
                        if (escaped) escaped = false
                        else when (c) {
                            '\\' -> escaped = true
                            '"' -> inString = false
                        }
                    } else {
                        when (c) {
                            '"' -> inString = true
                            '{' -> depth++
                            '}' -> depth--
                        }
                    }
                    i++
                }
                obj to i
            }
            't' -> if (s.regionMatches(start, "true", 0, 4)) JsonValue.BoolTrue to start + 4 else null
            'f' -> if (s.regionMatches(start, "false", 0, 5)) JsonValue.BoolFalse to start + 5 else null
            'n' -> if (s.regionMatches(start, "null", 0, 4)) JsonValue.Null to start + 4 else null
            '-', in '0'..'9' -> {
                var i = start
                if (s[i] == '-') i++
                while (i < s.length && s[i] in '0'..'9') i++
                if (i < s.length && s[i] == '.') {
                    i++
                    while (i < s.length && s[i] in '0'..'9') i++
                }
                if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                    i++
                    if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                    while (i < s.length && s[i] in '0'..'9') i++
                }
                JsonValue.Num(s.substring(start, i)) to i
            }
            else -> null
        }
    }

    private fun parseString(s: String, start: Int): Pair<String, Int>? {
        if (start >= s.length || s[start] != '"') return null
        val sb = StringBuilder()
        var i = start + 1
        while (i < s.length) {
            val c = s[i]
            if (c == '\\') {
                i++
                if (i >= s.length) return null
                when (s[i]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (i + 4 >= s.length) return null
                        val hex = s.substring(i + 1, i + 5)
                        val code = hex.toIntOrNull(16) ?: return null
                        sb.append(code.toChar())
                        i += 4
                    }
                    else -> return null
                }
            } else if (c == '"') {
                return sb.toString() to i + 1
            } else {
                sb.append(c)
            }
            i++
        }
        return null
    }

    private fun skipWhitespace(s: String, pos: Int): Int {
        var i = pos
        while (i < s.length && s[i].isWhitespace()) i++
        return i
    }

    private fun escape(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }
}
