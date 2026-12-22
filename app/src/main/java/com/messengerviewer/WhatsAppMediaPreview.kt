package com.messengerviewer

import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target

/** A resolved reference may still fail to produce a drawable. Keep that state visible and actionable. */
internal fun bindWhatsAppMediaPreview(
    image: ImageView,
    missing: TextView,
    playOverlay: View?,
    uri: Uri?,
    onOpen: () -> Unit,
    onRelink: () -> Unit
) {
    val loader = Glide.with(image)
    loader.clear(image)
    image.setOnClickListener(null)
    playOverlay?.isVisible = false
    missing.setText(R.string.chat_relink_media)
    missing.setOnClickListener { onRelink() }

    fun unavailable() {
        image.visibility = View.INVISIBLE
        missing.isVisible = true
        playOverlay?.isVisible = false
    }

    if (uri == null) {
        unavailable()
        return
    }

    image.visibility = View.VISIBLE
    missing.isVisible = false
    loader.load(uri)
        .placeholder(if (playOverlay == null) R.drawable.ic_photo else R.drawable.ic_video)
        .centerCrop()
        .listener(object : RequestListener<Drawable> {
            override fun onLoadFailed(
                error: GlideException?, model: Any?, target: Target<Drawable>, first: Boolean
            ): Boolean {
                unavailable()
                return true
            }

            override fun onResourceReady(
                resource: Drawable, model: Any, target: Target<Drawable>, dataSource: DataSource, first: Boolean
            ): Boolean {
                playOverlay?.isVisible = true
                image.setOnClickListener { onOpen() }
                return false
            }
        }).into(image)
}
