package me.trion.whispertype.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.Button

class HintKeyButton(context: Context) : Button(context) {
    private val density = context.resources.displayMetrics.density
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }

    var hintText: String = ""
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var hintColor: Int = 0xFFC7C7CC.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var hintSizePx: Float = 9f * density
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var hintInsetEndPx: Int = (4f * density).toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var minHeightForHintPx: Int = (36f * density).toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (hintText.isEmpty() || height < minHeightForHintPx) return
        hintPaint.color = hintColor
        hintPaint.textSize = hintSizePx.coerceIn(7f * density, 12f * density)
        val x = (width - hintInsetEndPx).toFloat()
        val y = (3f * density) - hintPaint.fontMetrics.ascent
        canvas.drawText(hintText, x, y, hintPaint)
    }
}
