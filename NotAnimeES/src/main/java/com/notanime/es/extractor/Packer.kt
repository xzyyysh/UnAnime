package com.notanime.es.extractor

object Packer {

    private val packedRegex = Regex(
        "eval\\(function\\(p,a,c,k,e,[dr]\\)\\{[^}]*\\}\\('((?:\\\\.|[^'\\\\])*)',(\\d+),(\\d+),'([^']*)'\\.split\\('\\|'\\)",
        RegexOption.DOT_MATCHES_ALL
    )
    private val escapeRegex = Regex("\\\\(.)")

    fun unpack(html: String): String? {
        val match = packedRegex.find(html) ?: return null
        var payload = match.groupValues[1].replace(escapeRegex, "$1")
        val radix = match.groupValues[2].toIntOrNull() ?: return null
        val count = match.groupValues[3].toIntOrNull() ?: return null
        val words = match.groupValues[4].split("|")
        for (i in count - 1 downTo 0) {
            val word = words.getOrNull(i) ?: continue
            if (word.isEmpty()) continue
            payload = Regex("\\b${i.toString(radix)}\\b").replace(payload) { word }
        }
        return payload
    }
}
