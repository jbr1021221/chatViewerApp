# Instagram import verification

This run used the Android 14 emulator in the Asia/Dhaka time zone. It used the [synthetic Instagram fixture](README.md), disposable synthetic Messenger and WhatsApp exports, and the app’s normal launch and Android document pickers.

## Build

`./gradlew :app:assembleDebug :app:testDebugUnitTest --offline` succeeded. All 23 unit tests passed, including 11 Instagram import and Unified Chat tests. Android’s APK signer verified the debug APK. Its SHA-256 digest is `be0a6b96a011a6f3d844f4f847678c18bf9cde34b318ef6c7936da7dd8d5522d`.

## Emulator results

- In light and dark mode, standalone Instagram imported both numbered parts as one conversation. Inbox search, archive and unarchive, and opening an empty chat worked. In-chat search covered a repaired Unicode match, no results, clearing, and previous and next. Jump to Date, Stars, and the Voice, Videos, Images, Links, and Starred tabs worked.
- In light and dark mode, Unified Chat interleaved synthetic Messenger, WhatsApp and Instagram messages in timestamp order. The platform filters, Instagram account filter, source dividers and per-message styling worked. Search, stars, Shared items and Jump to Date opened the expected rows.
- Rotation revealed that Unified Chat could restore a selected match at an offset outside the landscape viewport. The fix positions the selected match inside the new viewport when the screen rotates or the keyboard closes, and preserves the result index. Standalone Instagram also retained its active search through rotation.
- The standalone inbox flagged a corrupt export. Unified Chat kept readable messages when one part of an Instagram source was corrupt and flagged that source as incomplete.
- A missing Instagram photo resolved after granting access to its attachment folder. This worked in standalone Instagram and through Edit Sources in Unified Chat.
- Reinstalling the APK preserved existing synthetic preferences. The export file checksums, legacy archive and star preferences, and untouched synthetic profiles matched after testing.

## Scope and limitations

The UI uses the Stitch Instagram archive layout and initials where profile photos are unavailable. Instagram Notes, live requests and messaging controls have no archive data behind them. The existing Unified rows show the primary attachment for each message. Standalone stars are keyed by timestamp within a conversation.

Instagram and Messenger timestamps retain their exported millisecond values. Day boundaries and displayed times follow the device time zone. WhatsApp keeps the existing local-time interpretation, with minute precision when the export omits seconds.

This run used synthetic exports on an emulator. A physical-phone check and playback across codecs and export variants remain unverified.
