package me.trion.whispertype.ime

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.util.IdentityHashMap

/**
 * Touch-routing wrapper around the typing rows (`row1`–`row3`).
 *
 * Conceptually inspired by florisboard's `TextKeyboardLayout.kt` (Apache-2.0):
 * the container intercepts `ACTION_DOWN` when a [touchResolver] is installed,
 * resolves each pointer to a target key view in container-local coordinates
 * (including inter-row gaps inside the wrapper), and forwards each pointer's
 * gesture stream to its chosen target with proper local coordinates while
 * preserving screen-space `rawX`/`rawY` and historical move samples.
 *
 * Single-pointer streams use a direct copy + `offsetLocation`. Multi-pointer
 * streams are demultiplexed per target view so two fingers on different keys
 * each produce clean single-pointer streams, while two fingers on the same key
 * produce genuine multi-pointer events.
 *
 * No visual layout properties are altered; setting [touchResolver] to `null`
 * makes this container completely transparent to stock Android dispatch.
 */
class TypingRowsLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    class Resolution(val target: View, val snapped: Boolean)

    /**
     * Resolves a touch-down inside this container (coordinates local to
     * TypingRowsLayout). Return null to let Android handle the touch normally
     * (or when no child matches).
     */
    var touchResolver: ((x: Float, y: Float, pointerId: Int) -> Resolution?)? = null

    /**
     * Called right before dispatching a pointer's DOWN to [target], letting
     * the controller record whether it snapped.
     */
    var onPointerTargetDown: ((target: View, snapped: Boolean) -> Unit)? = null

    /**
     * Called when a pointer's stream targeting [target] finishes
     * (UP / POINTER_UP / CANCEL).
     */
    var onPointerTargetDone: ((target: View) -> Unit)? = null

    private class ActiveTarget(
        val pointerId: Int,
        val child: View,
        val snapped: Boolean,
    )

    private val activeTargets = LinkedHashMap<Int, ActiveTarget>()
    private val snappedCounts = HashMap<View, Int>()
    private val targetDownTimes = IdentityHashMap<View, Long>()

    /** True while [view] is receiving a redirected (snapped) touch stream. */
    fun isSnapped(view: View): Boolean = (snappedCounts[view] ?: 0) > 0

    /**
     * Sends a synthetic `ACTION_CANCEL` to every still-valid active target
     * child, clears tracked pointer/snapped state, and invokes
     * [onPointerTargetDone] once per active pointer.
     */
    fun resetActivePointers() {
        if (activeTargets.isEmpty()) {
            snappedCounts.clear()
            targetDownTimes.clear()
            return
        }
        val entries = activeTargets.values.toList()
        val savedDownTimes = IdentityHashMap<View, Long>(targetDownTimes)
        val distinctTargets = IdentityHashMap<View, Unit>()
        for (entry in entries) distinctTargets[entry.child] = Unit

        // Clear state before dispatching so callbacks observe clean state and
        // re-entrant calls cannot double-cancel.
        activeTargets.clear()
        snappedCounts.clear()
        targetDownTimes.clear()

        val now = SystemClock.uptimeMillis()
        for (target in distinctTargets.keys) {
            if (!isChildValid(target)) continue
            val downTime = savedDownTimes[target] ?: now
            val cancel = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            try {
                target.dispatchTouchEvent(cancel)
            } finally {
                cancel.recycle()
            }
        }
        val onDone = onPointerTargetDone
        if (onDone != null) {
            for (entry in entries) onDone(entry.child)
        }
    }

    override fun onDetachedFromWindow() {
        resetActivePointers()
        super.onDetachedFromWindow()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        return touchResolver != null &&
            ev.actionMasked == MotionEvent.ACTION_DOWN &&
            isShown &&
            hasVisibleChild()
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (activeTargets.isNotEmpty()) resetActivePointers()
                val actionIndex = ev.actionIndex
                val pid = ev.getPointerId(actionIndex)
                val resolution = resolveTarget(ev.getX(actionIndex), ev.getY(actionIndex), pid)
                    ?: return false
                val target = resolution.target
                registerPointer(pid, target, resolution.snapped, ev.eventTime)
                onPointerTargetDown?.invoke(target, resolution.snapped)
                var handled = false
                try {
                    handled = dispatchSinglePointerCopy(ev, target)
                } finally {
                    if (!handled) {
                        finishPointer(pid)
                        onPointerTargetDone?.invoke(target)
                    }
                }
                return handled
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                pruneInvalidTargets()
                val actionIndex = ev.actionIndex
                val pid = ev.getPointerId(actionIndex)
                activeTargets[pid]?.let { stale ->
                    finishPointer(pid)
                    onPointerTargetDone?.invoke(stale.child)
                }
                val resolution = resolveTarget(ev.getX(actionIndex), ev.getY(actionIndex), pid)
                    ?: return true
                val target = resolution.target
                val srcIndices = collectTargetSourceIndices(ev, target, includeIndex = actionIndex)
                val isFirstForTarget = srcIndices.size == 1
                val downTime = if (isFirstForTarget) ev.eventTime else (targetDownTimes[target] ?: ev.eventTime)
                val targetAction = if (isFirstForTarget) {
                    MotionEvent.ACTION_DOWN
                } else {
                    MotionEvent.ACTION_POINTER_DOWN or
                        (srcIndices.indexOf(actionIndex) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                }
                registerPointer(pid, target, resolution.snapped, downTime)
                onPointerTargetDown?.invoke(target, resolution.snapped)
                var handled = false
                try {
                    handled = dispatchSynthetic(
                        ev = ev,
                        target = target,
                        action = targetAction,
                        downTime = downTime,
                        srcIndices = srcIndices,
                        includeHistory = false,
                    )
                } finally {
                    if (!handled) {
                        finishPointer(pid)
                        onPointerTargetDone?.invoke(target)
                    }
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                pruneInvalidTargets()
                if (activeTargets.isEmpty()) return false
                if (ev.pointerCount == 1) {
                    val entry = activeTargets[ev.getPointerId(0)] ?: return activeTargets.isNotEmpty()
                    dispatchSinglePointerCopy(ev, entry.child)
                    return true
                }
                val groups = IdentityHashMap<View, MutableList<Int>>()
                for (i in 0 until ev.pointerCount) {
                    val entry = activeTargets[ev.getPointerId(i)] ?: continue
                    groups.getOrPut(entry.child) { ArrayList(2) }.add(i)
                }
                for ((target, srcIndices) in groups) {
                    val downTime = targetDownTimes[target] ?: ev.downTime
                    dispatchSynthetic(
                        ev = ev,
                        target = target,
                        action = MotionEvent.ACTION_MOVE,
                        downTime = downTime,
                        srcIndices = srcIndices,
                        includeHistory = true,
                    )
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                pruneInvalidTargets()
                val actionIndex = ev.actionIndex
                val pid = ev.getPointerId(actionIndex)
                val entry = activeTargets[pid] ?: return true
                val target = entry.child
                val srcIndices = collectTargetSourceIndices(ev, target, includeIndex = actionIndex)
                val targetAction = if (srcIndices.size == 1) {
                    MotionEvent.ACTION_UP
                } else {
                    MotionEvent.ACTION_POINTER_UP or
                        (srcIndices.indexOf(actionIndex) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                }
                val downTime = targetDownTimes[target] ?: ev.downTime
                try {
                    dispatchSynthetic(
                        ev = ev,
                        target = target,
                        action = targetAction,
                        downTime = downTime,
                        srcIndices = srcIndices,
                        includeHistory = false,
                    )
                } finally {
                    finishPointer(pid)
                    onPointerTargetDone?.invoke(target)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                pruneInvalidTargets()
                val actionIndex = ev.actionIndex
                val pid = ev.getPointerId(actionIndex)
                val entry = activeTargets[pid]
                if (entry != null) {
                    val target = entry.child
                    try {
                        if (ev.pointerCount == 1) {
                            dispatchSinglePointerCopy(ev, target)
                        } else {
                            val srcIndices = collectTargetSourceIndices(ev, target, includeIndex = actionIndex)
                            val downTime = targetDownTimes[target] ?: ev.downTime
                            dispatchSynthetic(
                                ev = ev,
                                target = target,
                                action = MotionEvent.ACTION_UP,
                                downTime = downTime,
                                srcIndices = srcIndices,
                                includeHistory = false,
                            )
                        }
                    } finally {
                        finishPointer(pid)
                        onPointerTargetDone?.invoke(target)
                    }
                }
                if (activeTargets.isNotEmpty()) resetActivePointers()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                resetActivePointers()
                return true
            }

            else -> return false
        }
    }

    private fun resolveTarget(x: Float, y: Float, pointerId: Int): Resolution? {
        val resolved = touchResolver?.invoke(x, y, pointerId)
        if (resolved != null && resolved.target.isShown && isChildValid(resolved.target)) {
            return resolved
        }
        return findDirectHitChild(x, y)?.let { Resolution(it, snapped = false) }
    }

    private fun registerPointer(pointerId: Int, target: View, snapped: Boolean, downTime: Long) {
        if (!targetDownTimes.containsKey(target)) targetDownTimes[target] = downTime
        if (snapped) snappedCounts[target] = (snappedCounts[target] ?: 0) + 1
        activeTargets[pointerId] = ActiveTarget(pointerId, target, snapped)
    }

    private fun finishPointer(pointerId: Int): ActiveTarget? {
        val entry = activeTargets.remove(pointerId) ?: return null
        if (entry.snapped) {
            val remaining = (snappedCounts[entry.child] ?: 0) - 1
            if (remaining <= 0) snappedCounts.remove(entry.child) else snappedCounts[entry.child] = remaining
        }
        if (activeTargets.values.none { it.child === entry.child }) {
            targetDownTimes.remove(entry.child)
        }
        return entry
    }

    private fun pruneInvalidTargets() {
        if (activeTargets.isEmpty()) return
        val removed = ArrayList<View>()
        val it = activeTargets.values.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (!isChildValid(entry.child)) {
                it.remove()
                if (entry.snapped) {
                    val remaining = (snappedCounts[entry.child] ?: 0) - 1
                    if (remaining <= 0) snappedCounts.remove(entry.child) else snappedCounts[entry.child] = remaining
                }
                removed.add(entry.child)
            }
        }
        for (target in removed) {
            if (activeTargets.values.none { it.child === target }) {
                targetDownTimes.remove(target)
            }
            onPointerTargetDone?.invoke(target)
        }
    }

    private fun collectTargetSourceIndices(
        ev: MotionEvent,
        target: View,
        includeIndex: Int,
    ): List<Int> {
        val indices = ArrayList<Int>(2)
        for (i in 0 until ev.pointerCount) {
            if (i == includeIndex || activeTargets[ev.getPointerId(i)]?.child === target) {
                indices.add(i)
            }
        }
        return indices
    }

    private fun dispatchSinglePointerCopy(ev: MotionEvent, target: View): Boolean {
        val (offsetX, offsetY) = offsetRelativeToSelf(target)
        val copy = MotionEvent.obtain(ev)
        return try {
            copy.offsetLocation(-offsetX, -offsetY)
            target.dispatchTouchEvent(copy)
        } finally {
            copy.recycle()
        }
    }

    private fun dispatchSynthetic(
        ev: MotionEvent,
        target: View,
        action: Int,
        downTime: Long,
        srcIndices: List<Int>,
        includeHistory: Boolean,
    ): Boolean {
        val count = srcIndices.size
        val props = Array(count) { dst ->
            MotionEvent.PointerProperties().also { ev.getPointerProperties(srcIndices[dst], it) }
        }
        // Shift samples into screen space before obtain/addBatch, then offset
        // once to target-local coordinates so rawX/rawY stay screen-space and
        // SwipeTouch recovers exact historical screen positions.
        val rawOffsetX = ev.rawX - ev.x
        val rawOffsetY = ev.rawY - ev.y
        val (childOffsetX, childOffsetY) = offsetRelativeToSelf(target)

        fun readCurrentCoords(): Array<MotionEvent.PointerCoords> = Array(count) { dst ->
            MotionEvent.PointerCoords().also {
                ev.getPointerCoords(srcIndices[dst], it)
                it.x += rawOffsetX
                it.y += rawOffsetY
            }
        }

        fun readHistoricalCoords(pos: Int): Array<MotionEvent.PointerCoords> = Array(count) { dst ->
            MotionEvent.PointerCoords().also {
                ev.getHistoricalPointerCoords(srcIndices[dst], pos, it)
                it.x += rawOffsetX
                it.y += rawOffsetY
            }
        }

        val synth = if (includeHistory && ev.historySize > 0) {
            MotionEvent.obtain(
                downTime,
                ev.getHistoricalEventTime(0),
                action,
                count,
                props,
                readHistoricalCoords(0),
                ev.metaState,
                ev.buttonState,
                ev.xPrecision,
                ev.yPrecision,
                ev.deviceId,
                ev.edgeFlags,
                ev.source,
                ev.flags,
            )
        } else {
            MotionEvent.obtain(
                downTime,
                ev.eventTime,
                action,
                count,
                props,
                readCurrentCoords(),
                ev.metaState,
                ev.buttonState,
                ev.xPrecision,
                ev.yPrecision,
                ev.deviceId,
                ev.edgeFlags,
                ev.source,
                ev.flags,
            )
        }

        return try {
            if (includeHistory && ev.historySize > 0) {
                for (h in 1 until ev.historySize) {
                    synth.addBatch(ev.getHistoricalEventTime(h), readHistoricalCoords(h), ev.metaState)
                }
                synth.addBatch(ev.eventTime, readCurrentCoords(), ev.metaState)
            }
            synth.offsetLocation(-(rawOffsetX + childOffsetX), -(rawOffsetY + childOffsetY))
            target.dispatchTouchEvent(synth)
        } finally {
            synth.recycle()
        }
    }

    private fun offsetRelativeToSelf(child: View): Pair<Float, Float> {
        var ox = 0f
        var oy = 0f
        var current: View? = child
        while (current != null && current !== this) {
            ox += current.left + current.translationX
            oy += current.top + current.translationY
            val parent = current.parent
            if (parent is View) {
                ox -= parent.scrollX
                oy -= parent.scrollY
                current = parent
            } else {
                break
            }
        }
        return ox to oy
    }

    private fun isChildValid(child: View): Boolean {
        if (!child.isAttachedToWindow || child.parent == null) return false
        var p = child.parent
        while (p is View) {
            if (p === this) return true
            p = p.parent
        }
        return false
    }

    private fun hasVisibleChild(): Boolean {
        for (i in 0 until childCount) {
            if (getChildAt(i).visibility == View.VISIBLE) return true
        }
        return false
    }

    private fun findDirectHitChild(x: Float, y: Float): View? = findDirectHitChildIn(this, x, y)

    private fun findDirectHitChildIn(group: ViewGroup, x: Float, y: Float): View? {
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val localX = x + group.scrollX - child.left - child.translationX
            val localY = y + group.scrollY - child.top - child.translationY
            if (localX < 0f || localY < 0f || localX >= child.width || localY >= child.height) {
                continue
            }
            if (child is ViewGroup) {
                val nested = findDirectHitChildIn(child, localX, localY)
                if (nested != null) return nested
            } else {
                return child
            }
        }
        return null
    }
}
