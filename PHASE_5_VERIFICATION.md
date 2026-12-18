# Phase 5 verification

Tested revision `ca700a3` on a read-only Pixel 6 emulator running Android 14. The standard debug APK built successfully and passed apksigner verification. Gradle reported NO-SOURCE for the unit test task.

## Search and viewer regression results

Each cell covers both light and dark. All 18 runs passed.

| Archive | WhatsApp style | Messenger style | Instagram style |
| --- | --- | --- | --- |
| Messenger | Pass | Pass | Pass |
| WhatsApp | Pass | Pass | Pass |
| Unified | Pass | Pass | Pass |

A temporary package used the same UI source with a private synthetic content provider and activity test driver. It entered through BiometricGateActivity. Each export contained three matching messages and a missing image. The Unified profile combined both exports.

Each run checked the active day/night configuration, a missing attachment indicator, rapid text changes ending in “orbit” with the expected match count and the chat still active, next and previous counters, a zero-result state with navigation disabled, and clearing search with the original list size restored. The driver launched the image and video activities from the chat with synthetic media, checked for an image drawable and advancing video playback, then closed each viewer and checked the original chat and item count. All 32 changed Phase 4 layouts also inflated in each mode.

In a separate manual check, opening a Messenger chat from the Instagram-style inbox in dark mode and using overflow search showed “1 of 3” with highlighted matches. Both the on-screen arrow and keyboard search key kept the chat open. Long-press showed only Star message. The overflow menu included the existing Choose your name action.

## Screen coverage and design differences

- Chats use the selected skin for headers, bubbles, search controls and missing media. Decorative actions remain inert. Missing media actions vary by archive support.
- Inbox and archived list styles use actual conversation data. Stories, notes, bottom tabs, unread badges and unsupported filters were omitted. WhatsApp archive remains omitted.
- Unlock, archive home, folder selection and empty states use the new palette. Android controls authentication and the system file picker.
- Shared items, insights and date selection have updated layouts. Video tiles use available sender and date metadata. The image viewer has navigation controls and the video player retains Android playback controls. No invented durations or captions were added.
- Unified people and profile forms use source labels. The timeline has filters, platform badges and switch dividers. Settings shows theme and chat style options inline.

## Physical phone follow-up

The ELI-NX9 running Android 16 received the regular debug APK as an in-place update. Its installed SHA-256 matched the built APK, and authentication led to Chat Archives. A separate synthetic package ran the matrix on the phone. After an interrupted first attempt, a full rerun passed all 11 checks in each of the 18 combinations. Both sets of 32 layouts inflated successfully. The temporary package was removed and the regular package remained installed.

## Limits

The driver did not test tapping actual attachment thumbnails, every individual menu action, pixel-level parity, or large archive performance. Layout inflation alone does not verify every interaction.
