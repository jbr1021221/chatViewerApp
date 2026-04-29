package com.messengerviewer

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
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

        val uris = intent.getStringArrayListExtra("uris") ?: arrayListOf()
        val currentUri = intent.getStringExtra("uri")
        val startIndex = if (currentUri != null) uris.indexOf(currentUri).coerceAtLeast(0) else 0

        val adapter = MediaPagerAdapter(uris)
        viewPager.adapter = adapter
        viewPager.setCurrentItem(startIndex, false)

        btnClose.setOnClickListener { finish() }
    }

    inner class MediaPagerAdapter(private val uris: List<String>) :
        RecyclerView.Adapter<MediaPagerAdapter.MediaVH>() {

        inner class MediaVH(view: View) : RecyclerView.ViewHolder(view) {
            val ivPhoto: ImageView = view.findViewById(R.id.ivPhoto)
            val progressBar: ProgressBar = view.findViewById(R.id.progressBar)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MediaVH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_media_viewer, parent, false)
            return MediaVH(v)
        }

        override fun onBindViewHolder(holder: MediaVH, position: Int) {
            val uri = uris[position]
            holder.progressBar.visibility = View.VISIBLE
            
            Glide.with(holder.ivPhoto.context)
                .load(Uri.parse(uri))
                .diskCacheStrategy(DiskCacheStrategy.ALL)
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
                        holder.progressBar.visibility = View.GONE
                    }
                })

            holder.ivPhoto.setOnClickListener { 
                // Toggle UI visibility or just finish
                finish() 
            }
        }

        override fun getItemCount() = uris.size
    }
}
