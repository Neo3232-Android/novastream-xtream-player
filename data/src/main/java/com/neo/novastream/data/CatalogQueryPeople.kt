package com.neo.novastream.data

// Person-name normalization/matching, extracted verbatim from
// CatalogQuery (audit J). CatalogQuery keeps delegating entry
// points with identical signatures, so call sites are unchanged.
internal object CatalogQueryPeople {

    /** Split a cast/director string into person names. */
    fun parseCastNames(raw: String): List<String> = raw
        .split(',', ';', '|')
        .map { it.trim().trim('"', '\'') }
        .filter { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        .distinctBy { personKey(it) }

    /**
     * Normalized person key: lowercase, diacritics stripped, punctuation
     * (hyphens included) collapsed to single spaces. Manual loop — the old
     * version compiled two Regexes per call, which made actor lookup over
     * ~48k titles take forever.
     */
    // Common Arabic given names -> usual Latin spelling, so the same
    // person written كريم / Karim (etc.) keys identically.
    internal val arabicNameLatin = mapOf(
        "كريم" to "karim", "محمد" to "mohamed", "أحمد" to "ahmed",
        "احمد" to "ahmed", "محمود" to "mahmoud", "علي" to "ali",
        "عمر" to "omar", "حسن" to "hassan", "حسين" to "hussein",
        "يوسف" to "youssef", "خالد" to "khaled", "سامي" to "samy",
        "هاني" to "hany", "طارق" to "tarek", "وليد" to "walid",
        "عمرو" to "amr", "شريف" to "sherif", "مصطفى" to "mostafa",
        "إبراهيم" to "ibrahim", "ابراهيم" to "ibrahim",
        "عبد" to "abd", "الله" to "allah", "نور" to "nour",
        "سارة" to "sara", "مريم" to "mariam", "فاطمة" to "fatma",
        "هبة" to "heba", "دينا" to "dina", "رنا" to "rana",
        "منى" to "mona", "هدى" to "hoda", "العزيز" to "aziz",
        "السيد" to "elsayed", "حمدي" to "hamdy", "رضا" to "reda",
        "سعيد" to "said", "نبيل" to "nabil", "جمال" to "gamal",
        "كمال" to "kamal", "عادل" to "adel", "ماجد" to "maged",
        "رامي" to "ramy", "تامر" to "tamer", "وائل" to "wael",
        "أشرف" to "ashraf", "اشرف" to "ashraf", "هشام" to "hesham",
        "أيمن" to "ayman", "ايمن" to "ayman", "باسم" to "basem",
        "حاتم" to "hatem", "عماد" to "emad", "صلاح" to "salah",
        "فريد" to "farid", "نادية" to "nadia", "ليلى" to "laila",
        "سلمى" to "salma", "ريم" to "reem", "ياسمين" to "yasmin",
        "منال" to "manal", "إيمان" to "iman", "ايمان" to "iman",
        "أمل" to "amal", "امل" to "amal", "حنان" to "hanan",
        "شيرين" to "sherine", "غادة" to "ghada", "رانيا" to "rania",
        "داليا" to "dalia", "نسرين" to "nesrine", "هالة" to "hala",
    )
    private fun arabicToLatin(ch: Char): String? = when (ch) {
        'ا', 'أ', 'إ', 'آ', 'ى' -> "a"; 'ب' -> "b"; 'ت', 'ط' -> "t"
        'ث' -> "th"; 'ج' -> "j"; 'ح', 'ه' -> "h"; 'خ' -> "kh"
        'د', 'ض' -> "d"; 'ذ', 'ز', 'ظ' -> "z"; 'ر' -> "r"
        'س', 'ص' -> "s"; 'ش' -> "sh"; 'ع' -> "a"; 'غ' -> "gh"
        'ف' -> "f"; 'ق' -> "q"; 'ك' -> "k"; 'ل' -> "l"; 'م' -> "m"
        'ن' -> "n"; 'ة' -> "a"; 'و' -> "w"; 'ي', 'ئ' -> "i"
        'ؤ' -> "o"; 'ء' -> ""
        'ٱ' -> "a"; 'ی', 'ے' -> "i"; 'ک', 'گ' -> "k"
        'ھ', 'ہ', 'ۀ' -> "h"; 'ڤ' -> "f"; 'پ' -> "b"
        'چ' -> "j"; 'ٹ' -> "t"; 'ڈ', 'ڑ' -> "d"
        else -> null
    }

    // Precompiled once: personKey is called per cast name over the
    // whole catalog; compiling this split Regex per call was a
    // measurable part of that cost.
    private val personTokenSplitRegex = Regex("[^\\p{L}\\p{N}]+")
    private val repeatedCharRegex = Regex("(.)\\1+")

    // v1.2.319: bounded cache; cast merge/key lambdas repeat
    // same names with double Normalizer per comparison.
    private val personKeyCache =
        object : LinkedHashMap<String, String>(256, 0.75f, true) {}
    fun personKey(name: String): String {
        synchronized(personKeyCache) {
            personKeyCache[name]?.let { return it }
        }
        val computed = computePersonKey(name)
        synchronized(personKeyCache) {
            personKeyCache[name] = computed
            while (personKeyCache.size > 1024) {
                personKeyCache.remove(personKeyCache.keys.first())
            }
        }
        return computed
    }
    private fun computePersonKey(name: String): String {
        // ASCII fast path (v1.2.385): Home derivation keys
        // ~49k titles; two Normalizer passes per title fed
        // home_derived 3.3s in Mohammed's diagnostics.
        // Pure-ASCII input is unchanged by NFKC/NFD, has no
        // Arabic dictionary token and no combining marks,
        // so the manual loop below is exactly equivalent.
        if (name.all { it.code < 128 }) {
            val sb = StringBuilder(name.length)
            var lastWasSpace = true
            for (ch in name) {
                val c = if (ch in 'A'..'Z') ch + 32 else ch
                if (c in 'a'..'z' || c in '0'..'9') {
                    sb.append(c)
                    lastWasSpace = false
                } else if (!lastWasSpace) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            }
            return normalizePersonTokens(sb.toString().trim())
        }
        // NFKC first: Arabic presentation forms / ligatures and
        // fullwidth digits fold to their standard letters; NFD
        // then splits أ/إ/آ/ؤ/ئ so the hamza/madda marks drop out.
        val decomposed = java.text.Normalizer.normalize(
            java.text.Normalizer.normalize(
                name.trim().lowercase(), java.text.Normalizer.Form.NFKC,
            ),
            java.text.Normalizer.Form.NFD,
        ).filterNot { ch -> CatalogQuery.isArabicMark(ch) }.map { ch ->
            when (ch) {
                in '٠'..'٩' -> ('0' + (ch - '٠'))
                in '۰'..'۹' -> ('0' + (ch - '۰'))
                else -> ch
            }
        }.joinToString("")
        // Whole-token Arabic name dictionary first (كريم -> karim).
        // Every dictionary key is Arabic-script, so when the
        // decomposed name has no Arabic-range character at all, no
        // token can be a key and the split is skipped entirely
        // (the common Latin-name path). Same result either way.
        if (decomposed.any { it.code in 0x600..0x6FF }) {
            val tokens = decomposed.split(personTokenSplitRegex)
                .filter { it.isNotBlank() }
            if (tokens.any { it in arabicNameLatin }) {
                return normalizePersonTokens(
                    tokens.joinToString(" ") {
                        arabicNameLatin[it] ?: personKey(it)
                    }
                )
            }
        }
        val sb = StringBuilder(decomposed.length)
        var lastWasSpace = true
        for (ch in decomposed) {
            val latin = arabicToLatin(ch)
            when {
                ch.code in 0x300..0x36F -> Unit // combining diacritic: drop
                latin != null -> { sb.append(latin); lastWasSpace = false }
                ch.isLetterOrDigit() -> { sb.append(ch); lastWasSpace = false }
                !lastWasSpace -> { sb.append(' '); lastWasSpace = true }
            }
        }
        return normalizePersonTokens(sb.toString().trim())
    }

    /** Fold Arabic/Latin name-particle variants to one canonical key. */
    private fun normalizePersonTokens(key: String): String =
        key.replace(" abd aziz", " abdel aziz")
            .replace(" abd allah", " abdullah")
            .replace(" abdelaziz", " abdel aziz")

    /**
     * Canonical English display name: Arabic names render in their
     * usual Latin spelling (كريم عبد العزيز -> Karim Abdel Aziz);
     * Latin names keep their original casing/spelling.
     */
    fun canonicalPersonName(name: String): String {
        val trimmed = name.trim()
        if (trimmed.none { it.code in 0x600..0x6FF }) return trimmed
        return personKey(trimmed).split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { trimmed }
    }

    /** Consonant skeleton: karim/krim both -> krm. */
    fun personSkeleton(name: String): String = nameSkeleton(personKey(name))

    private fun nameSkeleton(key: String): String =
        key.split(' ').joinToString(" ") { token ->
            // Arabic has no p/v: ب/ف spell Pitt/Victor, so fold
            // p->b and v->f for every actor, not one special case.
            token.map { ch ->
                when (ch) {
                    'p' -> 'b'
                    'v' -> 'f'
                    else -> ch
                }
            }.filter { it !in "aeiouy" }
                .joinToString("")
                .replace(repeatedCharRegex, "$1")
        }

    /** Token-sorted key so "Shin-hye Park" and "Park Shin Hye" collide. */
    fun personTokenKey(name: String): String =
        personKey(name).split(' ').filter { it.isNotBlank() }.sorted().joinToString(" ")

    /** Classic Levenshtein edit distance with early length pruning. */
    fun editDistance(a: String, b: String, maxDistance: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > maxDistance) return maxDistance + 1
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxDistance) return maxDistance + 1
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[b.length]
    }

    /**
     * Smart person match tolerant of misspellings: exact key, token-order
     * swap, token subset ("Park Shin" in "Park Shin Hye"), or small edit
     * distance (<=1 short names, <=2 longer). Both inputs are raw names.
     */
    fun personMatches(query: String, candidate: String): Boolean {
        val q = personKey(query); val c = personKey(candidate)
        if (q.isBlank() || c.isBlank()) return false
        if (q == c) return true
        if (personTokenKey(query) == personTokenKey(candidate)) return true
        val qTokens = q.split(' ').toSet(); val cTokens = c.split(' ').toSet()
        if (qTokens.size >= 2 && cTokens.containsAll(qTokens)) return true
        if (cTokens.size >= 2 && qTokens.containsAll(cTokens)) return true
        // Arabic/Latin variants: كريم keys as karim via dictionary;
        // other transliterations (krim) match by consonant skeleton.
        val qs = nameSkeleton(q); val cs = nameSkeleton(c)
        if (qs.length >= 3 && qs == cs && q.firstOrNull() == c.firstOrNull()) {
            return true
        }
        val maxDist = if (minOf(q.length, c.length) < 8) 1 else 2
        return editDistance(q, c, maxDist) <= maxDist
    }

}
