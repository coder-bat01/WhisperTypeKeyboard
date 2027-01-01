package me.trion.whispertype.ime

import kotlin.math.abs
import kotlin.math.ln

/**
 * Pure-Kotlin Bayesian invisible hit-target scorer and backspace recovery state.
 *
 * Original clean-room implementation (no code copied) following the published
 * methods of:
 * - Gunawardana, Paek & Meek (2010), "Usability Guided Key-Target Resizing for
 *   Soft Keyboards" (anchored core safe zones and Bayesian spatial/language
 *   scoring)
 * - Findlater & Wobbrock (2012), "Personalized Input: Improving Ten-Finger
 *   Touchscreen Typing through Automatic Adaptation" (stationary visual keys
 *   with adapted invisible hit regions)
 * and the Apache-2.0 design concepts of:
 * - AOSP `LatinIME` `KeyDetector` (bounded nearby-key candidate search)
 * - `YEONFEEL96/yeonfeel-keyboard` (adaptive invisible target design concept)
 *
 * Zero Android imports so all invariants run in plain JVM unit tests.
 * Hot-path [pickKeyIndex] performs no heap allocations and uses squared
 * distances only (no `sqrt` / `hypot`).
 */
object DynamicHitTarget {
    const val LETTER_COUNT = 26

    /** Axis-aligned physical hit box for a single letter key (`a`..`z`). */
    class KeyBox(
        val letterIndex: Int,
        val row: Int,
        val left: Float,
        val right: Float,
        val top: Float,
        val bottom: Float,
    ) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        val centerX: Float get() = left + width * 0.5f
        val centerY: Float get() = top + height * 0.5f

        fun contains(x: Float, y: Float): Boolean =
            x >= left && x < right && y >= top && y < bottom

        fun isValid(): Boolean {
            if (letterIndex !in 0 until LETTER_COUNT) return false
            if (!left.isFinite() || !right.isFinite() || !top.isFinite() || !bottom.isFinite()) {
                return false
            }
            val w = width
            val h = height
            return w.isFinite() && w > 0f && h.isFinite() && h > 0f
        }
    }

    /**
     * Scoring and safety parameters.
     *
     * [maxShiftRatio] MUST stay strictly below `0.25f` (default `0.16f`) so
     * off-center double taps within `±0.20` key widths never hijack onto a
     * neighbor.
     */
    data class Config(
        val sigmaX: Float = 0.25f,
        val sigmaY: Float = 0.30f,
        val alpha: Float = 0.35f,
        val coreSafeZoneHalfWidth: Float = 0.34f,
        val maxShiftRatio: Float = 0.16f,
        val epsilon: Float = 1e-3f,
        val minPrefixLength: Int = 2,
        val hysteresisMargin: Float = 0.08f,
        val maxSearchDistanceRatio: Float = 1.2f,
        val allowCrossRow: Boolean = false,
    ) {
        internal fun isValid(): Boolean =
            sigmaX.isFinite() && sigmaX > 0f &&
                sigmaY.isFinite() && sigmaY > 0f &&
                alpha.isFinite() && alpha >= 0f &&
                coreSafeZoneHalfWidth.isFinite() && coreSafeZoneHalfWidth >= 0f &&
                maxShiftRatio.isFinite() && maxShiftRatio > 0f && maxShiftRatio < 0.25f &&
                minPrefixLength >= 0 &&
                epsilon.isFinite() && epsilon > 0f &&
                hysteresisMargin.isFinite() && hysteresisMargin >= 0f &&
                maxSearchDistanceRatio.isFinite() && maxSearchDistanceRatio > 0f
    }

    /** Convenience result wrapper returned by [pickKey]. */
    data class HitResult(
        val physicalIndex: Int,
        val resolvedIndex: Int,
        val snapped: Boolean,
    )

    val DEFAULT_CONFIG: Config = Config()

    /**
     * Resolves the winning index in `boxes[0 until boxCount]` for a touch at
     * `(x, y)` whose physical key is [physicalIdx].
     *
     * Zero-allocation hot path: returns [physicalIdx] whenever safety guards
     * fail, the touch falls inside the anchored core safe zone, or no eligible
     * neighbor beats the physical key by more than [Config.hysteresisMargin].
     */
    fun pickKeyIndex(
        x: Float,
        y: Float,
        boxes: Array<KeyBox>,
        boxCount: Int,
        physicalIdx: Int,
        probs: FloatArray,
        hasContext: Boolean,
        prefixLength: Int,
        config: Config = DEFAULT_CONFIG,
    ): Int {
        if (!hasContext || prefixLength < config.minPrefixLength) return physicalIdx
        if (boxCount <= 0 || boxCount > boxes.size || physicalIdx !in 0 until boxCount) {
            return physicalIdx
        }
        if (probs.size != LETTER_COUNT || !x.isFinite() || !y.isFinite() || !config.isValid()) {
            return physicalIdx
        }

        val phys = boxes[physicalIdx]
        if (!phys.isValid()) return physicalIdx

        for (i in 0 until LETTER_COUNT) {
            if (!probs[i].isFinite()) return physicalIdx
        }

        val effectiveCap = minOf(
            config.maxShiftRatio,
            (0.5f - config.coreSafeZoneHalfWidth).coerceAtLeast(0f),
        )
        if (effectiveCap <= 0f) return physicalIdx

        val physW = phys.width
        val physH = phys.height
        val physCx = phys.centerX
        val physCy = phys.centerY
        val dxPhysAbs = abs(x - physCx)
        val dyPhysAbs = abs(y - physCy)

        // Anchored core safe zone: centered taps (including top/bottom edges
        // in 1D same-row mode) never snap onto a neighbor.
        val coreX = config.coreSafeZoneHalfWidth * physW
        if (!config.allowCrossRow) {
            if (dxPhysAbs <= coreX) return physicalIdx
        } else {
            val coreY = config.coreSafeZoneHalfWidth * physH
            if (dxPhysAbs <= coreX && dyPhysAbs <= coreY) return physicalIdx
        }

        val sx = config.sigmaX * physW
        val sy = config.sigmaY * physH
        if (!sx.isFinite() || sx <= 0f || !sy.isFinite() || sy <= 0f) return physicalIdx

        val maxShiftX = effectiveCap * physW
        val maxShiftY = effectiveCap * physH
        val maxDist = config.maxSearchDistanceRatio * physW
        val maxDistSq = maxDist * maxDist
        if (!maxDistSq.isFinite()) return physicalIdx

        val nxPhys = (x - physCx) / sx
        val nyPhys = (y - physCy) / sy
        val physProb = probs[phys.letterIndex].coerceAtLeast(0f)
        val physScore = -0.5f * (nxPhys * nxPhys + nyPhys * nyPhys) +
            config.alpha * ln(physProb + config.epsilon)

        var bestIdx = physicalIdx
        var bestScore = physScore + config.hysteresisMargin

        for (i in 0 until boxCount) {
            if (i == physicalIdx) continue
            val cand = boxes[i]
            if (!cand.isValid()) continue

            val sameRow = cand.row == phys.row
            if (!sameRow && !config.allowCrossRow) continue

            val candCx = cand.centerX
            val candCy = cand.centerY

            if (sameRow) {
                if (candCx < physCx) {
                    if (x - phys.left > maxShiftX) continue
                } else if (candCx > physCx) {
                    if (phys.right - x > maxShiftX) continue
                } else {
                    continue
                }
            } else {
                if (abs(cand.row - phys.row) != 1) continue
                if (candCy < physCy) {
                    if (y - phys.top > maxShiftY) continue
                } else if (candCy > physCy) {
                    if (phys.bottom - y > maxShiftY) continue
                } else {
                    continue
                }
            }

            val dxCand = x - candCx
            val dyCand = y - candCy
            val distSq = dxCand * dxCand + dyCand * dyCand
            if (distSq > maxDistSq) continue

            val nxCand = dxCand / sx
            val nyCand = dyCand / sy
            val candProb = probs[cand.letterIndex].coerceAtLeast(0f)
            val candScore = -0.5f * (nxCand * nxCand + nyCand * nyCand) +
                config.alpha * ln(candProb + config.epsilon)

            if (candScore > bestScore) {
                bestScore = candScore
                bestIdx = i
            }
        }

        return bestIdx
    }

    /** Convenience wrapper around [pickKeyIndex] returning a [HitResult]. */
    fun pickKey(
        x: Float,
        y: Float,
        boxes: Array<KeyBox>,
        boxCount: Int,
        physicalIdx: Int,
        probs: FloatArray,
        hasContext: Boolean,
        prefixLength: Int,
        config: Config = DEFAULT_CONFIG,
    ): HitResult {
        val resolved = pickKeyIndex(
            x = x,
            y = y,
            boxes = boxes,
            boxCount = boxCount,
            physicalIdx = physicalIdx,
            probs = probs,
            hasContext = hasContext,
            prefixLength = prefixLength,
            config = config,
        )
        return HitResult(
            physicalIndex = physicalIdx,
            resolvedIndex = resolved,
            snapped = resolved != physicalIdx,
        )
    }
}

/**
 * Tracks a just-committed dynamic snap so an immediate Backspace suppresses
 * snapping on the very next retry tap.
 *
 * Pure Kotlin (no Android imports) for deterministic JVM unit testing.
 */
class SnapRecovery {
    private var lastSnapCommitted: String? = null
    private var suppressRemaining: Int = 0

    /** Records the text committed by a snapped tap (empty strings are ignored). */
    fun recordSnap(committedText: String) {
        lastSnapCommitted = committedText.takeIf { it.isNotEmpty() }
    }

    /** Clears pending snap state on normal edits, cursor moves, space, swipe, suggestion, popup, or field switch. */
    fun clearLastSnap() {
        lastSnapCommitted = null
    }

    /**
     * Consumes the pending snap marker; if it was set and [beforeCursor] ends
     * with the snapped text, suppresses snapping for the next tap and returns
     * `true`.
     */
    fun onBackspace(beforeCursor: String): Boolean {
        val committed = lastSnapCommitted ?: return false
        lastSnapCommitted = null
        if (beforeCursor.endsWith(committed)) {
            suppressRemaining = 1
            return true
        }
        return false
    }

    /** Clears both the pending snap marker and any active suppression. */
    fun onDeleteWord() {
        reset()
    }

    /** Clears both the pending snap marker and any active suppression. */
    fun reset() {
        lastSnapCommitted = null
        suppressRemaining = 0
    }

    fun isSuppressed(): Boolean = suppressRemaining > 0

    /** Returns `true` and decrements the remaining count when suppression is active. */
    fun consumeSuppression(): Boolean {
        if (suppressRemaining <= 0) return false
        suppressRemaining--
        return true
    }
}
