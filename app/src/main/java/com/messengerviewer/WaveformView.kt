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
    
    private var spacing = resources.displayMetrics.density * 4f
    private var bars = makeBars(0)
    private var voiceProgress: Float? = null
    private var voicePlayedColor = 0
    private var voiceRemainingColor = 0
    private var voiceShowThumb = false
    private var voiceDotsOnly = false

    fun setSeed(newSeed: Int) {
        bars = makeBars(newSeed)
        invalidate()
    }

    /** Bar thickness and distance between bar centres, in dp. */
    fun setBars(widthDp: Float, spacingDp: Float) {
        paint.strokeWidth = resources.displayMetrics.density * widthDp
        spacing = resources.displayMetrics.density * spacingDp
        invalidate()
    }

    fun setWaveColor(color: Int) {
        paint.color = color
        invalidate()
    }

    fun setVoiceProgress(progress: Float, playedColor: Int, remainingColor: Int, showThumb: Boolean, dotsOnly: Boolean = false) {
        voiceProgress = progress.coerceIn(0f, 1f)
        voicePlayedColor = playedColor
        voiceRemainingColor = remainingColor
        voiceShowThumb = showThumb
        voiceDotsOnly = dotsOnly
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        val progress = voiceProgress
        val currentColor = paint.color
        val thumbRadius = if (progress != null && voiceShowThumb) 5f * resources.displayMetrics.density else 0f
        val start = if (thumbRadius > 0f) thumbRadius else paint.strokeWidth / 2
        val end = w - start
        val thumbPosition = start + (end - start) * (progress ?: 0f)
        var x = start
        val maxHeight = (h - paint.strokeWidth).coerceAtLeast(0f)
        var index = 0
        while (x < end) {
            if (progress != null) paint.color = if (x < thumbPosition) voicePlayedColor else voiceRemainingColor
            val amplitude = bars[index % bars.size]
            val barHeight = amplitude * maxHeight
            if (voiceDotsOnly || (voiceShowThumb && amplitude < .32f)) canvas.drawPoint(x, h / 2, paint)
            else canvas.drawLine(x, (h - barHeight) / 2, x, (h + barHeight) / 2, paint)
            x += spacing
            index++
        }
        if (thumbRadius > 0f) {
            paint.style = Paint.Style.FILL
            paint.color = voicePlayedColor
            canvas.drawCircle(thumbPosition, h / 2, thumbRadius, paint)
            paint.style = Paint.Style.STROKE
        }
        paint.color = currentColor
    }

    private fun makeBars(seed: Int): FloatArray {
        val random = Random(seed)
        return FloatArray(80) { 0.2f + random.nextFloat() * 0.8f }
    }
}
