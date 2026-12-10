package com.messengerviewer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

class WaveformView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = resources.displayMetrics.density * 2f
    }
    
    private val spacing = resources.displayMetrics.density * 4f
    private var bars = makeBars(0)

    fun setSeed(newSeed: Int) {
        bars = makeBars(newSeed)
        invalidate()
    }

    fun setWaveColor(color: Int) {
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        var x = paint.strokeWidth / 2
        val maxHeight = (h - paint.strokeWidth).coerceAtLeast(0f)
        var index = 0
        while (x < w - paint.strokeWidth / 2) {
            val barHeight = bars[index % bars.size] * maxHeight
            canvas.drawLine(x, (h - barHeight) / 2, x, (h + barHeight) / 2, paint)
            x += spacing
            index++
        }
    }

    private fun makeBars(seed: Int): FloatArray {
        val random = Random(seed)
        return FloatArray(80) { 0.2f + random.nextFloat() * 0.8f }
    }
}
