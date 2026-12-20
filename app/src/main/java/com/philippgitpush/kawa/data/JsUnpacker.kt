package com.philippgitpush.kawa.data

import kotlin.math.pow

/** Decodes Dean Edwards' P.A.C.K.E.R. `eval(function(p,a,c,k,e,d)...)` scripts. */
internal class JsUnpacker(private val packed: String?) {
    private companion object {
        const val MAX_SOURCE_LENGTH = 1_000_000
        const val MAX_PAYLOAD_LENGTH = 1_000_000
        const val MAX_SYMBOLS = 20_000
        const val MAX_WORD_LENGTH = 12
    }

    private val alphabet62 = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val alphabet95 =
        " !\"#\$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~"

    fun unpack(): String? {
        val source = packed ?: return null
        if (source.length > MAX_SOURCE_LENGTH) return null
        val match = Regex("""\}\s*\('(.*)',\s*(.*?),\s*(\d+),\s*'(.*?)'\.split\('\|'\)""", RegexOption.DOT_MATCHES_ALL)
            .find(source) ?: return null
        val payload = match.groupValues[1].replace("\\'", "'")
        if (payload.length > MAX_PAYLOAD_LENGTH) return null
        val radix = match.groupValues[2].toIntOrNull() ?: 36
        if (radix !in 2..95) return null
        val count = match.groupValues[3].toIntOrNull() ?: return null
        if (count !in 1..MAX_SYMBOLS) return null
        val symbols = match.groupValues[4].split('|')
        if (symbols.size != count) return null
        val alphabet = when {
            radix <= 36 -> null
            radix <= 62 -> alphabet62.substring(0, radix)
            radix <= 95 -> alphabet95.substring(0, radix)
            else -> return null
        }
        val dict = alphabet?.let { a ->
            val map = HashMap<Char, Int>(a.length)
            for (i in a.indices) map[a[i]] = i
            map
        }

        fun unbase(word: String): Int? {
            if (alphabet == null || dict == null) return word.toIntOrNull(radix)
            var result = 0.0
            for (i in word.indices) {
                val ch = word[word.length - 1 - i]
                val digit = dict[ch] ?: return null
                result += radix.toDouble().pow(i.toDouble()) * digit
            }
            return result.toInt()
        }

        val out = StringBuilder(payload.length)
        val wordRegex = Regex("\\b\\w+\\b")
        var last = 0
        for (m in wordRegex.findAll(payload)) {
            out.append(payload, last, m.range.first)
            val index = if (m.value.length > MAX_WORD_LENGTH) null else unbase(m.value)
            val replacement = if (index != null && index in symbols.indices) symbols[index] else null
            if (replacement != null && replacement.isNotEmpty()) out.append(replacement) else out.append(m.value)
            last = m.range.last + 1
        }
        out.append(payload, last, payload.length)
        return out.toString()
    }
}
