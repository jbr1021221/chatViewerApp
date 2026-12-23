package com.messengerviewer.unified

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.R

/**
 * In a mixed Unified chat, paints each platform's own chat background behind its messages:
 * WhatsApp's wallpaper behind WhatsApp rows, Messenger's and Instagram's surfaces behind theirs.
 * Active only while the adapter draws each message in its own platform's look.
 */
internal class PlatformBands(context: Context, private val adapter: UnifiedChatAdapter) : RecyclerView.ItemDecoration() {
    private val fill = mapOf(
        ChatPlatform.WHATSAPP to context.getColor(R.color.chat_wallpaper),
        ChatPlatform.MESSENGER to context.getColor(R.color.chat_msg_surface),
        ChatPlatform.INSTAGRAM to context.getColor(R.color.chat_ig_surface)
    )
    private val paint = Paint()
    private val doodles = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val tile = context.getDrawable(R.drawable.ic_archive_doodles)?.mutate()
        if (tile != null) {
            val bitmap = Bitmap.createBitmap(tile.intrinsicWidth, tile.intrinsicHeight, Bitmap.Config.ARGB_8888)
            tile.setBounds(0, 0, bitmap.width, bitmap.height)
            tile.setTint(context.getColor(R.color.chat_wallpaper_doodle))
            tile.draw(Canvas(bitmap))
            shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (adapter.lookPlatform != null || parent.childCount == 0) return
        val rows = (0 until parent.childCount).map(parent::getChildAt)
            .mapNotNull { child ->
                // The chat intro sits in front of the messages; it takes the band of the row after it.
                val holder = parent.getChildViewHolder(child)
                val position = if (holder.bindingAdapter === adapter) holder.bindingAdapterPosition else 0
                if (position == RecyclerView.NO_POSITION) null else Triple(child, position, child.top + child.translationY)
            }
            .sortedBy { it.third }
        val spans = bandSpans(rows.map { (child, _, top) -> top to top + child.height }, parent.height.toFloat())
        // Like WhatsApp's wallpaper, the pattern stays still while messages scroll over it.
        rows.forEachIndexed { index, (_, position, _) ->
            val platform = adapter.platformAt(position) ?: return@forEachIndexed
            val (start, end) = spans[index]
            paint.color = fill.getValue(platform)
            canvas.drawRect(0f, start, parent.width.toFloat(), end, paint)
            if (platform == ChatPlatform.WHATSAPP && doodles.shader != null) {
                canvas.drawRect(0f, start, parent.width.toFloat(), end, doodles)
            }
        }
    }

    companion object {
        /**
         * The band each row paints: from halfway to the row above to halfway to the row below,
         * with the first and last rows reaching the list's edges, so bands meet without gaps.
         */
        internal fun bandSpans(rows: List<Pair<Float, Float>>, height: Float): List<Pair<Float, Float>> =
            rows.mapIndexed { index, (top, bottom) ->
                val start = if (index == 0) minOf(0f, top) else (rows[index - 1].second + top) / 2f
                val end = if (index == rows.lastIndex) maxOf(height, bottom) else (bottom + rows[index + 1].first) / 2f
                start to end
            }
    }
}
