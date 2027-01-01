package com.ironlog.app.domain.search

import org.apache.commons.text.similarity.DamerauLevenshteinDistance
import java.text.Normalizer
import java.util.Locale

/**
 * IronLog exercise search, implementing docs/search/RANKING_SPEC.md. Section numbers in comments refer to it.
 * The executable reference is tools/search/ironlog_search_ref.py; docs/search/search-golden.json pins the
 * order, tier and score that this class and the web port must reproduce. All scoring is integer.
 */
data class SearchableExercise(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val equipment: String,
    val category: String,
    val movementPattern: String,
    val primaryMuscles: List<String>,
    val secondaryMuscles: List<String>,
    val difficulty: String = "",
)

data class ExerciseSearchHit(
    val id: String,
    val tier: Int,
    val score: Int,
    /** The alias that explains the result, when the match came from an alternate name. */
    val matchedAlias: String?,
)

object ExerciseSearchText {
    private val combining = Regex("\\p{M}+")
    private val camel = Regex("([a-z])([A-Z])")
    private val nonAlnum = Regex("[^a-z0-9]+")

    // 2. Normalisation
    fun norm(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        if (value.all { it.code < 128 }) return normAscii(value)
        var text = Normalizer.normalize(value, Normalizer.Form.NFKD).replace(combining, "")
        text = text.replace(camel, "$1 $2").lowercase(Locale.ROOT)
        text = text.replace("'", "").replace("’", "")
        return text.replace(nonAlnum, " ").trim()
    }

    /**
     * Same result as the regex path for ASCII input (NFKD is the identity there): split lower->upper camel
     * case, lowercase, delete apostrophes, collapse every other non [a-z0-9] run to one space, trim.
     */
    private fun normAscii(value: String): String {
        val out = StringBuilder(value.length)
        var pendingSpace = false
        var prev = ' '
        for (ch in value) {
            if (ch == '\'') { prev = ch; continue }
            if (prev in 'a'..'z' && ch in 'A'..'Z') pendingSpace = true
            val lower = if (ch in 'A'..'Z') ch + 32 else ch
            if (lower in 'a'..'z' || lower in '0'..'9') {
                if (pendingSpace && out.isNotEmpty()) out.append(' ')
                out.append(lower)
                pendingSpace = false
            } else {
                pendingSpace = true
            }
            prev = ch
        }
        return out.toString()
    }

    fun tokens(value: String?): List<String> = norm(value).let { if (it.isEmpty()) emptyList() else it.split(' ') }

    fun stem(token: String): String = when {
        token.length > 4 && token.endsWith("ies") -> token.dropLast(3) + "y"
        token.length > 4 && (token.endsWith("sses") || token.endsWith("xes") || token.endsWith("zes") ||
            token.endsWith("ches") || token.endsWith("shes")) -> token.dropLast(2)
        token.length >= 3 && token.endsWith("s") && !token.endsWith("ss") && !token.endsWith("us") -> token.dropLast(1)
        else -> token
    }

    val stopWords: Set<String> = setOf("a", "an", "and", "at", "for", "in", "of", "on", "or", "the", "to", "with")

    // 4. Reviewed abbreviations. Ambiguous keys list more than one alternative and neither is preferred.
    val abbreviations: Map<String, List<List<String>>> = mapOf(
        "bb" to listOf(listOf("barbell")),
        "bw" to listOf(listOf("bodyweight")),
        "cg" to listOf(listOf("close", "grip")),
        "db" to listOf(listOf("dumbbell")),
        "dl" to listOf(listOf("deadlift")),
        "ghr" to listOf(listOf("glute", "ham", "raise")),
        "hspu" to listOf(listOf("handstand", "push", "up")),
        "kb" to listOf(listOf("kettlebell")),
        "ohp" to listOf(listOf("overhead", "press")),
        "rdl" to listOf(listOf("romanian", "deadlift")),
        "sl" to listOf(listOf("single", "leg"), listOf("stiff", "leg")),
        "sldl" to listOf(listOf("stiff", "leg", "deadlift")),
        "wg" to listOf(listOf("wide", "grip")),
    )

    fun typoThreshold(word: String): Int = when {
        word.length < 4 -> 0
        word.length <= 7 -> 1
        else -> 2
    }

    private val distances = arrayOf(DamerauLevenshteinDistance(0), DamerauLevenshteinDistance(1), DamerauLevenshteinDistance(2))

    /** Restricted Damerau-Levenshtein (Apache Commons Text 1.15.0); -1 when above [threshold]. */
    fun osa(a: String, b: String, threshold: Int): Int = distances[threshold].apply(a, b)
}

class ExerciseSearchEngine(exercises: List<SearchableExercise>) {
    private companion object {
        // 5. Match quality points
        const val Q_EXACT = 100
        const val Q_STEM = 98
        const val Q_COMPOUND = 95
        const val Q_PREFIX = 80
        const val Q_TYPO1 = 60
        const val Q_TYPO_PREFIX = 50
        const val Q_TYPO2 = 45
        const val ALIAS_PENALTY = 20
        const val MAX_TYPO_CORRECTIONS = 6

        // 7. Tiers
        const val T_EXACT_NAME = 0
        const val T_EXACT_ALIAS = 1
        const val T_NAME_PREFIX = 2
        const val T_ALL_WORDS = 3
        const val T_ABBREVIATED = 4
        const val T_TYPO = 5
        const val T_METADATA = 6
        const val T_PARTIAL = 7

        // Metadata kinds in matching order, with points (5) and bonus (5).
        const val META_COUNT = 6
        val META_POINTS = intArrayOf(40, 35, 30, 25, 20, 15) // primary, equipment, pattern, category, secondary, difficulty
        val META_BONUS = intArrayOf(4, 3, 2, 1, 2, 1)
    }

    /** A token sequence with its stems and adjacent joins computed once (8). */
    private class Toks(val t: List<String>) {
        val stems: List<String> = t.map(ExerciseSearchText::stem)
        val joined: List<String> = (0 until (t.size - 1).coerceAtLeast(0)).map { t[it] + t[it + 1] }
        val joinedStems: List<String> = joined.map(ExerciseSearchText::stem)
    }

    private class Alias(val original: String, val norm: String, val compact: String, val toks: Toks, val count: Int)

    private class Doc(
        val id: String,
        val nameNorm: String,
        val nameCompact: String,
        val name: Toks,
        val aliases: List<Alias>,
        val meta: Array<Toks>,
        val contentCount: Int,
    )

    private class Term(val text: String, val stem: String)

    private class Word(
        val text: String,
        val stem: String,
        val abbreviations: List<List<Term>>,
        val last: Boolean,
        val typos: Map<String, Int>,
        val typoPrefixes: Map<String, Int>,
    )

    private class Plan(val q: String, val compact: String, val words: List<Word>, val pairs: List<Term>, val singleChar: Boolean)

    private class WordHit(val quality: Int, val position: Int, val typo: Boolean = false, val abbreviation: Boolean = false)

    private class Found(val d: Int, val lenDiff: Int, val token: String, val quality: Int, val full: Boolean)

    private val docs: List<Doc>
    private val byId: Map<String, Doc>
    private val vocab: List<String>
    private val vocabSet: Set<String>
    private val vocabStems: Set<String>
    private val postings: java.util.TreeMap<String, MutableSet<String>>
    private val exact: Map<String, Set<String>>

    init {
        val text = ExerciseSearchText
        docs = exercises.map { ex ->
            val nameTokens = text.tokens(ex.name)
            val aliases = ex.aliases.mapNotNull { a ->
                val n = text.norm(a)
                if (n.isEmpty()) null else {
                    val toks = n.split(' ')
                    Alias(a, n, n.replace(" ", ""), Toks(toks), maxOf(1, toks.count { it !in text.stopWords }))
                }
            }
            val meta = arrayOf(
                Toks(ex.primaryMuscles.flatMap(text::tokens)),
                Toks(text.tokens(ex.equipment)),
                Toks(text.tokens(ex.movementPattern)),
                Toks(text.tokens(ex.category)),
                Toks(ex.secondaryMuscles.flatMap(text::tokens)),
                Toks(text.tokens(ex.difficulty)),
            )
            val content = nameTokens.filter { it !in text.stopWords }.ifEmpty { nameTokens }
            val nameNorm = nameTokens.joinToString(" ")
            Doc(ex.id, nameNorm, nameNorm.replace(" ", ""), Toks(nameTokens), aliases, meta, maxOf(1, content.size))
        }
        byId = docs.associateBy { it.id }
        vocab = docs.flatMap { d -> d.name.t + d.aliases.flatMap { it.toks.t } }.toSortedSet().toList()
        vocabSet = vocab.toHashSet()
        vocabStems = vocab.mapTo(HashSet()) { text.stem(it) }
        postings = java.util.TreeMap()
        val exactMap = HashMap<String, MutableSet<String>>()
        for (d in docs) {
            val toks = LinkedHashSet<String>()
            toks += d.name.t
            d.aliases.forEach { toks += it.toks.t }
            d.meta.forEach { toks += it.t }
            toks += d.name.joined
            d.aliases.forEach { toks += it.toks.joined }
            for (t in toks) {
                postings.getOrPut(t) { LinkedHashSet() }.add(d.id)
                postings.getOrPut(text.stem(t)) { LinkedHashSet() }.add(d.id)
            }
            val keys = listOf(d.nameNorm, d.nameCompact) + d.aliases.flatMap { listOf(it.norm, it.compact) }
            keys.forEach { exactMap.getOrPut(it) { LinkedHashSet() }.add(d.id) }
        }
        exact = exactMap
    }

    val size: Int get() = docs.size

    /**
     * Full pipeline (1): plan, retrieve, rank. [externalCandidates] lets a platform index supply the
     * recall set; exact name and alias lookups are always added so T0/T1 results cannot be dropped.
     */
    fun search(query: String, externalCandidates: Set<String>? = null, fullScan: Boolean = false): List<ExerciseSearchHit> {
        val plan = plan(query)
        if (plan.q.isEmpty()) return emptyList()
        val ids: Collection<String> = when {
            fullScan -> byId.keys
            externalCandidates != null -> externalCandidates + exactCandidates(plan)
            else -> candidates(plan)
        }
        val scored = ArrayList<Pair<ExerciseSearchHit, Doc>>(ids.size)
        for (id in ids) {
            val doc = byId[id] ?: continue
            score(plan, doc)?.let { scored += it to doc }
        }
        scored.sortWith(compareBy<Pair<ExerciseSearchHit, Doc>> { it.first.tier }
            .thenByDescending { it.first.score }
            .thenBy { it.second.contentCount }
            .thenBy { it.second.nameNorm }
            .thenBy { it.second.id })
        return scored.map { it.first }
    }

    /** Candidate IDs from the in-memory token map alone (9); a proven superset of what ranking accepts. */
    fun fallbackCandidates(query: String): Set<String> = plan(query).let { if (it.q.isEmpty()) emptySet() else candidates(it) }

    /** The prefix terms a platform index should be asked for (9). */
    fun retrievalTerms(query: String): List<String> = termsFor(plan(query))

    fun matchedAlias(id: String, query: String): String? {
        val doc = byId[id] ?: return null
        val plan = plan(query)
        if (plan.q.isEmpty()) return null
        return score(plan, doc)?.matchedAlias
    }

    // 6. Query plan --------------------------------------------------------------------------------
    private fun plan(raw: String): Plan {
        val text = ExerciseSearchText
        val q = text.norm(raw)
        val toks = if (q.isEmpty()) emptyList() else q.split(' ')
        val meaningful = toks.filter { it !in text.stopWords && (it.length >= 2 || it.all(Char::isDigit) || toks.size > 1) }
        val words = meaningful.mapIndexed { index, t ->
            val stem = text.stem(t)
            val abbreviations = text.abbreviations[t].orEmpty()
            val hasLiteral = t in vocabSet || stem in vocabStems || hasVocabPrefix(t)
            val k = text.typoThreshold(t)
            val typos = LinkedHashMap<String, Int>()
            val typoPrefixes = LinkedHashMap<String, Int>()
            if (!hasLiteral && k > 0 && abbreviations.isEmpty()) {
                val found = ArrayList<Found>()
                for (v in vocab) {
                    if (kotlin.math.abs(v.length - t.length) > k && v.length <= t.length) continue
                    val d = if (kotlin.math.abs(v.length - t.length) > k) -1 else text.osa(t, v, k)
                    if (d > 0) {
                        found += Found(d, kotlin.math.abs(v.length - t.length), v, if (d == 1) Q_TYPO1 else Q_TYPO2, true)
                        continue
                    }
                    if (v.length > t.length) {
                        for (length in intArrayOf(t.length - 1, t.length, t.length + 1)) {
                            if (length in 1 until v.length && text.osa(t, v.substring(0, length), 1) == 1) {
                                found += Found(1, kotlin.math.abs(v.length - t.length), v, Q_TYPO_PREFIX, false)
                                break
                            }
                        }
                    }
                }
                found.sortWith(compareBy<Found> { it.d }.thenByDescending { it.quality }.thenBy { it.lenDiff }.thenBy { it.token })
                found.take(MAX_TYPO_CORRECTIONS).forEach { (if (it.full) typos else typoPrefixes)[it.token] = it.quality }
            }
            Word(
                t, stem, abbreviations.map { phrase -> phrase.map { Term(it, text.stem(it)) } },
                index == meaningful.lastIndex && toks.last() == t, typos, typoPrefixes,
            )
        }
        val pairs = (0 until (words.size - 1).coerceAtLeast(0)).map {
            val joined = words[it].text + words[it + 1].text
            Term(joined, text.stem(joined))
        }
        return Plan(q, q.replace(" ", ""), words, pairs, q.length == 1)
    }

    private fun hasVocabPrefix(prefix: String): Boolean {
        val i = vocab.binarySearch(prefix).let { if (it < 0) -it - 1 else it }
        return i < vocab.size && vocab[i].startsWith(prefix)
    }

    // 9. Retrieval ---------------------------------------------------------------------------------
    private fun exactCandidates(plan: Plan): Set<String> = exact[plan.q].orEmpty() + exact[plan.compact].orEmpty()

    private fun termsFor(plan: Plan): List<String> {
        val terms = ArrayList<String>()
        plan.words.forEachIndexed { i, w ->
            terms += w.text
            terms += w.stem
            w.abbreviations.forEach { phrase -> phrase.forEach { terms += it.text } }
            terms += w.typos.keys
            terms += w.typoPrefixes.keys
            if (i + 1 < plan.words.size) terms += plan.pairs[i].text
        }
        return terms
    }

    private fun candidates(plan: Plan): Set<String> {
        val out = LinkedHashSet(exactCandidates(plan))
        if (plan.singleChar || plan.words.isEmpty()) {
            docs.filter { it.nameNorm.startsWith(plan.q) }.forEach { out += it.id }
            return out
        }
        val lastPrefix = plan.words.lastOrNull()?.takeIf { it.last }?.text
        for (t in termsFor(plan).distinct()) {
            if (t.length >= 2 || t == lastPrefix) {
                for ((key, ids) in postings.tailMap(t, true)) {
                    if (!key.startsWith(t)) break
                    out += ids
                }
            } else {
                postings[t]?.let { out += it }
            }
        }
        return out
    }

    // 8. Matching ----------------------------------------------------------------------------------
    /** Best literal match of [text] in [toks]; returns quality * 1000 + position, or 0 for no match. */
    private fun literal(text: String, textStem: String, toks: Toks, shortPrefix: Boolean = false): Int {
        var best = 0
        var pos = -1
        val t = toks.t
        for (i in t.indices) {
            val token = t[i]
            val q = when {
                token == text -> Q_EXACT
                toks.stems[i] == textStem -> Q_STEM
                (text.length >= 2 || shortPrefix) && token.startsWith(text) -> Q_PREFIX
                else -> 0
            }
            if (q > best) { best = q; pos = i }
        }
        if (best < Q_COMPOUND) {
            for (i in toks.joined.indices) {
                if (toks.joined[i] == text || toks.joinedStems[i] == textStem) {
                    best = Q_COMPOUND; pos = i
                    break
                }
            }
        }
        return if (best == 0) 0 else best * 1000 + pos
    }

    private fun wordHit(word: Word, toks: Toks): WordHit? {
        val lit = literal(word.text, word.stem, toks, word.last)
        if (word.abbreviations.isNotEmpty()) {
            var best: WordHit? = if (lit > 0) WordHit(lit / 1000 * 9 / 10, lit % 1000, abbreviation = true) else null
            for (phrase in word.abbreviations) {
                var minQ = Int.MAX_VALUE
                var minPos = Int.MAX_VALUE
                var all = true
                for (part in phrase) {
                    val r = literal(part.text, part.stem, toks)
                    if (r == 0) { all = false; break }
                    minQ = minOf(minQ, r / 1000)
                    minPos = minOf(minPos, r % 1000)
                }
                if (all) {
                    val hit = WordHit(minQ * 9 / 10, minPos, abbreviation = true)
                    val current = best
                    if (current == null || hit.quality > current.quality) best = hit
                }
            }
            return best
        }
        if (lit > 0) return WordHit(lit / 1000, lit % 1000)
        if (word.typos.isEmpty() && word.typoPrefixes.isEmpty()) return null
        var best: WordHit? = null
        toks.t.forEachIndexed { i, t ->
            val quality = word.typos[t] ?: word.typoPrefixes[t] ?: 0
            val current = best
            if (quality > 0 && (current == null || quality > current.quality)) best = WordHit(quality, i, typo = true)
        }
        return best
    }

    private fun sourceMatch(plan: Plan, toks: Toks): Array<WordHit?> {
        val hits = arrayOfNulls<WordHit>(plan.words.size)
        val pairHits = arrayOfNulls<WordHit>(plan.words.size)
        for (i in plan.pairs.indices) {
            val r = literal(plan.pairs[i].text, plan.pairs[i].stem, toks)
            if (r > 0) {
                val q = r / 1000
                val hit = WordHit(if (q == Q_EXACT) Q_COMPOUND else q, r % 1000)
                pairHits[i] = hit
                pairHits[i + 1] = hit
            }
        }
        for (i in plan.words.indices) {
            val h = wordHit(plan.words[i], toks)
            val p = pairHits[i]
            hits[i] = if (p != null && (h == null || p.quality > h.quality)) p else h
        }
        return hits
    }

    /** 7. A partial result needs one strong word: exact, stem or compound, an abbreviation, or 3+ letters. */
    private fun isAnchor(hit: WordHit, word: Word): Boolean =
        !hit.typo && (hit.abbreviation || hit.quality >= Q_COMPOUND || word.text.length >= 3)

    /** Index of the first metadata kind the word matches (META_POINTS order), or -1. */
    private fun metaMatch(word: Word, doc: Doc): Int {
        for (kind in 0 until META_COUNT) {
            val toks = doc.meta[kind]
            if (toks.t.isEmpty()) continue
            if (literal(word.text, word.stem, toks) > 0) return kind
            for (phrase in word.abbreviations) {
                if (phrase.all { literal(it.text, it.stem, toks) > 0 }) return kind
            }
        }
        return -1
    }

    private fun score(plan: Plan, doc: Doc): ExerciseSearchHit? {
        val q = plan.q
        if (doc.nameNorm == q || doc.nameCompact == plan.compact) return ExerciseSearchHit(doc.id, T_EXACT_NAME, 1000, null)
        for (alias in doc.aliases) {
            if (alias.norm == q || alias.compact == plan.compact) return ExerciseSearchHit(doc.id, T_EXACT_ALIAS, 1000, alias.original)
        }
        if (plan.singleChar || plan.words.isEmpty()) {
            return if (doc.nameNorm.startsWith(q)) ExerciseSearchHit(doc.id, T_NAME_PREFIX, 0, null) else null
        }

        // Source choice (7): the canonical name or one alias, whichever accounts for the query best.
        var hits = sourceMatch(plan, doc.name)
        var alias: String? = null
        var count = doc.contentCount
        var bestMatched = hits.count { it != null }
        var bestSum = hits.sumOf { it?.quality ?: 0 }
        for (candidate in doc.aliases) {
            val candidateHits = sourceMatch(plan, candidate.toks)
            val matched = candidateHits.count { it != null }
            val sum = candidateHits.sumOf { it?.quality ?: 0 }
            // The name wins ties (its third key is 1, an alias's is 0), so an alias must be strictly better.
            if (matched > bestMatched || (matched == bestMatched && sum > bestSum)) {
                hits = candidateHits; alias = candidate.original; count = candidate.count
                bestMatched = matched; bestSum = sum
            }
        }
        val n = plan.words.size
        val metaKinds = IntArray(n) { metaMatch(plan.words[it], doc) }
        val sourceMatched = bestMatched
        var accounted = sourceMatched
        for (i in 0 until n) if (hits[i] == null && metaKinds[i] >= 0) accounted++
        val tier = when {
            sourceMatched == n -> when {
                hits.any { it?.typo == true } -> T_TYPO
                hits.any { it?.abbreviation == true } -> T_ABBREVIATED
                alias == null && doc.nameNorm.startsWith(q) && q.length >= 2 -> T_NAME_PREFIX
                else -> T_ALL_WORDS
            }
            accounted == n -> T_METADATA
            n >= 2 && accounted * 2 >= n && hits.indices.any { i -> hits[i]?.let { isAnchor(it, plan.words[i]) } == true } -> T_PARTIAL
            else -> return null
        }
        // 8. Score within a tier
        var score = bestSum
        for (i in 0 until n) if (hits[i] == null && metaKinds[i] >= 0) score += META_POINTS[metaKinds[i]]
        if (tier != T_PARTIAL) {
            val distinct = HashSet<Int>()
            hits.forEach { h -> if (h != null) distinct += h.position }
            score += 100 * distinct.size / count
        }
        var sorted = true
        var previous = Int.MIN_VALUE
        var positions = 0
        for (h in hits) {
            if (h == null) continue
            if (h.position < previous) sorted = false
            previous = h.position
            positions++
        }
        if (positions >= 2 && sorted) score += 15
        if (hits[0]?.position == 0) score += 10
        if (alias != null) score -= ALIAS_PENALTY
        for (kind in metaKinds) if (kind >= 0) score += META_BONUS[kind]
        return ExerciseSearchHit(doc.id, tier, score, alias)
    }
}
