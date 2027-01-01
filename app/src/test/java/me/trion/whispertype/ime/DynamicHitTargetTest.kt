package me.trion.whispertype.ime

import me.trion.whispertype.ime.DynamicHitTarget.Config
import me.trion.whispertype.ime.DynamicHitTarget.KeyBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit tests for [DynamicHitTarget] scoring invariants and [SnapRecovery]. */
class DynamicHitTargetTest {

    /**
     * Mirrors `SwipeTouchTest`'s 360 dp phone geometry at 3 px/dp:
     * 48 dp (144 px) tall rows with 6 dp (18 px) vertical gaps, 9 px outer
     * horizontal padding, row 1 `W/10`, row 2 `W/9`, row 3 `7` letters offset
     * by `1.4` units of `W/9.8` (leaving SHIFT and BACKSPACE outside `boxes`).
     */
    private val keyboardWidth = 1080f - 18f
    private val row1Width = keyboardWidth / 10f
    private val row2Width = keyboardWidth / 9f
    private val row3Width = keyboardWidth / 9.8f

    private val boxes: Array<KeyBox> = run {
        val list = ArrayList<KeyBox>(26)
        fun addRow(letters: String, row: Int, top: Float, bottom: Float, before: Float, units: Float) {
            val cellWidth = keyboardWidth / units
            letters.forEachIndexed { i, c ->
                val left = 9f + (before + i) * cellWidth
                val right = left + cellWidth
                list.add(KeyBox(c - 'a', row, left, right, top, bottom))
            }
        }
        addRow("qwertyuiop", row = 0, top = 0f, bottom = 144f, before = 0f, units = 10f)
        addRow("asdfghjkl", row = 1, top = 162f, bottom = 306f, before = 0f, units = 9f)
        addRow("zxcvbnm", row = 2, top = 324f, bottom = 468f, before = 1.4f, units = 9.8f)
        list.toTypedArray()
    }

    private fun boxIndex(c: Char): Int {
        val idx = boxes.indexOfFirst { it.letterIndex == c - 'a' }
        check(idx >= 0) { "Missing key '$c'" }
        return idx
    }

    private fun box(c: Char): KeyBox = boxes[boxIndex(c)]

    private fun uniformProbs(): FloatArray = FloatArray(26) { 1f / 26f }

    private fun probsOf(vararg entries: Pair<Char, Float>): FloatArray {
        val probs = FloatArray(26)
        for ((c, p) in entries) probs[c - 'a'] = p
        return probs
    }

    @Test
    fun `uniform distribution, no context, and short prefix always return physical key`() {
        val uniform = uniformProbs()
        val biasedTowardE = probsOf('e' to 1f, 'r' to 0f)

        for (physIdx in boxes.indices) {
            val b = boxes[physIdx]
            for (step in 1 until 20) {
                val x = b.left + b.width * (step / 20f)
                val y = b.centerY
                assertEquals(
                    "uniform should never snap at box $physIdx step $step",
                    physIdx,
                    DynamicHitTarget.pickKeyIndex(x, y, boxes, boxes.size, physIdx, uniform, true, 3),
                )
                assertEquals(
                    "hasContext=false should never snap",
                    physIdx,
                    DynamicHitTarget.pickKeyIndex(x, y, boxes, boxes.size, physIdx, biasedTowardE, false, 3),
                )
                assertEquals(
                    "prefixLength=0 should never snap",
                    physIdx,
                    DynamicHitTarget.pickKeyIndex(x, y, boxes, boxes.size, physIdx, biasedTowardE, true, 0),
                )
                assertEquals(
                    "prefixLength=1 should never snap",
                    physIdx,
                    DynamicHitTarget.pickKeyIndex(x, y, boxes, boxes.size, physIdx, biasedTowardE, true, 1),
                )
            }
        }
    }

    @Test
    fun `core safe zone never snaps even under maximum opposing bias and edge y`() {
        val config = Config()
        val rareLetters = listOf('q', 'z', 'x', 'j', 'v', 'k')
        val fractions = listOf(-0.34f, -0.20f, 0f, 0.20f, 0.34f)
        val yOffsets = listOf(-0.48f, -0.35f, 0f, 0.35f, 0.48f)

        for (c in rareLetters) {
            val physIdx = boxIndex(c)
            val phys = boxes[physIdx]
            val maxOpposing = FloatArray(26) { if (it == phys.letterIndex) 0f else 1f }
            for (fx in fractions) {
                for (fy in yOffsets) {
                    val x = phys.centerX + fx * phys.width
                    val y = phys.centerY + fy * phys.height
                    val resolved = DynamicHitTarget.pickKeyIndex(
                        x, y, boxes, boxes.size, physIdx, maxOpposing, true, 5, config,
                    )
                    assertEquals("core safe zone violated for '$c' at ($fx, $fy)", physIdx, resolved)
                }
            }
        }
    }

    @Test
    fun `hard shift cap never exceeds maxShiftRatio and stays strictly below 0_25 key widths`() {
        val defaultConfig = Config()
        assertTrue(defaultConfig.maxShiftRatio < 0.25f)

        val rIdx = boxIndex('r')
        val eIdx = boxIndex('e')
        val rBox = boxes[rIdx]
        val extremeProbs = probsOf('e' to 1f, 'r' to 0f)

        // Even with aggressive scoring weights, maxShiftRatio=0.16f caps the border.
        val aggressive = Config(
            sigmaX = 1.0f,
            alpha = 5.0f,
            hysteresisMargin = 0f,
            coreSafeZoneHalfWidth = 0.0f,
            maxShiftRatio = 0.16f,
        )
        assertEquals(
            eIdx,
            DynamicHitTarget.pickKeyIndex(
                rBox.left + 0.159f * rBox.width, rBox.centerY,
                boxes, boxes.size, rIdx, extremeProbs, true, 3, aggressive,
            ),
        )
        assertEquals(
            rIdx,
            DynamicHitTarget.pickKeyIndex(
                rBox.left + 0.161f * rBox.width, rBox.centerY,
                boxes, boxes.size, rIdx, extremeProbs, true, 3, aggressive,
            ),
        )

        // Effective cap is min(maxShiftRatio, 0.5 - coreSafeZoneHalfWidth).
        val coreTightened = aggressive.copy(coreSafeZoneHalfWidth = 0.40f, maxShiftRatio = 0.20f)
        assertEquals(
            eIdx,
            DynamicHitTarget.pickKeyIndex(
                rBox.left + 0.095f * rBox.width, rBox.centerY,
                boxes, boxes.size, rIdx, extremeProbs, true, 3, coreTightened,
            ),
        )
        assertEquals(
            rIdx,
            DynamicHitTarget.pickKeyIndex(
                rBox.left + 0.105f * rBox.width, rBox.centerY,
                boxes, boxes.size, rIdx, extremeProbs, true, 3, coreTightened,
            ),
        )

        // Double-tap offsets at ±0.20 row-1 key widths never hijack across rows.
        for (c in "oletsprfmcngd") {
            val physIdx = boxIndex(c)
            val phys = boxes[physIdx]
            val opposing = FloatArray(26) { if (it == phys.letterIndex) 0f else 1f }
            for (dx in listOf(-0.20f, 0.20f)) {
                val x = phys.centerX + dx * row1Width
                for (prefixLen in listOf(1, 2, 5)) {
                    assertEquals(
                        "±0.20w tap hijacked on '$c' prefix=$prefixLen",
                        physIdx,
                        DynamicHitTarget.pickKeyIndex(
                            x, phys.centerY, boxes, boxes.size, physIdx, opposing, true, prefixLen, defaultConfig,
                        ),
                    )
                }
            }
        }
    }

    @Test
    fun `tim border tap near left edge of R snaps to E while inner taps stay on R`() {
        val rIdx = boxIndex('r')
        val eIdx = boxIndex('e')
        val rBox = boxes[rIdx]
        val probs = probsOf('e' to 0.95f, 'r' to 0.001f)

        val edgeHit = DynamicHitTarget.pickKey(
            rBox.left + 0.08f * rBox.width, rBox.centerY,
            boxes, boxes.size, rIdx, probs, hasContext = true, prefixLength = 3,
        )
        assertEquals(rIdx, edgeHit.physicalIndex)
        assertEquals(eIdx, edgeHit.resolvedIndex)
        assertTrue(edgeHit.snapped)

        val centerHit = DynamicHitTarget.pickKey(
            rBox.centerX, rBox.centerY,
            boxes, boxes.size, rIdx, probs, hasContext = true, prefixLength = 3,
        )
        assertEquals(rIdx, centerHit.resolvedIndex)
        assertFalse(centerHit.snapped)

        for (offset in listOf(0.15f, 0.20f)) {
            val innerHit = DynamicHitTarget.pickKey(
                rBox.left + offset * rBox.width, rBox.centerY,
                boxes, boxes.size, rIdx, probs, hasContext = true, prefixLength = 3,
            )
            assertEquals("offset=$offset should stay on R", rIdx, innerHit.resolvedIndex)
            assertFalse(innerHit.snapped)
        }
    }

    @Test
    fun `non-uniform rows 2 and 3 snap cleanly and never reference shift or backspace`() {
        // Row 2 (W/9): tap near left edge of F biased toward D snaps to D.
        val fIdx = boxIndex('f')
        val dIdx = boxIndex('d')
        val fBox = boxes[fIdx]
        assertEquals(row2Width, fBox.width, 0.01f)
        assertEquals(
            dIdx,
            DynamicHitTarget.pickKeyIndex(
                fBox.left + 0.08f * fBox.width, fBox.centerY,
                boxes, boxes.size, fIdx, probsOf('d' to 0.95f, 'f' to 0.001f), true, 2,
            ),
        )

        // Row 3 (W/9.8): tap near left edge of X biased toward Z snaps to Z.
        val xIdx = boxIndex('x')
        val zIdx = boxIndex('z')
        val xBox = boxes[xIdx]
        assertEquals(row3Width, xBox.width, 0.01f)
        assertEquals(
            zIdx,
            DynamicHitTarget.pickKeyIndex(
                xBox.left + 0.08f * xBox.width, xBox.centerY,
                boxes, boxes.size, xIdx, probsOf('z' to 0.95f, 'x' to 0.001f), true, 2,
            ),
        )

        // Outer edges next to SHIFT (left of Z) and BACKSPACE (right of M) stay on letter keys.
        val zBox = boxes[zIdx]
        val mIdx = boxIndex('m')
        val mBox = boxes[mIdx]
        val allExceptZ = FloatArray(26) { if (it == zBox.letterIndex) 0f else 1f }
        val allExceptM = FloatArray(26) { if (it == mBox.letterIndex) 0f else 1f }

        val leftOfZ = DynamicHitTarget.pickKeyIndex(
            zBox.left + 0.01f * zBox.width, zBox.centerY,
            boxes, boxes.size, zIdx, allExceptZ, true, 3,
        )
        assertEquals(zIdx, leftOfZ)
        assertTrue(boxes[leftOfZ].letterIndex in 0..25)

        val rightOfM = DynamicHitTarget.pickKeyIndex(
            mBox.right - 0.01f * mBox.width, mBox.centerY,
            boxes, boxes.size, mIdx, allExceptM, true, 3,
        )
        assertEquals(mIdx, rightOfM)
        assertTrue(boxes[rightOfM].letterIndex in 0..25)
    }

    @Test
    fun `invalid inputs return physical index safely without crashing`() {
        val rIdx = boxIndex('r')
        val rBox = boxes[rIdx]
        val validProbs = probsOf('e' to 0.95f, 'r' to 0.001f)

        // Non-finite coordinates.
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertEquals(rIdx, DynamicHitTarget.pickKeyIndex(bad, rBox.centerY, boxes, boxes.size, rIdx, validProbs, true, 3))
            assertEquals(rIdx, DynamicHitTarget.pickKeyIndex(rBox.centerX, bad, boxes, boxes.size, rIdx, validProbs, true, 3))
        }

        // Empty / invalid boxCount / out-of-range physicalIdx.
        assertEquals(0, DynamicHitTarget.pickKeyIndex(10f, 10f, emptyArray(), 0, 0, validProbs, true, 3))
        assertEquals(-1, DynamicHitTarget.pickKeyIndex(10f, 10f, boxes, boxes.size, -1, validProbs, true, 3))
        assertEquals(rIdx, DynamicHitTarget.pickKeyIndex(rBox.left + 5f, rBox.centerY, boxes, boxes.size + 1, rIdx, validProbs, true, 3))

        // Zero-width, negative-width, and NaN-coordinate KeyBox.
        val badBoxes = arrayOf(
            KeyBox('e' - 'a', 0, 0f, 100f, 0f, 100f),
            KeyBox('r' - 'a', 0, 100f, 100f, 0f, 100f),
        )
        assertFalse(badBoxes[1].isValid())
        assertEquals(1, DynamicHitTarget.pickKeyIndex(100f, 50f, badBoxes, 2, 1, validProbs, true, 3))

        val negativeWidth = KeyBox('r' - 'a', 0, 200f, 100f, 0f, 100f)
        assertFalse(negativeWidth.isValid())
        assertEquals(0, DynamicHitTarget.pickKeyIndex(105f, 50f, arrayOf(negativeWidth), 1, 0, validProbs, true, 3))

        val nanBox = KeyBox('r' - 'a', 0, Float.NaN, 100f, 0f, 100f)
        assertFalse(nanBox.isValid())
        assertEquals(0, DynamicHitTarget.pickKeyIndex(50f, 50f, arrayOf(nanBox), 1, 0, validProbs, true, 3))

        // Wrong probs size.
        assertEquals(rIdx, DynamicHitTarget.pickKeyIndex(rBox.left + 5f, rBox.centerY, boxes, boxes.size, rIdx, FloatArray(25), true, 3))

        // NaN / Inf in probs (physical key and unrelated key).
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            val badPhys = validProbs.copyOf().apply { this['r' - 'a'] = bad }
            val badOther = validProbs.copyOf().apply { this['a' - 'a'] = bad }
            assertEquals(rIdx, DynamicHitTarget.pickKeyIndex(rBox.left + 5f, rBox.centerY, boxes, boxes.size, rIdx, badPhys, true, 3))
            assertEquals(rIdx, DynamicHitTarget.pickKeyIndex(rBox.left + 5f, rBox.centerY, boxes, boxes.size, rIdx, badOther, true, 3))
        }

        // Invalid Config.
        assertEquals(
            rIdx,
            DynamicHitTarget.pickKeyIndex(
                rBox.left + 5f, rBox.centerY, boxes, boxes.size, rIdx, validProbs, true, 3,
                Config(sigmaX = 0f),
            ),
        )
    }

    @Test
    fun `sweeping strictly from R center toward E center flips at most once and is symmetric`() {
        val rIdx = boxIndex('r')
        val eIdx = boxIndex('e')
        val rBox = boxes[rIdx]
        val eBox = boxes[eIdx]
        val toE = probsOf('e' to 0.95f, 'r' to 0.001f)
        val toR = probsOf('r' to 0.95f, 'e' to 0.001f)

        val steps = 500
        var flipsToE = 0
        var last = rIdx
        var firstSnapFromR = -1
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = rBox.centerX - t * (rBox.width * 0.5f)
            val resolved = DynamicHitTarget.pickKeyIndex(x, rBox.centerY, boxes, boxes.size, rIdx, toE, true, 3)
            if (resolved != last) {
                assertEquals(rIdx, last)
                assertEquals(eIdx, resolved)
                flipsToE++
                firstSnapFromR = i
                last = resolved
            }
        }
        assertEquals(1, flipsToE)

        var flipsToR = 0
        last = eIdx
        var firstSnapFromE = -1
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = eBox.centerX + t * (eBox.width * 0.5f)
            val resolved = DynamicHitTarget.pickKeyIndex(x, eBox.centerY, boxes, boxes.size, eIdx, toR, true, 3)
            if (resolved != last) {
                assertEquals(eIdx, last)
                assertEquals(rIdx, resolved)
                flipsToR++
                firstSnapFromE = i
                last = resolved
            }
        }
        assertEquals(1, flipsToR)
        assertEquals(firstSnapFromR, firstSnapFromE)
    }

    @Test
    fun `allowCrossRow respects 2D core safe zone while 1D mode never snaps vertically`() {
        val qIdx = boxIndex('q')
        val aIdx = boxIndex('a')
        val qBox = boxes[qIdx]
        val probs = probsOf('a' to 1f, 'q' to 0f)
        val nearBottomX = qBox.centerX
        val nearBottomY = qBox.bottom - 0.05f * qBox.height

        assertEquals(
            qIdx,
            DynamicHitTarget.pickKeyIndex(
                nearBottomX, nearBottomY, boxes, boxes.size, qIdx, probs, true, 3,
                Config(allowCrossRow = false),
            ),
        )
        assertEquals(
            aIdx,
            DynamicHitTarget.pickKeyIndex(
                nearBottomX, nearBottomY, boxes, boxes.size, qIdx, probs, true, 3,
                Config(allowCrossRow = true),
            ),
        )
        assertEquals(
            qIdx,
            DynamicHitTarget.pickKeyIndex(
                qBox.centerX, qBox.centerY + 0.34f * qBox.height, boxes, boxes.size, qIdx, probs, true, 3,
                Config(allowCrossRow = true),
            ),
        )
    }

    @Test
    fun `KeyBox contains uses half-open bounds`() {
        val rBox = box('r')
        assertTrue(rBox.contains(rBox.left, rBox.top))
        assertTrue(rBox.contains(rBox.centerX, rBox.centerY))
        assertFalse(rBox.contains(rBox.right, rBox.centerY))
        assertFalse(rBox.contains(rBox.centerX, rBox.bottom))
    }

    @Test
    fun `SnapRecovery suppresses exactly one tap after immediate matching backspace`() {
        val recovery = SnapRecovery()
        assertFalse(recovery.isSuppressed())
        assertFalse(recovery.consumeSuppression())

        // Snap R -> E, then immediate Backspace.
        recovery.recordSnap("e")
        assertTrue(recovery.onBackspace("tie"))
        assertTrue(recovery.isSuppressed())

        // Repeated Backspace does not re-trigger.
        assertFalse(recovery.onBackspace("ti"))

        // Suppression applies to exactly one next tap.
        assertTrue(recovery.consumeSuppression())
        assertFalse(recovery.isSuppressed())
        assertFalse(recovery.consumeSuppression())

        // Cursor move / normal edit clears lastSnap before Backspace.
        recovery.recordSnap("e")
        recovery.clearLastSnap()
        assertFalse(recovery.onBackspace("tie"))
        assertFalse(recovery.isSuppressed())

        // Non-matching beforeCursor does not suppress and consumes the pending snap.
        recovery.recordSnap("e")
        assertFalse(recovery.onBackspace("tix"))
        assertFalse(recovery.isSuppressed())
        assertFalse(recovery.onBackspace("tie"))

        // Empty committed text is ignored.
        recovery.recordSnap("")
        assertFalse(recovery.onBackspace("tie"))

        // reset() and onDeleteWord() clear both pending snap and suppression.
        recovery.recordSnap("e")
        assertTrue(recovery.onBackspace("tie"))
        recovery.onDeleteWord()
        assertFalse(recovery.isSuppressed())
        assertFalse(recovery.consumeSuppression())

        recovery.recordSnap("e")
        recovery.reset()
        assertFalse(recovery.onBackspace("tie"))
        assertFalse(recovery.isSuppressed())
    }
}
