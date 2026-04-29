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
        strokeWidth = 6f
    }
    
    private var barWidth = 10f
    private var spacing = 6f
    private var seed: Int = 0

    fun setSeed(newSeed: Int) {
        this.seed = newSeed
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

        val rand = Random(seed)
        var x = barWidth / 2
        
        while (x < w) {
            val barHeight = (0.2f + rand.nextFloat() * 0.8f) * h
            val startY = (h - barHeight) / 2
            val endY = startY + barHeight
            
            canvas.drawLine(x, startY, x, endY, paint)
            x += barWidth + spacing
        }
    }
}
