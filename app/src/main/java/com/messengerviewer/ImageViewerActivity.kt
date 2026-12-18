package com.messengerviewer

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.ProgressBar
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions

class ImageViewerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_image_viewer)

        // Fullscreen mode
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )
        window.statusBarColor = android.graphics.Color.TRANSPARENT

        val viewPager = findViewById<ViewPager2>(R.id.viewPager)
        val btnClose = findViewById<ImageButton>(R.id.btnClose)

        val currentUri = intent.getStringExtra("uri")
        val uris = intent.getStringArrayListExtra("uris").orEmpty().ifEmpty { listOfNotNull(currentUri) }
        if (uris.isEmpty()) { finish(); return }
        val startIndex = if (currentUri != null) uris.indexOf(currentUri).coerceAtLeast(0) else 0

        val adapter = MediaPagerAdapter(uris)
        viewPager.adapter = adapter
        if (savedInstanceState == null) viewPager.setCurrentItem(startIndex, false)
        val indexLabel = findViewById<TextView>(R.id.photoIndex)
        val previous = findViewById<ImageButton>(R.id.previousPhoto)
        val next = findViewById<ImageButton>(R.id.nextPhoto)
        previous.setOnClickListener { viewPager.currentItem = viewPager.currentItem - 1 }
        next.setOnClickListener { viewPager.currentItem = viewPager.currentItem + 1 }
        fun updateIndex(position: Int) {
            previous.visibility = if (position > 0) View.VISIBLE else View.GONE
            next.visibility = if (position < uris.lastIndex) View.VISIBLE else View.GONE
            indexLabel.text = getString(R.string.photo_position, position + 1, uris.size)
        }
        updateIndex(viewPager.currentItem)
        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = updateIndex(position)
        })

        btnClose.setOnClickListener { finish() }
    }

    inner class MediaPagerAdapter(private val uris: List<String>) :
        RecyclerView.Adapter<MediaPagerAdapter.MediaVH>() {

        inner class MediaVH(view: View) : RecyclerView.ViewHolder(view) {
            val ivPhoto: ImageView = view.findViewById(R.id.ivPhoto)
            val progressBar: ProgressBar = view.findViewById(R.id.progressBar)
            var request: com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable>? = null
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MediaVH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_media_viewer, parent, false)
            return MediaVH(v)
        }

        override fun onBindViewHolder(holder: MediaVH, position: Int) {
            val uri = uris[position]
            clearRequest(holder)
            holder.progressBar.visibility = View.VISIBLE
            
            holder.request = Glide.with(holder.ivPhoto)
                .load(Uri.parse(uri))
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .error(R.drawable.ic_image_placeholder)
                .transition(DrawableTransitionOptions.withCrossFade())
                .into(object : com.bumptech.glide.request.target.CustomTarget<android.graphics.drawable.Drawable>() {
                    override fun onResourceReady(resource: android.graphics.drawable.Drawable, transition: com.bumptech.glide.request.transition.Transition<in android.graphics.drawable.Drawable>?) {
                        holder.ivPhoto.setImageDrawable(resource)
                        holder.progressBar.visibility = View.GONE
                    }
                    override fun onLoadCleared(placeholder: android.graphics.drawable.Drawable?) {
                        holder.ivPhoto.setImageDrawable(placeholder)
                    }
                    override fun onLoadFailed(errorDrawable: android.graphics.drawable.Drawable?) {
                        holder.ivPhoto.setImageDrawable(errorDrawable)
                        holder.progressBar.visibility = View.GONE
                    }
                })

        }

        override fun onViewRecycled(holder: MediaVH) {
            clearRequest(holder)
            super.onViewRecycled(holder)
        }

        private fun clearRequest(holder: MediaVH) {
            holder.request?.let { Glide.with(holder.ivPhoto).clear(it) }
            holder.request = null
        }

        override fun getItemCount() = uris.size
    }
}
