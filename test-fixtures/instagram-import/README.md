# Synthetic Instagram export

All names, messages, and files in this fixture were generated for testing. Start at `export/` to test resolving full export-relative paths, or select `export/your_instagram_activity/messages/inbox/` to test selecting the inbox directly.

- `synthetic_chat_001/` contains 10 messages across two newest-first JSON parts. The latest message is a photo. The chat also includes a short video, an MP3 test tone, a missing photo, a shared link, a reel URL, a reaction, and an `is_unsent` flag. One message and its reaction contain UTF-8 bytes represented as Latin-1 JSON escapes. A separate message has correctly encoded accented, Bangla, and emoji text.
- `synthetic_empty_002/` contains a valid export with an empty message array.
- `synthetic_corrupt_003/` contains intentionally truncated JSON.

The shared URLs are test placeholders. The media files are generated test patterns. The parser tests can read everything locally.
