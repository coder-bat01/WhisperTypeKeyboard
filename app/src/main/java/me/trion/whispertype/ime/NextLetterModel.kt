package me.trion.whispertype.ime

import java.util.Locale
import kotlin.math.ln

/**
 * Normalized next-letter distribution (`'a'..'z'`) for an active ASCII prefix.
 *
 * When [hasContext] is `false`, [probs] is uniform (`1f / 26f`) and callers
 * should leave hit targets unmodified.
 */
data class NextLetterDistribution(
    val probs: FloatArray,
    val hasContext: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NextLetterDistribution) return false
        return hasContext == other.hasContext && probs.contentEquals(other.probs)
    }

    override fun hashCode(): Int = 31 * probs.contentHashCode() + hasContext.hashCode()
}

/**
 * Pure-Kotlin next-letter probability model backed by a frequency-ordered word
 * list and optional user-learned unigram counts.
 *
 * Designed with zero Android dependencies so it runs directly in JVM unit tests
 * as well as on the keyboard hot path:
 *  - Words are trimmed, lowercased with [Locale.ROOT], and deduplicated by the
 *    rank `r` of their first (most frequent) occurrence in [wordlist].
 *  - Each dictionary entry contributes a Zipf-like rank weight
 *    `w(r) = 1f / (r + rankOffset)`.
 *  - Raw unnormalized continuation weights for length-1 and length-2 ASCII
 *    prefixes (with offensive words excluded) are precomputed in [shortMass] so
 *    short prefixes avoid scanning thousands of entries and mix cleanly with
 *    [learned] boosts in the exact same weight units.
 *  - Prefixes of length 3 or more (and any prefix when `allowOffensive = true`)
 *    binary-search the sorted [keys] array and scan only the matching range.
 *  - Positive [learned] counts add `ln(1f + count) * (1f / rankOffset)` to the
 *    continuation bucket; if a learned word was suppressed as offensive, its
 *    dictionary base weight is also restored once.
 *  - Raw masses are normalized to an empirical distribution first, then
 *    smoothed with `((p_emp[i] + smoothingEpsilon) / (1 + 26 * smoothingEpsilon))`
 *    so smoothing strength does not depend on total prefix mass.
 *
 * Blank input, prefixes containing characters outside `'a'..'z'`, and prefixes
 * with zero matching continuations return `hasContext = false` with a uniform
 * `1f / 26f` distribution.
 *
 * All instance state is immutable after construction; concurrent calls to
 * [predict] and [fillDistribution] are thread-safe.
 */
class NextLetterModel(
    wordlist: List<String>,
    offensive: Set<String> = emptySet(),
    private val rankOffset: Float = DEFAULT_RANK_OFFSET,
    private val smoothingEpsilon: Float = DEFAULT_SMOOTHING_EPSILON,
) {
    /** Distinct lowercase dictionary forms, sorted by UTF-16 code unit order. */
    private val keys: Array<String>

    /** Zipf-like rank weights `1f / (rank + rankOffset)`, parallel to [keys]. */
    private val weights: FloatArray

    /** Offensive flags parallel to [keys] for O(1) checks during range scans. */
    private val isOffensive: BooleanArray

    /** Normalized (`Locale.ROOT`) offensive word set for learned-word checks. */
    private val offensiveSet: Set<String>

    /** Scale aligning learned-word bonuses with dictionary rank weights. */
    private val learnedScale: Float

    /**
     * Precomputed raw continuation weight sums for ASCII length-1 and length-2
     * prefixes with offensive words excluded.
     */
    private val shortMass: Map<String, FloatArray>

    init {
        require(rankOffset > 0f && rankOffset.isFinite() && (1f / rankOffset).isFinite()) {
            "rankOffset must be positive, finite, and invertible, got $rankOffset"
        }
        require(smoothingEpsilon >= 0f && smoothingEpsilon.isFinite()) {
            "smoothingEpsilon must be non-negative and finite, got $smoothingEpsilon"
        }

        learnedScale = 1f / rankOffset
        offensiveSet = if (offensive.isEmpty()) {
            emptySet()
        } else {
            offensive.mapTo(HashSet(offensive.size)) { it.trim().lowercase(Locale.ROOT) }
        }

        val firstRank = HashMap<String, Int>(wordlist.size * 2)
        wordlist.forEachIndexed { rank, raw ->
            val word = raw.trim()
            if (word.isEmpty()) return@forEachIndexed
            val key = word.lowercase(Locale.ROOT)
            if (key !in firstRank) firstRank[key] = rank
        }

        keys = firstRank.keys.toTypedArray().also { it.sort() }
        weights = FloatArray(keys.size) { 1f / (firstRank.getValue(keys[it]).toFloat() + rankOffset) }
        isOffensive = BooleanArray(keys.size) { keys[it] in offensiveSet }

        val table = HashMap<String, FloatArray>(SHORT_TABLE_INITIAL_CAPACITY)
        for (i in keys.indices) {
            if (isOffensive[i]) continue
            val key = keys[i]
            val weight = weights[i]
            for (len in 1..MAX_CACHED_PREFIX_LENGTH) {
                if (key.length <= len) continue
                val next = key[len]
                if (next !in 'a'..'z') continue
                if (!isAsciiLowerRange(key, len)) continue
                val prefix = key.substring(0, len)
                val bucket = table.getOrPut(prefix) { FloatArray(ALPHABET_SIZE) }
                bucket[next - 'a'] += weight
            }
        }
        shortMass = table
    }

    /**
     * Returns a new [NextLetterDistribution] for [prefix].
     *
     * Use [fillDistribution] with a reusable [FloatArray] of length
     * [ALPHABET_SIZE] to avoid per-keystroke allocations on the hot path.
     */
    fun predict(
        prefix: String,
        learned: Map<String, Int> = emptyMap(),
        allowOffensive: Boolean = false,
    ): NextLetterDistribution {
        val out = FloatArray(ALPHABET_SIZE)
        val hasContext = fillDistribution(prefix, out, learned, allowOffensive)
        return NextLetterDistribution(out, hasContext)
    }

    /**
     * Writes the normalized next-letter distribution for [prefix] into [out]
     * (`out[0]` = `'a'`, ..., `out[25]` = `'z'`).
     *
     * Returns `true` if at least one valid ASCII continuation matched, or
     * `false` if the model bailed out and filled [out] with a uniform
     * distribution (`1f / 26f`).
     *
     * Allocation-free when [prefix] is already lowercase ASCII and [learned] is
     * empty.
     */
    fun fillDistribution(
        prefix: String,
        out: FloatArray,
        learned: Map<String, Int> = emptyMap(),
        allowOffensive: Boolean = false,
    ): Boolean {
        require(out.size == ALPHABET_SIZE) {
            "out must have length $ALPHABET_SIZE, got ${out.size}"
        }

        val needle = normalizeAsciiPrefix(prefix)
        if (needle == null) {
            fillUniform(out)
            return false
        }

        val cached = if (!allowOffensive && needle.length <= MAX_CACHED_PREFIX_LENGTH) {
            shortMass[needle]
        } else {
            null
        }
        when {
            cached != null -> cached.copyInto(out)
            !allowOffensive && needle.length <= MAX_CACHED_PREFIX_LENGTH -> out.fill(0f)
            else -> {
                out.fill(0f)
                var i = lowerBound(needle)
                while (i < keys.size && keys[i].startsWith(needle)) {
                    val key = keys[i]
                    if ((allowOffensive || !isOffensive[i]) && key.length > needle.length) {
                        val next = key[needle.length]
                        if (next in 'a'..'z') {
                            out[next - 'a'] += weights[i]
                        }
                    }
                    i++
                }
            }
        }

        if (learned.isNotEmpty()) {
            var restoredOffensive: HashSet<String>? = null
            for ((rawWord, count) in learned) {
                if (count <= 0) continue
                val word = rawWord.trim().lowercase(Locale.ROOT)
                if (word.length <= needle.length || !word.startsWith(needle)) continue
                val next = word[needle.length]
                if (next !in 'a'..'z') continue
                val bonus = ln(1f + count.toFloat()) * learnedScale
                if (bonus <= 0f || !bonus.isFinite()) continue
                val bucket = next - 'a'
                if (!allowOffensive && word in offensiveSet) {
                    val seen = restoredOffensive ?: HashSet<String>().also { restoredOffensive = it }
                    if (seen.add(word)) {
                        val idx = indexOf(word)
                        if (idx >= 0) {
                            out[bucket] += weights[idx]
                        }
                    }
                }
                out[bucket] += bonus
            }
        }

        var totalMass = 0.0
        for (i in 0 until ALPHABET_SIZE) {
            totalMass += out[i]
        }
        if (totalMass <= 0.0 || !totalMass.isFinite()) {
            fillUniform(out)
            return false
        }

        val eps = smoothingEpsilon.toDouble()
        val denom = 1.0 + ALPHABET_SIZE * eps
        for (i in 0 until ALPHABET_SIZE) {
            val empirical = out[i] / totalMass
            out[i] = ((empirical + eps) / denom).toFloat()
        }
        return true
    }

    private fun indexOf(key: String): Int {
        val i = lowerBound(key)
        return if (i < keys.size && keys[i] == key) i else -1
    }

    /** First index in [keys] whose key is `>= key`. */
    private fun lowerBound(key: String): Int {
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun fillUniform(out: FloatArray) {
        for (i in 0 until ALPHABET_SIZE) {
            out[i] = UNIFORM_PROB
        }
    }

    /**
     * Validates that [prefix] is non-empty ASCII letters and returns its
     * lowercase [Locale.ROOT] form, reusing [prefix] when already lowercase.
     */
    private fun normalizeAsciiPrefix(prefix: String): String? {
        if (prefix.isEmpty()) return null
        var hasUpper = false
        for (i in 0 until prefix.length) {
            val ch = prefix[i]
            when {
                ch in 'a'..'z' -> Unit
                ch in 'A'..'Z' -> hasUpper = true
                else -> return null
            }
        }
        return if (hasUpper) prefix.lowercase(Locale.ROOT) else prefix
    }

    private fun isAsciiLowerRange(text: String, endExclusive: Int): Boolean {
        for (i in 0 until endExclusive) {
            if (text[i] !in 'a'..'z') return false
        }
        return true
    }

    companion object {
        const val ALPHABET_SIZE = 26
        const val DEFAULT_RANK_OFFSET = 10f
        const val DEFAULT_SMOOTHING_EPSILON = 1e-3f

        private const val MAX_CACHED_PREFIX_LENGTH = 2
        private const val SHORT_TABLE_INITIAL_CAPACITY = 1024
        private const val UNIFORM_PROB = 1f / ALPHABET_SIZE
    }
}
