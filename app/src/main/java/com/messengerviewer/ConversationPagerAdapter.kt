package com.messengerviewer

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.messengerviewer.instagram.InstagramReelsFragment

class ConversationPagerAdapter(
    activity: FragmentActivity,
    private val includeReels: Boolean = false
) : FragmentStateAdapter(activity) {

    override fun getItemCount() = if (includeReels) 7 else 6

    override fun createFragment(position: Int): Fragment {
        return when (position) {
            0 -> AllMessagesFragment()
            1 -> VoiceMessagesFragment()
            2 -> VideoMessagesFragment()
            3 -> ImageMessagesFragment()
            4 -> LinkMessagesFragment()
            5 -> StarredMessagesFragment()
            6 -> InstagramReelsFragment()
            else -> AllMessagesFragment()
        }
    }
}
