package com.messengerviewer

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter

class ConversationPagerAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {

    override fun getItemCount() = 6

    override fun createFragment(position: Int): Fragment {
        return when (position) {
            0 -> AllMessagesFragment()
            1 -> VoiceMessagesFragment()
            2 -> VideoMessagesFragment()
            3 -> ImageMessagesFragment()
            4 -> LinkMessagesFragment()
            5 -> StarredMessagesFragment()
            else -> AllMessagesFragment()
        }
    }
}
