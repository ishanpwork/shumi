package eu.kanade.tachiyomi.data.recommendation

import java.text.Normalizer

object TitleNormalizer {

    private val STOP_WORDS = setOf("the", "a", "an", "of", "in", "to", "and", "for", "with", "is", "as", "on", "at")

    fun foldDiacritics(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFKD)
        return decomposed.replace(Regex("\\p{M}+"), "")
    }

    fun normalize(title: String): String {
        return foldDiacritics(title)
            .trim()
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
    }

    fun clean(title: String): String {
        return foldDiacritics(title)
            .replace(Regex("\\[.*?\\]"), " ")
            .replace(Regex("\\(.*?\\)"), " ")
            .replace(Regex("\\{.*?\\}"), " ")
            .replace(Regex("【.*?】"), " ")
            .replace(Regex("《.*?》"), " ")
            .replace(Regex("〈.*?〉"), " ")
            .replace(
                Regex(
                    "(?i)\\b(season\\s*\\d+|2nd\\s+season|3rd\\s+season|chapter\\s*\\d+|ch\\.\\s*\\d+|" +
                        "part\\s*\\d+|vol\\.?\\s*\\d+|digital\\s+colored|full\\s+color|remastered|" +
                        "omnibus|side\\s+story|spin-?off|webtoon|manhwa|manga|manhua|official|" +
                        "color|hd|raw|scanlation|scans|scan|comics|comic)\\b",
                ),
                " ",
            )
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun extractVariants(title: String): Set<String> {
        val variants = mutableSetOf<String>()
        val trimmed = title.trim()
        if (trimmed.isBlank()) return variants

        addCompactAndWordVariants(trimmed, variants, minLength = 1)

        val cleaned = clean(trimmed)
        if (cleaned.isNotBlank()) {
            addCompactAndWordVariants(cleaned, variants, minLength = 1)
        }

        // Subtitle delimiters: take prefix
        val subtitleDelimiters = listOf(":", " - ", " – ", " — ", "~")
        for (delim in subtitleDelimiters) {
            if (cleaned.contains(delim)) {
                val prefix = cleaned.substringBefore(delim).trim()
                if (prefix.isNotBlank()) {
                    addCompactAndWordVariants(prefix, variants, minLength = 3)
                }
            }
        }

        // Multi-title separators: extract EVERY segment (before & after)
        val multiTitleSeparators = listOf(" / ", "/", " | ", " • ")
        for (sep in multiTitleSeparators) {
            if (cleaned.contains(sep)) {
                cleaned.split(sep).forEach { part ->
                    val partClean = part.trim()
                    if (partClean.isNotBlank()) {
                        addCompactAndWordVariants(partClean, variants, minLength = 3)
                    }
                }
            }
        }

        return variants
    }

    private fun addCompactAndWordVariants(
        text: String,
        variants: MutableSet<String>,
        minLength: Int,
    ) {
        val candidates = listOf(
            text,
            text.replace(Regex("(?i)^(the|a|an)\\s+"), "").trim(),
        )
        for (candidate in candidates) {
            val compact = normalize(candidate)
            if (compact.length >= minLength) {
                variants.add(compact)
            }
            val words = toWords(candidate)
            if (words.isNotEmpty()) {
                val joinedWords = words.joinToString(" ")
                if (joinedWords.length >= maxOf(minLength, 4)) {
                    variants.add("w:$joinedWords")
                }
                val sigWords = words.filter { it.length >= 2 && it !in STOP_WORDS }.distinct().sorted()
                if (sigWords.size >= 3) {
                    variants.add("t:${sigWords.joinToString(" ")}")
                }
            }
        }
    }

    private fun toWords(text: String): List<String> {
        return foldDiacritics(text)
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
    }

    fun isMatch(candVariants: Collection<String>, knownVariants: Set<String>): Boolean {
        if (candVariants.isEmpty() || knownVariants.isEmpty()) return false

        // 1. Direct variant match (compact, word, token signature, or native CJK)
        for (cand in candVariants) {
            if (cand.isBlank()) continue
            if (knownVariants.contains(cand)) {
                return true
            }
        }

        val candWordForms = candVariants.filter { it.startsWith("w:") }.map { it.removePrefix("w:") }
        val knownWordForms = knownVariants.filter { it.startsWith("w:") }.map { it.removePrefix("w:") }

        // 2. Word-boundary prefix match (safe even for short 4+ char titles like "bleach" -> "bleach side story")
        for (cw in candWordForms) {
            if (cw.length < 4) continue
            for (kw in knownWordForms) {
                if (kw.length < 4) continue
                if (cw.startsWith("$kw ") || kw.startsWith("$cw ")) {
                    return true
                }
            }
        }

        // 3. Compact prefix match for longer titles (>= 8 chars)
        val candCompact = candVariants.filter { !it.startsWith("w:") && !it.startsWith("t:") && it.length >= 8 }
        val knownCompact = knownVariants.filter { !it.startsWith("w:") && !it.startsWith("t:") && it.length >= 8 }
        for (cand in candCompact) {
            for (known in knownCompact) {
                if (cand.startsWith(known) || known.startsWith(cand)) {
                    return true
                }
            }
        }

        // 4. Token-subset match for 3+ significant-word titles (catches reordering / filler words)
        val candTokensList = candVariants.filter { it.startsWith("t:") }.map { it.removePrefix("t:").split(" ") }
        val knownTokensList = knownVariants.filter { it.startsWith("t:") }.map { it.removePrefix("t:").split(" ") }
        for (ct in candTokensList) {
            val ctSet = ct.toSet()
            for (kt in knownTokensList) {
                if (ct.size >= 3 && kt.size >= 3) {
                    val ktSet = kt.toSet()
                    if (ctSet.containsAll(ktSet) || ktSet.containsAll(ctSet)) {
                        return true
                    }
                }
            }
        }

        return false
    }
}
