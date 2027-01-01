package me.trion.whispertype.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.ln

class NextLetterModelTest {

    private val enWords by lazy {
        File("src/main/assets/dictionary/en.txt").readLines().filter { it.isNotBlank() }
    }

    private val enOffensive by lazy {
        File("src/main/assets/dictionary/en_offensive.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .toSet()
    }

    private val enModel by lazy { NextLetterModel(enWords, enOffensive) }

    @Test
    fun `tim strongly boosts e over r`() {
        val dist = enModel.predict("tim")
        assertTrue(dist.hasContext)
        assertValidDistribution(dist.probs, "tim")

        val top5 = topLetters(dist.probs, 5)
        println("NextLetterModel prefix='tim' top-5: ${formatTop(top5)}")

        val probE = dist.probs['e' - 'a']
        val probR = dist.probs['r' - 'a']
        assertEquals('e', top5.first().first)
        assertTrue("Expected p('e')=$probE to greatly exceed p('r')=$probR", probE > probR * 10f)
    }

    @Test
    fun `th and qu match expected English continuations`() {
        val th = enModel.predict("th")
        assertTrue(th.hasContext)
        assertValidDistribution(th.probs, "th")
        val thTop5 = topLetters(th.probs, 5)
        println("NextLetterModel prefix='th' top-5: ${formatTop(thTop5)}")
        val uniform = 1f / NextLetterModel.ALPHABET_SIZE
        for (ch in listOf('e', 'a', 'i', 'o')) {
            assertTrue("Expected th -> '$ch' above uniform", th.probs[ch - 'a'] > uniform)
        }
        assertEquals('e', thTop5.first().first)

        val qu = enModel.predict("qu")
        assertTrue(qu.hasContext)
        assertValidDistribution(qu.probs, "qu")
        val quTop5 = topLetters(qu.probs, 5)
        println("NextLetterModel prefix='qu' top-5: ${formatTop(quTop5)}")
        val quTop3 = quTop5.take(3).map { it.first }.toSet()
        assertEquals(setOf('e', 'a', 'i'), quTop3)
        for (ch in listOf('e', 'a', 'i')) {
            assertTrue("Expected qu -> '$ch' well above uniform", qu.probs[ch - 'a'] > uniform * 4f)
        }
    }

    @Test
    fun `invalid and blank prefixes bail out to uniform without crashing`() {
        val invalid = listOf("", "   ", ".", "!", "-", "don'", "12a", "42", "café", "über", "a-b", "tim ")
        for (prefix in invalid) {
            val dist = enModel.predict(prefix)
            assertFalse("Expected hasContext=false for '$prefix'", dist.hasContext)
            assertValidDistribution(dist.probs, prefix)
            assertUniform(dist.probs, prefix)
        }
    }

    @Test
    fun `oov prefixes bail out until learned words provide a continuation`() {
        for (prefix in listOf("zzqx", "ajink")) {
            val baseline = enModel.predict(prefix)
            assertFalse("Expected OOV hasContext=false for '$prefix'", baseline.hasContext)
            assertUniform(baseline.probs, prefix)
        }

        val zeroLearned = enModel.predict("ajink", mapOf("ajinkya" to 0, "ajinky" to -2))
        assertFalse(zeroLearned.hasContext)
        assertUniform(zeroLearned.probs, "ajink zeroLearned")

        for (word in listOf("ajinky", "ajinkya")) {
            val learned = enModel.predict("ajink", mapOf(word to 1))
            assertTrue("Expected hasContext=true for 'ajink' with '$word'", learned.hasContext)
            assertValidDistribution(learned.probs, "ajink+$word")
            assertEquals('y', topLetters(learned.probs, 1).first().first)
            assertTrue(learned.probs['y' - 'a'] > 0.9f)
        }

        val zzqxLearned = enModel.predict("zzqx", mapOf("zzqxa" to 2))
        assertTrue(zzqxLearned.hasContext)
        assertValidDistribution(zzqxLearned.probs, "zzqx+zzqxa")
        assertEquals('a', topLetters(zzqxLearned.probs, 1).first().first)
    }

    @Test
    fun `offensive words are excluded unless learned or allowed`() {
        val model = NextLetterModel(
            wordlist = listOf("ass", "ask", "ant"),
            offensive = setOf("ASS"),
        )

        val blocked = model.predict("as")
        assertTrue(blocked.hasContext)
        assertValidDistribution(blocked.probs, "as blocked")
        assertTrue(blocked.probs['k' - 'a'] > 0.9f)
        assertTrue(blocked.probs['s' - 'a'] < 0.01f)

        val zeroLearned = model.predict("as", mapOf("ass" to 0))
        assertArrayClose(blocked.probs, zeroLearned.probs, 1e-6f, "as zeroLearned")

        val allowed = model.predict("as", allowOffensive = true)
        assertTrue(allowed.hasContext)
        assertValidDistribution(allowed.probs, "as allowed")
        assertEquals('s', topLetters(allowed.probs, 1).first().first)
        assertTrue(allowed.probs['s' - 'a'] > allowed.probs['k' - 'a'])

        val learned = model.predict("as", mapOf("ass" to 1))
        assertTrue(learned.hasContext)
        assertValidDistribution(learned.probs, "as learned")
        assertEquals('s', topLetters(learned.probs, 1).first().first)
        assertTrue(learned.probs['s' - 'a'] > allowed.probs['s' - 'a'])

        // Mixed-case duplicate in learned should only restore dictionary base weight once.
        val singleEntry = model.predict("as", mapOf("ass" to 2))
        val mixedCase = model.predict("as", mapOf("Ass" to 1, "ass" to 1))
        assertValidDistribution(mixedCase.probs, "as mixedCase")
        val expectedAssWeight = 1f / (0f + NextLetterModel.DEFAULT_RANK_OFFSET)
        val expectedAskWeight = 1f / (1f + NextLetterModel.DEFAULT_RANK_OFFSET)
        val expectedS = expectedAssWeight + 2f * ln(2f) / NextLetterModel.DEFAULT_RANK_OFFSET
        val expectedRatio = expectedS / expectedAskWeight
        val sScaled = mixedCase.probs['s' - 'a'] - smoothZero()
        val kScaled = mixedCase.probs['k' - 'a'] - smoothZero()
        assertEquals(expectedRatio, sScaled / kScaled, 1e-4f)
        assertTrue(singleEntry.probs['s' - 'a'] > allowed.probs['s' - 'a'])

        // Prefix whose only continuations are offensive bails out unless allowed or learned.
        val offensiveOnly = NextLetterModel(listOf("ass"), offensive = setOf("ass"))
        assertFalse(offensiveOnly.predict("as").hasContext)
        assertTrue(offensiveOnly.predict("as", allowOffensive = true).hasContext)
        assertTrue(offensiveOnly.predict("as", mapOf("ass" to 1)).hasContext)
    }

    @Test
    fun `case folding ignores Turkish default locale`() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            val localeModel = NextLetterModel(enWords, enOffensive)
            val cases = listOf(
                "tim" to listOf("Tim", "TIM"),
                "internet" to listOf("Internet", "INTERNET"),
                "i" to listOf("I"),
            )
            for ((lower, variants) in cases) {
                val expected = localeModel.predict(lower)
                assertTrue("Expected hasContext=true for '$lower'", expected.hasContext)
                assertValidDistribution(expected.probs, lower)
                for (variant in variants) {
                    val actual = localeModel.predict(variant)
                    assertEquals("hasContext mismatch for '$variant'", expected.hasContext, actual.hasContext)
                    assertArrayClose(expected.probs, actual.probs, 0f, "locale variant '$variant'")
                }
            }
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun `contractions skip non-letter next chars safely`() {
        val model = NextLetterModel(listOf("don't", "done", "do"))
        val doDist = model.predict("do")
        assertTrue(doDist.hasContext)
        assertValidDistribution(doDist.probs, "do")
        assertEquals('n', topLetters(doDist.probs, 1).first().first)

        val donDist = model.predict("don")
        assertTrue(donDist.hasContext)
        assertValidDistribution(donDist.probs, "don")
        assertEquals('e', topLetters(donDist.probs, 1).first().first)
    }

    @Test
    fun `precomputed short prefixes match brute-force scan across full en dictionary`() {
        val firstRank = HashMap<String, Int>(enWords.size * 2)
        enWords.forEachIndexed { rank, raw ->
            val word = raw.trim()
            if (word.isEmpty()) return@forEachIndexed
            val key = word.lowercase(Locale.ROOT)
            if (key !in firstRank) firstRank[key] = rank
        }
        val offensiveSet = enOffensive.mapTo(HashSet(enOffensive.size)) { it.trim().lowercase(Locale.ROOT) }
        val learned = mapOf("zebra" to 2, "zzqxa" to 1, "ass" to 3)

        val presentPrefixes = LinkedHashSet<String>()
        for (a in 'a'..'z') {
            presentPrefixes.add("$a")
        }
        for (key in firstRank.keys) {
            if (key.length > 2 && key[0] in 'a'..'z' && key[1] in 'a'..'z' && key[2] in 'a'..'z') {
                presentPrefixes.add(key.substring(0, 2))
            }
        }

        for (prefix in presentPrefixes) {
            val (expectedProbs, expectedHasContext) = bruteForce(firstRank, offensiveSet, prefix, emptyMap(), allowOffensive = false)
            val actual = enModel.predict(prefix)
            assertEquals("hasContext for '$prefix'", expectedHasContext, actual.hasContext)
            assertValidDistribution(actual.probs, prefix)
            assertArrayClose(expectedProbs, actual.probs, 1e-5f, "prefix '$prefix'")

            val (expectedLearned, expectedLearnedCtx) = bruteForce(firstRank, offensiveSet, prefix, learned, allowOffensive = false)
            val actualLearned = enModel.predict(prefix, learned)
            assertEquals("learned hasContext for '$prefix'", expectedLearnedCtx, actualLearned.hasContext)
            assertValidDistribution(actualLearned.probs, "$prefix+learned")
            assertArrayClose(expectedLearned, actualLearned.probs, 1e-5f, "prefix '$prefix'+learned")
        }

        // Spot-check allowOffensive = true equivalence on prefixes containing offensive words.
        for (prefix in listOf("a", "as", "b", "bi", "f", "fu")) {
            val (expectedAllowed, expectedAllowedCtx) = bruteForce(firstRank, offensiveSet, prefix, emptyMap(), allowOffensive = true)
            val actualAllowed = enModel.predict(prefix, allowOffensive = true)
            assertEquals("allowed hasContext for '$prefix'", expectedAllowedCtx, actualAllowed.hasContext)
            assertValidDistribution(actualAllowed.probs, "$prefix+allowOffensive")
            assertArrayClose(expectedAllowed, actualAllowed.probs, 1e-5f, "prefix '$prefix'+allowOffensive")
        }
    }

    @Test
    fun `fillDistribution matches predict and safely reuses caller buffer`() {
        val reusable = FloatArray(NextLetterModel.ALPHABET_SIZE)
        val cases = listOf<Triple<String, Map<String, Int>, Boolean>>(
            Triple("tim", emptyMap(), false),
            Triple("th", mapOf("there" to 2), false),
            Triple("zzqx", emptyMap(), false),
            Triple("as", emptyMap(), true),
            Triple("don'", emptyMap(), false),
            Triple("a", emptyMap(), false),
        )
        for ((prefix, learned, allowOffensive) in cases) {
            val expected = enModel.predict(prefix, learned, allowOffensive)
            val actualHasContext = enModel.fillDistribution(prefix, reusable, learned, allowOffensive)
            assertEquals("hasContext for '$prefix'", expected.hasContext, actualHasContext)
            assertArrayClose(expected.probs, reusable, 0f, "fillDistribution '$prefix'")
        }

        val noSmoothing = NextLetterModel(listOf("ab", "ac"), smoothingEpsilon = 0f)
        val zeroDist = noSmoothing.predict("a")
        assertTrue(zeroDist.hasContext)
        assertValidDistribution(zeroDist.probs, "noSmoothing")
        assertEquals(0f, zeroDist.probs['z' - 'a'], 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `fillDistribution rejects wrong buffer size`() {
        enModel.fillDistribution("th", FloatArray(NextLetterModel.ALPHABET_SIZE - 1))
    }

    private fun bruteForce(
        firstRank: Map<String, Int>,
        offensiveSet: Set<String>,
        prefix: String,
        learned: Map<String, Int>,
        allowOffensive: Boolean,
    ): Pair<FloatArray, Boolean> {
        val mass = DoubleArray(NextLetterModel.ALPHABET_SIZE)
        val offset = NextLetterModel.DEFAULT_RANK_OFFSET.toDouble()
        for ((word, rank) in firstRank) {
            if (!allowOffensive && word in offensiveSet && (learned[word] ?: 0) <= 0) continue
            if (word.length <= prefix.length || !word.startsWith(prefix)) continue
            val next = word[prefix.length]
            if (next in 'a'..'z') {
                mass[next - 'a'] += 1.0 / (rank.toDouble() + offset)
            }
        }
        for ((rawWord, count) in learned) {
            if (count <= 0) continue
            val word = rawWord.trim().lowercase(Locale.ROOT)
            if (word.length <= prefix.length || !word.startsWith(prefix)) continue
            val next = word[prefix.length]
            if (next in 'a'..'z') {
                mass[next - 'a'] += ln(1.0 + count.toDouble()) / offset
            }
        }
        val total = mass.sum()
        if (total <= 0.0) {
            return FloatArray(NextLetterModel.ALPHABET_SIZE) { 1f / NextLetterModel.ALPHABET_SIZE } to false
        }
        val eps = NextLetterModel.DEFAULT_SMOOTHING_EPSILON.toDouble()
        val denom = 1.0 + NextLetterModel.ALPHABET_SIZE * eps
        return FloatArray(NextLetterModel.ALPHABET_SIZE) { i ->
            (((mass[i] / total) + eps) / denom).toFloat()
        } to true
    }

    private fun smoothZero(): Float {
        val eps = NextLetterModel.DEFAULT_SMOOTHING_EPSILON
        return eps / (1f + NextLetterModel.ALPHABET_SIZE * eps)
    }

    private fun assertValidDistribution(probs: FloatArray, label: String) {
        assertEquals("length for $label", NextLetterModel.ALPHABET_SIZE, probs.size)
        var sum = 0f
        for (i in probs.indices) {
            val p = probs[i]
            assertTrue("non-finite at $i for $label: $p", p.isFinite())
            assertTrue("negative at $i for $label: $p", p >= 0f)
            sum += p
        }
        assertEquals("sum for $label", 1f, sum, 1e-4f)
    }

    private fun assertUniform(probs: FloatArray, label: String) {
        val expected = 1f / NextLetterModel.ALPHABET_SIZE
        for (i in probs.indices) {
            assertEquals("uniform[$i] for $label", expected, probs[i], 1e-6f)
        }
    }

    private fun assertArrayClose(expected: FloatArray, actual: FloatArray, delta: Float, label: String) {
        assertEquals("length for $label", expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("$label[${'a' + i}]", expected[i], actual[i], delta)
        }
    }

    private fun topLetters(probs: FloatArray, n: Int): List<Pair<Char, Float>> =
        probs.indices
            .map { ('a' + it) to probs[it] }
            .sortedByDescending { it.second }
            .take(n)

    private fun formatTop(top: List<Pair<Char, Float>>): String =
        top.joinToString(", ") { (ch, p) -> "$ch=${"%.4f".format(Locale.ROOT, p)}" }
}
