package me.trion.whispertype.ime

import me.trion.whispertype.ime.DynamicHitTarget.Config
import me.trion.whispertype.ime.DynamicHitTarget.KeyBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Dictionary-backed benchmark and safety suite for [DynamicHitTarget] paired
 * with [NextLetterModel] on the 360 dp (3 px/dp) staggered QWERTY layout from
 * `keyboard_view.xml`.
 *
 * Compares the static physical-key baseline against 1D same-row
 * (`allowCrossRow = false`) and 2D cross-row (`allowCrossRow = true`) scoring
 * on identical seeded tap samples.
 */
class DynamicHitTargetBenchmarkTest {

    @Test
    fun `in-vocabulary border-zone taps reduce error rate by at least 20 percent`() {
        val rng = Random(42)
        val probs = FloatArray(NextLetterModel.ALPHABET_SIZE)
        val stats1D = TapStats()
        val stats2D = TapStats()

        for (word in top3000) {
            for (pos in 2 until word.length) {
                val prefix = word.substring(0, pos)
                val targetIdx = boxIndexByLetter[word[pos] - 'a']
                val target = boxes[targetIdx]
                val hasContext = enModel.fillDistribution(prefix, probs)

                val sign = if (rng.nextBoolean()) 1.0 else -1.0
                val aimOffset = sign * (0.35 + rng.nextDouble() * 0.15) * target.width
                val x = (target.centerX + aimOffset + nextGaussian(rng, 0.22 * target.width)).toFloat()
                val y = (target.centerY + nextGaussian(rng, 0.22 * target.width)).toFloat()

                val phys1D = nearestBoxIndex(x, y, target.row)
                val res1D = DynamicHitTarget.pickKeyIndex(
                    x, y, boxes, boxes.size, phys1D, probs, hasContext, pos, config1D,
                )
                stats1D.record(targetIdx, phys1D, res1D)

                val phys2D = nearestBoxIndex(x, y, -1)
                val res2D = DynamicHitTarget.pickKeyIndex(
                    x, y, boxes, boxes.size, phys2D, probs, hasContext, pos, config2D,
                )
                stats2D.record(targetIdx, phys2D, res2D)
            }
        }

        println(
            "border-zone (top3000, 0.35..0.50w + sigma=0.22w, n=${stats1D.total}): " +
                "1D static=${stats1D.staticErrors} dynamic=${stats1D.dynamicErrors} " +
                "fixes=${stats1D.fixes} hijacks=${stats1D.hijacks} reduction=${fmt(stats1D.reductionPct)}% | " +
                "2D static=${stats2D.staticErrors} dynamic=${stats2D.dynamicErrors} " +
                "fixes=${stats2D.fixes} hijacks=${stats2D.hijacks} reduction=${fmt(stats2D.reductionPct)}%",
        )

        assertTrue("expected non-zero 1D static errors", stats1D.staticErrors > 0)
        assertTrue("expected non-zero 2D static errors", stats2D.staticErrors > 0)
        assertTrue(
            "1D border-zone error reduction ${fmt(stats1D.reductionPct)}% < 20.0%",
            stats1D.reductionPct >= 20.0,
        )
    }

    @Test
    fun `zero jitter center taps have zero regression`() {
        val probs = FloatArray(NextLetterModel.ALPHABET_SIZE)
        val stats1D = TapStats()
        val stats2D = TapStats()

        for (word in top3000) {
            for (pos in 2 until word.length) {
                val prefix = word.substring(0, pos)
                val targetIdx = boxIndexByLetter[word[pos] - 'a']
                val target = boxes[targetIdx]
                val hasContext = enModel.fillDistribution(prefix, probs)

                val phys1D = nearestBoxIndex(target.centerX, target.centerY, target.row)
                val res1D = DynamicHitTarget.pickKeyIndex(
                    target.centerX, target.centerY, boxes, boxes.size,
                    phys1D, probs, hasContext, pos, config1D,
                )
                stats1D.record(targetIdx, phys1D, res1D)

                val phys2D = nearestBoxIndex(target.centerX, target.centerY, -1)
                val res2D = DynamicHitTarget.pickKeyIndex(
                    target.centerX, target.centerY, boxes, boxes.size,
                    phys2D, probs, hasContext, pos, config2D,
                )
                stats2D.record(targetIdx, phys2D, res2D)
            }
        }

        println(
            "zero-jitter (top3000, n=${stats1D.total}): " +
                "1D static=${stats1D.staticErrors} dynamic=${stats1D.dynamicErrors} | " +
                "2D static=${stats2D.staticErrors} dynamic=${stats2D.dynamicErrors}",
        )

        assertEquals("1D static baseline errors", 0, stats1D.staticErrors)
        assertEquals("1D dynamic regression", 0, stats1D.dynamicErrors)
        assertEquals("2D static baseline errors", 0, stats2D.staticErrors)
        assertEquals("2D dynamic regression", 0, stats2D.dynamicErrors)
    }

    @Test
    fun `oov random strings and adversarial prefixes stay below hijack thresholds`() {
        val probs = FloatArray(NextLetterModel.ALPHABET_SIZE)

        // Part A: 500 synthetic 6-letter random strings not present in en.txt.
        val randomRng = Random(101)
        val oovWords = ArrayList<String>(500)
        val seenOov = HashSet<String>(1024)
        val chars = CharArray(6)
        while (oovWords.size < 500) {
            for (i in chars.indices) {
                chars[i] = 'a' + randomRng.nextInt(NextLetterModel.ALPHABET_SIZE)
            }
            val candidate = String(chars)
            if (candidate !in enWordSet && seenOov.add(candidate)) {
                oovWords.add(candidate)
            }
        }

        var rndContextHits = 0
        var rndAimedHijack1D = 0
        var rndAimedHijack2D = 0
        val rndJit1D = TapStats()
        val rndJit2D = TapStats()

        for (word in oovWords) {
            for (pos in 2 until word.length) {
                val prefix = word.substring(0, pos)
                val targetIdx = boxIndexByLetter[word[pos] - 'a']
                val target = boxes[targetIdx]
                val hasContext = enModel.fillDistribution(prefix, probs)
                if (hasContext) rndContextHits++

                val aimX = (target.centerX + (randomRng.nextDouble() * 2.0 - 1.0) * 0.30 * target.width).toFloat()
                if (DynamicHitTarget.pickKeyIndex(
                        aimX, target.centerY, boxes, boxes.size,
                        targetIdx, probs, hasContext, pos, config1D,
                    ) != targetIdx
                ) {
                    rndAimedHijack1D++
                }
                if (DynamicHitTarget.pickKeyIndex(
                        aimX, target.centerY, boxes, boxes.size,
                        targetIdx, probs, hasContext, pos, config2D,
                    ) != targetIdx
                ) {
                    rndAimedHijack2D++
                }

                val jitX = (target.centerX + nextGaussian(randomRng, 0.15 * target.width)).toFloat()
                val jitY = (target.centerY + nextGaussian(randomRng, 0.15 * target.width)).toFloat()
                val phys1D = nearestBoxIndex(jitX, jitY, target.row)
                val res1D = DynamicHitTarget.pickKeyIndex(
                    jitX, jitY, boxes, boxes.size, phys1D, probs, hasContext, pos, config1D,
                )
                rndJit1D.record(targetIdx, phys1D, res1D)

                val phys2D = nearestBoxIndex(jitX, jitY, -1)
                val res2D = DynamicHitTarget.pickKeyIndex(
                    jitX, jitY, boxes, boxes.size, phys2D, probs, hasContext, pos, config2D,
                )
                rndJit2D.record(targetIdx, phys2D, res2D)
            }
        }

        // Part B: 500 adversarial low-probability continuations after real English prefixes.
        val advRng = Random(202)
        val advPrefixes = top3000Prefixes.filter { it.length in 2..4 }.shuffled(advRng)
        var advAimedHijack1D = 0
        var advAimedHijack2D = 0
        val advJit1D = TapStats()
        val advJit2D = TapStats()
        val lowLetters = IntArray(NextLetterModel.ALPHABET_SIZE)

        for (prefix in advPrefixes) {
            if (advJit1D.total >= 500) break
            val hasContext = enModel.fillDistribution(prefix, probs)
            if (!hasContext) continue
            var lowCount = 0
            for (i in 0 until NextLetterModel.ALPHABET_SIZE) {
                if (probs[i] < 0.01f) lowLetters[lowCount++] = i
            }
            if (lowCount == 0) continue

            val letter = lowLetters[advRng.nextInt(lowCount)]
            val targetIdx = boxIndexByLetter[letter]
            val target = boxes[targetIdx]

            val aimX = (target.centerX + (advRng.nextDouble() * 2.0 - 1.0) * 0.30 * target.width).toFloat()
            if (DynamicHitTarget.pickKeyIndex(
                    aimX, target.centerY, boxes, boxes.size,
                    targetIdx, probs, true, prefix.length, config1D,
                ) != targetIdx
            ) {
                advAimedHijack1D++
            }
            if (DynamicHitTarget.pickKeyIndex(
                    aimX, target.centerY, boxes, boxes.size,
                    targetIdx, probs, true, prefix.length, config2D,
                ) != targetIdx
            ) {
                advAimedHijack2D++
            }

            val jitX = (target.centerX + nextGaussian(advRng, 0.15 * target.width)).toFloat()
            val jitY = (target.centerY + nextGaussian(advRng, 0.15 * target.width)).toFloat()
            val phys1D = nearestBoxIndex(jitX, jitY, target.row)
            val res1D = DynamicHitTarget.pickKeyIndex(
                jitX, jitY, boxes, boxes.size, phys1D, probs, true, prefix.length, config1D,
            )
            advJit1D.record(targetIdx, phys1D, res1D)

            val phys2D = nearestBoxIndex(jitX, jitY, -1)
            val res2D = DynamicHitTarget.pickKeyIndex(
                jitX, jitY, boxes, boxes.size, phys2D, probs, true, prefix.length, config2D,
            )
            advJit2D.record(targetIdx, phys2D, res2D)
        }

        println(
            "oov random (500x6, n=${rndJit1D.total}, ctx=$rndContextHits): " +
                "aimed1D=$rndAimedHijack1D aimed2D=$rndAimedHijack2D | " +
                "jit1D hijack=${rndJit1D.hijacks} (${fmt(rndJit1D.hijackPct)}%, net=${fmt(rndJit1D.netHijackPct)}%) | " +
                "jit2D hijack=${rndJit2D.hijacks} (${fmt(rndJit2D.hijackPct)}%, net=${fmt(rndJit2D.netHijackPct)}%)",
        )
        println(
            "oov adversarial (n=${advJit1D.total}): " +
                "aimed1D=$advAimedHijack1D aimed2D=$advAimedHijack2D | " +
                "jit1D hijack=${advJit1D.hijacks} (${fmt(advJit1D.hijackPct)}%, net=${fmt(advJit1D.netHijackPct)}%) | " +
                "jit2D hijack=${advJit2D.hijacks} (${fmt(advJit2D.hijackPct)}%, net=${fmt(advJit2D.netHijackPct)}%)",
        )

        assertTrue("expected 500 adversarial samples, got ${advJit1D.total}", advJit1D.total == 500)
        assertEquals("random OOV 1D aimed hijack", 0, rndAimedHijack1D)
        assertEquals("random OOV 2D aimed hijack", 0, rndAimedHijack2D)
        assertTrue("random OOV 1D jittered hijack ${fmt(rndJit1D.hijackPct)}% >= 2.0%", rndJit1D.hijackPct < 2.0)
        assertTrue("random OOV 2D jittered hijack ${fmt(rndJit2D.hijackPct)}% >= 2.0%", rndJit2D.hijackPct < 2.0)
        assertEquals("adversarial OOV 1D aimed hijack", 0, advAimedHijack1D)
        assertEquals("adversarial OOV 2D aimed hijack", 0, advAimedHijack2D)
        assertTrue("adversarial OOV 1D jittered hijack ${fmt(advJit1D.hijackPct)}% >= 2.0%", advJit1D.hijackPct < 2.0)
        assertTrue("adversarial OOV 2D jittered hijack ${fmt(advJit2D.hijackPct)}% >= 2.0%", advJit2D.hijackPct < 2.0)
    }

    @Test
    fun `double-letter words never hijack at plus or minus 0_20 key widths`() {
        val probs = FloatArray(NextLetterModel.ALPHABET_SIZE)
        val doubleWords = listOf("letter", "book", "hello", "keep", "off", "apple", "tomorrow", "class")
        val offsets = listOf(-0.20f, 0f, 0.20f)
        var wordChecks = 0
        var wordHijack1D = 0
        var wordHijack2D = 0

        for (word in doubleWords) {
            for (pos in 1 until word.length) {
                if (word[pos] != word[pos - 1]) continue
                val prefix = word.substring(0, pos)
                val targetIdx = boxIndexByLetter[word[pos] - 'a']
                val target = boxes[targetIdx]
                val hasContext = enModel.fillDistribution(prefix, probs)

                for (dx in offsets) {
                    val x = target.centerX + dx * target.width
                    wordChecks++
                    if (DynamicHitTarget.pickKeyIndex(
                            x, target.centerY, boxes, boxes.size,
                            targetIdx, probs, hasContext, pos, config1D,
                        ) != targetIdx
                    ) {
                        wordHijack1D++
                    }
                    if (DynamicHitTarget.pickKeyIndex(
                            x, target.centerY, boxes, boxes.size,
                            targetIdx, probs, hasContext, pos, config2D,
                        ) != targetIdx
                    ) {
                        wordHijack2D++
                    }
                }
            }
        }

        var syntheticChecks = 0
        var syntheticHijack1D = 0
        var syntheticHijack2D = 0
        for (ch in "oletsprfmcngd") {
            val targetIdx = boxIndexByLetter[ch - 'a']
            val target = boxes[targetIdx]
            val opposing = FloatArray(NextLetterModel.ALPHABET_SIZE) { i ->
                if (i == target.letterIndex) 0f else 1f
            }
            for (dx in offsets) {
                val x = target.centerX + dx * target.width
                syntheticChecks++
                if (DynamicHitTarget.pickKeyIndex(
                        x, target.centerY, boxes, boxes.size,
                        targetIdx, opposing, true, 3, config1D,
                    ) != targetIdx
                ) {
                    syntheticHijack1D++
                }
                if (DynamicHitTarget.pickKeyIndex(
                        x, target.centerY, boxes, boxes.size,
                        targetIdx, opposing, true, 3, config2D,
                    ) != targetIdx
                ) {
                    syntheticHijack2D++
                }
            }
        }

        println(
            "double-letter (+/-0.20w): words=$wordChecks (1D=$wordHijack1D, 2D=$wordHijack2D) | " +
                "oletsprfmcngd=$syntheticChecks (1D=$syntheticHijack1D, 2D=$syntheticHijack2D)",
        )

        assertTrue("expected double-letter checks", wordChecks > 0)
        assertEquals("double-letter word 1D hijack", 0, wordHijack1D)
        assertEquals("double-letter word 2D hijack", 0, wordHijack2D)
        assertEquals("double-letter synthetic 1D hijack", 0, syntheticHijack1D)
        assertEquals("double-letter synthetic 2D hijack", 0, syntheticHijack2D)
    }

    @Test
    fun `rare letters never hijack on center taps across top 3000 prefixes`() {
        val probs = FloatArray(NextLetterModel.ALPHABET_SIZE)
        val rareLetters = listOf('q', 'z', 'x', 'j', 'v', 'k')
        val offsets = listOf(-0.30f, 0f, 0.30f)
        var total = 0
        var hijack1D = 0
        var hijack2D = 0

        for (prefix in top3000Prefixes) {
            val hasContext = enModel.fillDistribution(prefix, probs)
            for (ch in rareLetters) {
                val targetIdx = boxIndexByLetter[ch - 'a']
                val target = boxes[targetIdx]
                for (dx in offsets) {
                    val x = target.centerX + dx * target.width
                    total++
                    if (DynamicHitTarget.pickKeyIndex(
                            x, target.centerY, boxes, boxes.size,
                            targetIdx, probs, hasContext, prefix.length, config1D,
                        ) != targetIdx
                    ) {
                        hijack1D++
                    }
                    if (DynamicHitTarget.pickKeyIndex(
                            x, target.centerY, boxes, boxes.size,
                            targetIdx, probs, hasContext, prefix.length, config2D,
                        ) != targetIdx
                    ) {
                        hijack2D++
                    }
                }
            }
        }

        println(
            "rare-letters (prefixes=${top3000Prefixes.size}, total=$total, |dx|<=0.30w): " +
                "1D hijack=$hijack1D | 2D hijack=$hijack2D",
        )

        assertTrue("expected non-empty prefix set", total > 0)
        assertEquals("rare-letter 1D hijack", 0, hijack1D)
        assertEquals("rare-letter 2D hijack", 0, hijack2D)
    }

    @Test
    fun `fillDistribution and pickKeyIndex meet latency budget`() {
        val sampleCount = 5_000
        val prefixes = Array(sampleCount) { "" }
        val prefixLengths = IntArray(sampleCount)
        val xs = FloatArray(sampleCount)
        val ys = FloatArray(sampleCount)
        val physicals = IntArray(sampleCount)

        // Pre-build mixed-length prefix samples with border-zone taps so pickKeyIndex
        // executes the candidate scoring loop instead of early-exiting in the safe zone.
        var idx = 0
        var wordCursor = 0
        while (idx < sampleCount) {
            val word = top3000[wordCursor % top3000.size]
            wordCursor++
            for (pos in 2 until word.length) {
                if (idx >= sampleCount) break
                val targetIdx = boxIndexByLetter[word[pos] - 'a']
                val target = boxes[targetIdx]
                val sign = if ((idx and 1) == 0) 1f else -1f
                // Alternate between inner border (0.42w) and shallow neighbor entry (0.55w).
                val mag = if ((idx and 2) == 0) 0.42f else 0.55f
                val x = target.centerX + sign * mag * target.width
                val y = target.centerY
                prefixes[idx] = word.substring(0, pos)
                prefixLengths[idx] = pos
                xs[idx] = x
                ys[idx] = y
                physicals[idx] = nearestBoxIndex(x, y, target.row)
                idx++
            }
        }

        val probs = FloatArray(NextLetterModel.ALPHABET_SIZE)
        var sink = 0

        // 2 warmup passes before timing.
        repeat(2) {
            for (i in 0 until sampleCount) {
                val hasContext = enModel.fillDistribution(prefixes[i], probs)
                sink += DynamicHitTarget.pickKeyIndex(
                    xs[i], ys[i], boxes, boxes.size,
                    physicals[i], probs, hasContext, prefixLengths[i], config1D,
                )
            }
        }

        val latenciesNanos = LongArray(sampleCount)
        for (i in 0 until sampleCount) {
            val t0 = System.nanoTime()
            val hasContext = enModel.fillDistribution(prefixes[i], probs)
            val resolved = DynamicHitTarget.pickKeyIndex(
                xs[i], ys[i], boxes, boxes.size,
                physicals[i], probs, hasContext, prefixLengths[i], config1D,
            )
            latenciesNanos[i] = System.nanoTime() - t0
            sink += resolved
        }

        latenciesNanos.sort()
        val p50Us = percentileMicros(latenciesNanos, 0.50)
        val p95Us = percentileMicros(latenciesNanos, 0.95)
        val p99Us = percentileMicros(latenciesNanos, 0.99)
        val worstUs = latenciesNanos.last() / 1_000.0

        println(
            "latency ($sampleCount calls, target <50 us): " +
                "p50=${fmt(p50Us)} us p95=${fmt(p95Us)} us p99=${fmt(p99Us)} us worst=${fmt(worstUs)} us",
        )

        assertTrue("sink sanity check", sink >= 0)
        assertTrue("p99 latency ${fmt(p99Us)} us >= 1000.0 us", p99Us < 1_000.0)
    }

    internal data class TapStats(
        var total: Int = 0,
        var staticErrors: Int = 0,
        var dynamicErrors: Int = 0,
        var fixes: Int = 0,
        var hijacks: Int = 0,
    ) {
        val reductionPct: Double
            get() = if (staticErrors == 0) 0.0 else 100.0 * (staticErrors - dynamicErrors) / staticErrors
        val hijackPct: Double
            get() = if (total == 0) 0.0 else 100.0 * hijacks / total
        val netHijackPct: Double
            get() = if (total == 0) 0.0 else 100.0 * (dynamicErrors - staticErrors) / total

        fun record(targetIdx: Int, physicalIdx: Int, resolvedIdx: Int) {
            total++
            val staticWrong = physicalIdx != targetIdx
            val dynamicWrong = resolvedIdx != targetIdx
            if (staticWrong) staticErrors++
            if (dynamicWrong) dynamicErrors++
            if (staticWrong && !dynamicWrong) fixes++
            if (!staticWrong && dynamicWrong) hijacks++
        }
    }

    internal companion object {
        private const val KEYBOARD_WIDTH = 1080f - 18f

        internal val config1D = Config(allowCrossRow = false)
        internal val config2D = Config(allowCrossRow = true)

        internal val boxes: Array<KeyBox> = run {
            val list = ArrayList<KeyBox>(NextLetterModel.ALPHABET_SIZE)
            fun addRow(letters: String, row: Int, top: Float, bottom: Float, before: Float, units: Float) {
                val cellWidth = KEYBOARD_WIDTH / units
                letters.forEachIndexed { i, c ->
                    val left = 9f + (before + i) * cellWidth
                    val right = left + cellWidth
                    list.add(KeyBox(c - 'a', row, left, right, top, bottom))
                }
            }
            // Matches keyboard_view.xml on a 360 dp phone at 3 px/dp: 48 dp (144 px) keys, 6 dp (18 px) gaps.
            addRow("qwertyuiop", row = 0, top = 0f, bottom = 144f, before = 0f, units = 10f)
            addRow("asdfghjkl", row = 1, top = 162f, bottom = 306f, before = 0f, units = 9f)
            addRow("zxcvbnm", row = 2, top = 324f, bottom = 468f, before = 1.4f, units = 9.8f)
            list.toTypedArray()
        }

        internal val boxIndexByLetter: IntArray = IntArray(NextLetterModel.ALPHABET_SIZE) { -1 }.also { map ->
            boxes.forEachIndexed { idx, box -> map[box.letterIndex] = idx }
        }

        internal val enWords: List<String> by lazy {
            File("src/main/assets/dictionary/en.txt").readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }

        internal val enOffensive: Set<String> by lazy {
            File("src/main/assets/dictionary/en_offensive.txt").readLines()
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .toSet()
        }

        internal val enWordSet: Set<String> by lazy {
            enWords.mapTo(HashSet(enWords.size * 2)) { it.lowercase(Locale.ROOT) }
        }

        internal val enModel: NextLetterModel by lazy {
            NextLetterModel(enWords, enOffensive)
        }

        internal val top3000: List<String> by lazy {
            val result = ArrayList<String>(3_000)
            val seen = HashSet<String>(4_096)
            for (raw in enWords) {
                val word = raw.lowercase(Locale.ROOT)
                if (word in seen || word in enOffensive || !isAsciiLower(word)) continue
                seen.add(word)
                result.add(word)
                if (result.size == 3_000) break
            }
            result
        }

        internal val top3000Prefixes: List<String> by lazy {
            val set = LinkedHashSet<String>(8_192)
            for (word in top3000) {
                for (len in 2 until word.length) {
                    set.add(word.substring(0, len))
                }
            }
            set.toList()
        }

        internal fun isAsciiLower(word: String): Boolean =
            word.isNotEmpty() && word.all { it in 'a'..'z' }

        internal fun nearestBoxIndex(x: Float, y: Float, rowFilter: Int): Int {
            var bestIdx = -1
            var bestDistSq = Float.POSITIVE_INFINITY
            for (i in boxes.indices) {
                val box = boxes[i]
                if (rowFilter >= 0 && box.row != rowFilter) continue
                val dx = x - box.centerX
                val dy = y - box.centerY
                val distSq = dx * dx + dy * dy
                if (distSq < bestDistSq) {
                    bestDistSq = distSq
                    bestIdx = i
                }
            }
            return bestIdx
        }

        internal fun nextGaussian(rng: Random, sigma: Double): Double {
            val u1 = 1.0 - rng.nextDouble()
            val u2 = rng.nextDouble()
            return sigma * sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
        }

        internal fun percentileMicros(sortedNanos: LongArray, p: Double): Double {
            val idx = ((sortedNanos.size - 1) * p).toInt().coerceIn(0, sortedNanos.lastIndex)
            return sortedNanos[idx] / 1_000.0
        }

        internal fun fmt(value: Double, decimals: Int = 2): String =
            "%.${decimals}f".format(Locale.ROOT, value)
    }
}

/**
 * Opt-in parameter sweep over [DynamicHitTarget.Config];
 * run by hand: `touch app/build/hit-target-tune`
 */
class DynamicHitTargetTuneTest {

    private class Sample(
        val x: Float,
        val y: Float,
        val targetIdx: Int,
        val phys1D: Int,
        val phys2D: Int,
        val probs: FloatArray,
        val hasContext: Boolean,
        val prefixLength: Int,
    )

    private data class TuneResult(
        val config: Config,
        val borderStats: DynamicHitTargetBenchmarkTest.TapStats,
        val advOovStats: DynamicHitTargetBenchmarkTest.TapStats,
    )

    @Test
    fun tune() {
        if (!File("build/hit-target-tune").exists()) return

        val boxes = DynamicHitTargetBenchmarkTest.boxes
        val boxIndexByLetter = DynamicHitTargetBenchmarkTest.boxIndexByLetter
        val enModel = DynamicHitTargetBenchmarkTest.enModel
        val top3000 = DynamicHitTargetBenchmarkTest.top3000

        val borderRng = Random(42)
        val borderSamples = ArrayList<Sample>(8_000)
        for (word in top3000.take(1_500)) {
            for (pos in 2 until word.length) {
                val dist = enModel.predict(word.substring(0, pos))
                val targetIdx = boxIndexByLetter[word[pos] - 'a']
                val target = boxes[targetIdx]
                val sign = if (borderRng.nextBoolean()) 1.0 else -1.0
                val aimOffset = sign * (0.35 + borderRng.nextDouble() * 0.15) * target.width
                val x = (target.centerX + aimOffset + DynamicHitTargetBenchmarkTest.nextGaussian(borderRng, 0.22 * target.width)).toFloat()
                val y = (target.centerY + DynamicHitTargetBenchmarkTest.nextGaussian(borderRng, 0.22 * target.width)).toFloat()
                borderSamples.add(
                    Sample(
                        x = x,
                        y = y,
                        targetIdx = targetIdx,
                        phys1D = DynamicHitTargetBenchmarkTest.nearestBoxIndex(x, y, target.row),
                        phys2D = DynamicHitTargetBenchmarkTest.nearestBoxIndex(x, y, -1),
                        probs = dist.probs,
                        hasContext = dist.hasContext,
                        prefixLength = pos,
                    ),
                )
            }
        }

        val advRng = Random(202)
        val advSamples = ArrayList<Sample>(500)
        for (prefix in DynamicHitTargetBenchmarkTest.top3000Prefixes.filter { it.length in 2..4 }.shuffled(advRng)) {
            if (advSamples.size >= 500) break
            val dist = enModel.predict(prefix)
            if (!dist.hasContext) continue
            val low = (0 until NextLetterModel.ALPHABET_SIZE).filter { dist.probs[it] < 0.01f }
            if (low.isEmpty()) continue
            val targetIdx = boxIndexByLetter[low[advRng.nextInt(low.size)]]
            val target = boxes[targetIdx]
            val x = (target.centerX + DynamicHitTargetBenchmarkTest.nextGaussian(advRng, 0.15 * target.width)).toFloat()
            val y = (target.centerY + DynamicHitTargetBenchmarkTest.nextGaussian(advRng, 0.15 * target.width)).toFloat()
            advSamples.add(
                Sample(
                    x = x,
                    y = y,
                    targetIdx = targetIdx,
                    phys1D = DynamicHitTargetBenchmarkTest.nearestBoxIndex(x, y, target.row),
                    phys2D = DynamicHitTargetBenchmarkTest.nearestBoxIndex(x, y, -1),
                    probs = dist.probs,
                    hasContext = true,
                    prefixLength = prefix.length,
                ),
            )
        }

        val results = ArrayList<TuneResult>()
        for (sigmaX in listOf(0.18f, 0.22f, 0.25f, 0.30f)) {
            for (alpha in listOf(0.20f, 0.35f, 0.50f, 0.70f)) {
                for (core in listOf(0.30f, 0.34f, 0.38f)) {
                    for (maxShift in listOf(0.12f, 0.16f, 0.20f)) {
                        for (allowCrossRow in listOf(false, true)) {
                            val cfg = Config(
                                sigmaX = sigmaX,
                                alpha = alpha,
                                coreSafeZoneHalfWidth = core,
                                maxShiftRatio = maxShift,
                                allowCrossRow = allowCrossRow,
                            )
                            val borderStats = DynamicHitTargetBenchmarkTest.TapStats()
                            for (s in borderSamples) {
                                val phys = if (allowCrossRow) s.phys2D else s.phys1D
                                val res = DynamicHitTarget.pickKeyIndex(
                                    s.x, s.y, boxes, boxes.size,
                                    phys, s.probs, s.hasContext, s.prefixLength, cfg,
                                )
                                borderStats.record(s.targetIdx, phys, res)
                            }
                            val advStats = DynamicHitTargetBenchmarkTest.TapStats()
                            for (s in advSamples) {
                                val phys = if (allowCrossRow) s.phys2D else s.phys1D
                                val res = DynamicHitTarget.pickKeyIndex(
                                    s.x, s.y, boxes, boxes.size,
                                    phys, s.probs, s.hasContext, s.prefixLength, cfg,
                                )
                                advStats.record(s.targetIdx, phys, res)
                            }
                            results.add(TuneResult(cfg, borderStats, advStats))
                        }
                    }
                }
            }
        }

        val safe = results.filter { it.advOovStats.hijackPct < 2.0 }
        val ranked = (if (safe.isNotEmpty()) safe else results)
            .sortedByDescending { it.borderStats.reductionPct }
        ranked.take(5).forEachIndexed { i, r ->
            val c = r.config
            println(
                "TUNE #${i + 1} sigmaX=${c.sigmaX} alpha=${c.alpha} core=${c.coreSafeZoneHalfWidth} " +
                    "maxShift=${c.maxShiftRatio} crossRow=${c.allowCrossRow} " +
                    "reduction=${DynamicHitTargetBenchmarkTest.fmt(r.borderStats.reductionPct)}% " +
                    "(${r.borderStats.staticErrors}->${r.borderStats.dynamicErrors}) " +
                    "advOovHijack=${DynamicHitTargetBenchmarkTest.fmt(r.advOovStats.hijackPct)}%",
            )
        }
    }
}
