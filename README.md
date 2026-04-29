# Messenger Viewer — Android App

A native Android app to view your Facebook Messenger exports, mirroring the web viewer you already have.

---

## 📁 Expected File Structure on Your Phone

Place your exported files anywhere on your Android device:

```
YourFolder/
├── message.json       ← Facebook message export
└── media/             ← All media files
    ├── abc123.jpg
    ├── def456.mp4
    └── ghi789.ogg
```

---

## 🚀 How to Build & Install

### Requirements
- Android Studio Hedgehog (2023.1) or newer
- Android SDK 26+ (Android 8.0+)
- JDK 17

### Steps
1. Open Android Studio → **File → Open** → select the `MessengerViewer` folder
2. Wait for Gradle sync to complete
3. Connect your Android phone via USB (enable USB Debugging in Developer Options)
4. Click **Run ▶** or press `Shift+F10`
5. The app will install and launch on your phone

### Build APK (without USB)
- **Build → Build Bundle(s) / APK(s) → Build APK(s)**
- Find the APK in `app/build/outputs/apk/debug/app-debug.apk`
- Transfer to phone and install (enable "Install from unknown sources")

---

## 📱 App Features

| Tab | Description |
|-----|-------------|
| 💬 All | Full chat history with search, date dividers, media inline |
| 🎵 Voice | All voice/audio messages with inline playback |
| 🎥 Video | Video grid with thumbnail preview and fullscreen player |
| 📷 Images | Images grouped by date in collapsible accordion sections |

### Other Features
- **Search** — filter messages by text or sender name
- **Date dividers** — messages grouped by date
- **Fullscreen image viewer** — tap any image to view fullscreen
- **Fullscreen video player** — native controls
- **Reactions** display
- Supports `.jpg`, `.jpeg`, `.png`, `.gif`, `.mp4`, `.ogg`, `.m4a` and more

---

## 🗂 How It Works

The app uses Android's **Storage Access Framework (SAF)** — you tap "Select Folder" and pick your conversation folder. No file copying needed. The app:
1. Scans the folder for `message.json`
2. Indexes all media files into a lookup map
3. Parses and displays the conversation
4. Resolves media URIs from the JSON to actual files

---

## 🎨 Color Scheme
Matches the web app exactly:
- Primary: `#900C3F` (deep rose)
- Dark: `#581845` (dark purple)
- Gradient: `#bd5a76` → `#C70039`

---

## 📦 Dependencies
- Glide 4.16 — image loading
- Gson 2.10 — JSON parsing
- Material Components 1.11
- AndroidX ViewPager2, RecyclerView, ViewModel, LiveData
