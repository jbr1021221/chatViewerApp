# Messenger Viewer | Product and engineering brief for Claude

## What the app does

Messenger Viewer is a native Android app for reading personal chat exports stored on a phone. It opens Messenger JSON files and WhatsApp text files, finds related attachments, and presents them as familiar chat timelines. A person can also link exports from both services under one name and read them in chronological order.

The core use case is finding a memory. Imagine a user remembers a voice note from a friend but cannot remember the date or which app they used. They can browse the friend's combined timeline, narrow it to one platform, or open Messenger's Voice tab and jump back to the surrounding conversation.

The app reads existing archives. It has no live inbox, account sign-in, message sending, or server sync. The field at the bottom of a chat is for search. Instagram is a visual style only. The supported import sources are Messenger and WhatsApp.

## Product goals

- Help people reopen years of conversation quickly and find a particular message, date, photo, link, or recording.
- Preserve context. Users should know who sent a message, when they sent it, and which platform it came from.
- Keep private archives under the user's control. Preserve original files when changing a profile, hiding a conversation, or clearing a list.
- Keep text readable when media is missing. Make it easy to reconnect folders.
- Keep large exports usable. A search, empty result, or navigation action should never crash the chat or unexpectedly return the user to the list.

## Navigation at a glance

- Unlock → Chat Archives
- Messenger → conversation list ↔ Archived Chats → chat → Shared items or Archive insights
- WhatsApp → export folders → conversation list → chat
- Unified Chat or Combine chats → people → new person, edit person, or combined timeline
- Settings is available from home and the individual platform chat menus. Media viewers open from supported attachments.

## Screen guide

### 1. Unlock — BiometricGateActivity

The launcher asks Android to authenticate the user with strong biometrics or their device credential. Success opens Chat Archives. A failed or cancelled prompt offers another attempt. The current code also opens the app when credentials are unenrolled or authentication is unavailable. Treat this as a limitation when describing privacy.

### 2. Chat Archives — PlatformHomeActivity

The landing page offers Messenger, WhatsApp, and Unified Chat. Each source identifies the expected export format. Both the Unified Chat card and Combine chats button go to the same people list. The settings button opens appearance and privacy preferences.

### 3. Folder selection — Android document picker and InAppFolderPickerActivity

Messenger uses Android's folder picker. Choose the directory directly containing conversation JSON files. Keep matching media beside the exports or in the media subfolder. The list scans the selected directory, so choosing a parent several levels above the files may return no chats.

WhatsApp supports folder selection through Android and an in-app folder browser. The browser lets users move through folders, inspect available files, and select the current directory. Choose a folder containing exported TXT files and their attachments. Unified Chat selects individual exports and optional folders separately.

### 4. Messenger conversation list — ConversationListActivity

The first visit prompts the user to select a folder. Later visits reopen the saved folder. Rows show conversation names, initials, previews, and timestamps. The list sorts by preview timestamp. Search filters conversation names. Tap a row to read it. The menu includes changing the folder, viewing archived chats, and settings.

**Archived Chats** is a filtered view of this list. Swipe or long-press a conversation to change its archived status. Long-press asks for confirmation. Unarchiving brings it back into the main list. Back exits archive mode. The app stores this preference by filename, so matching filenames in different folders can overlap.

### 5. Messenger timeline — MainActivity and AllMessagesFragment

The chat opens at the latest messages. It groups messages by date, distinguishes sent and received bubbles, and renders supported attachments. The sender selector identifies which participant represents the user. Long-press a bubble to star or unstar it.

Search filters message text and sender names, ignoring case. The results bar shows the current match and total, with previous and next buttons. Clear the query to restore the timeline. The toolbar also opens the calendar, Shared items, Archive insights, folder selection, and settings.

### 6. Shared items — ConversationPagerAdapter

This is a section of the Messenger chat. It opens on Voice. The tabs appear here, and Back returns to the timeline.

| Tab | What the user can do | Implementation |
| --- | --- | --- |
| Voice | Play recordings and use the long-press action to find the source message. | VoiceMessagesFragment |
| Videos | Browse clips, play a video, or jump to its message. | VideoMessagesFragment |
| Images | Browse thumbnails grouped by date, expand or collapse groups, view a photo, or locate its message. | ImageMessagesFragment |
| Links | Search messages containing URLs and tap a result to revisit the conversation. | LinkMessagesFragment |
| Starred | Search saved messages and tap one to return to its original position. | StarredMessagesFragment |

### 7. Archive insights — StatsDialogFragment

This Messenger dialog summarizes the current conversation. It shows total messages, first and last dates, elapsed time, and each sender's count and percentage. Closing it returns to the chat.

### 8. Jump to date — ArchiveDatePicker

Messenger and WhatsApp use this calendar dialog. It shows activity by day and the selected day's message count. The user changes months, selects a date, and confirms the jump. The chat receives the start of that day in the phone's time zone.

### 9. WhatsApp conversation list — WhatsAppConversationListActivity

Add one or more export folders. The list combines discovered chats, shows previews, and searches contact and participant names. Tap a chat to open it. Clear All Chats asks for confirmation and removes the loaded folder references and list entries. It leaves the original exports on disk.

### 10. WhatsApp timeline — WhatsAppChatActivity and WhatsAppChatFragment

The timeline includes date separators, system events, sent and received messages, and supported media. Choose your name identifies outgoing messages. Link attachment folder helps recover missing media. Users can play voice notes, jump to a date, return to the latest messages, and open settings.

Search covers text, sender names, attachment filenames, and system messages. It excludes date headers. Previous and next navigate matches. A query with no results shows an empty state inside the chat.

### 11. Unified Chat people list — UnifiedPersonListActivity

Each row represents a person the user created. Tap to open their timeline, long-press to edit, or use the add button to create a profile. The user decides which exports belong together.

### 12. New person — CreatePersonActivity

Enter a display name and select at least one WhatsApp TXT or Messenger JSON export. Add the other platform if desired. Attach optional folders for each source to help locate media. Saving creates a local profile with references to the selected files and folders.

### 13. Edit person — EditPersonActivity

Change the display name, replace or remove a linked export, and add, change, or unlink folders for each platform. Delete profile removes the saved association. The underlying exports remain independent of the profile.

### 14. Unified timeline — UnifiedChatActivity and UnifiedChatFragment

The app parses the linked exports, combines messages by timestamp, and shows platform changes in the timeline. All, Messenger, and WhatsApp filters let the user compare sources. Search matches message text within the active platform filter. Edit sources opens the profile editor. A changed profile reloads when the user returns.

### 15. Image viewer — ImageViewerActivity

Opens the selected image in a full-screen pager. When several images are supplied, swipe between them and use the position indicator to track the current image. Close returns to the originating screen.

### 16. Video player — VideoPlayerActivity

Plays the selected local video with Android playback controls. Close returns to the originating screen. Voice playback is handled inline.

### 17. Settings — SettingsActivity

Choose system, light, or dark appearance. Chat styling can follow the source automatically or use WhatsApp, Messenger, or Instagram styling. Users can hide sender names in bubbles, hide the participant name in the toolbar, and choose or reset a wallpaper. These preferences change presentation. They do not redact the original files.

## Engineering context

- Project root is ~/AndroidStudioProjects/MessengerViewer. The application ID is com.messengerviewer.
- Kotlin, Android XML layouts, View Binding, Activities, Fragments, RecyclerView, ViewPager2, ViewModels, LiveData, and coroutines. Start in app/src/main/java/com/messengerviewer and app/src/main/res. Check AndroidManifest.xml for the actual entry points.
- Messenger uses ConversationListViewModel, ArchivePreview, ConversationViewModel, MessengerTimeline, and ChatAdapter. WhatsApp has its own parser and view models in whatsapp/. Combined profiles use unified/PersonProfileStore and UnifiedChatViewModel.
- Local preferences store settings, folder references, archive status, stars, and profiles. The app still needs access to the original exports. Moving a source file or revoking access may require selecting it again.
- The manifest enables Android backup and requests broad storage permissions. Review backup behavior, storage access, and diagnostic logs before making strong privacy claims. Use synthetic exports for development and avoid exposing real message content.
- Build a debug APK with `./gradlew :app:assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`.

## Recent work and regression checks

**Loading.** Messenger previews now stream through JSON. WhatsApp reads lines incrementally and reuses date parsers. Folder queries retrieve file metadata in batches. Both lists use bounded in-memory summary caches when file size and modification time are available. Combined chats build media indexes on demand. A fresh app process still needs to read exports.

**Search crash.** The phone recorded a NullPointerException in ChatBubbleStyle.installScrollGradient. Search exposed rows with no bubble, such as date headers. The gradient updater now skips those rows. On-device tests covered a matching query, a query with no matches, and clearing search in Messenger. All three stayed in the chat. The same styling code is shared with WhatsApp and Unified Chat. Retest those separately.

**Performance baseline.** On one connected phone, two warm Messenger list opens took about 0.32 seconds each. The first chat took about 1.5 seconds on repeat opens. After another installation the list and chat each took over two seconds on first opening. These are approximate tap-to-visible measurements on one archive. No pre-change device benchmark was collected.

## Suggested next work for Claude

Treat these as proposals. Confirm the user's requested scope before implementing a redesign or a data migration.

1. Measure file reading, parsing, attachment lookup, MP4 inspection, timeline building, and first visible messages separately. Compare cold and repeat opens on the same export.
2. For very large archives, evaluate a local message index and loading the newest messages first. Keep search, dates, stars, and shared-item jumps working across the entire archive, including messages outside the visible page.
3. Regression-test rapid typing, previous and next match, clearing search, empty results, missing attachments, revoked folder access, mixed-platform profiles, and returning from media viewers.
4. Preserve the distinction between list search and in-chat search. Never clear user data, remove exports, or bypass the unlock screen as a troubleshooting shortcut.
