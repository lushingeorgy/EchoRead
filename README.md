# EchoRead

**Your chats, read aloud.** EchoRead is an Android companion app that listens to
chat notifications from your messaging apps (WhatsApp, Telegram, Signal, IMO,
Snapchat, Skype, Threema, Discord, Viber, Line, SMS, …) and reads the messages
out loud with a free, on-device text-to-speech voice.
Messages are read one by one, starting from the first unread — with full
playback control, in the background.

The playback brain (message queue, sentence splitter, TTS-oriented text
cleaning, player state machine) is written in **C++17** and compiled for
Android via the NDK. The Android glue (notification listener, foreground
service, UI) is Kotlin.

## 🤖 This is a fully AI-driven project

EchoRead was built end to end by AI coding agents: every line of the C++
core, the Kotlin app, the UI, the tests, and this documentation was designed
and written by AI, working from a human-provided specification and review.
No part of the codebase was hand-written by a human. It is published openly,
as-is, as a demonstration of agentic AI building a complete, working Android
application.

## Features

- **Companion to other apps** — captures messages through Android's
  notification stream. It never modifies your chats; it only reads what the
  system already shows you.
- **Read from first unread** — one tap reads every unread message, oldest
  first, one by one.
- **Read one message** — tap any message → *Read this message*.
- **Read all from a selected message** — *Read all from here* reads that
  message and everything after it in the same chat.
- **Play / pause / resume**.
- **Skip** one sentence or one whole message, forward or backward.
- **Floating overlay controls** — a draggable bubble that sits on top of your
  chat apps with the full transport (play/pause, skip, stop, speed, read
  unread) so you never have to leave the conversation to control playback,
  plus a *recent messages* list: tap any captured message — even one already
  marked as read in its chat app — to read aloud from that point.
  Tap it to expand, drag it anywhere, close it with the × button (turns the
  overlay off until you re-enable it in Settings), long-press to open
  Settings. Enable it in Settings → *Overlay controls* (needs the one-time
  "display over other apps" permission).
- **Recommended messengers** — Settings → *Watched apps* pins the popular
  messengers (WhatsApp, Telegram, Signal, IMO, Snapchat, Skype, Threema,
  Discord, Viber, Line, …) in a *Recommended* group at the top; they are listed
  even when not installed, and all your other installed apps appear below,
  alphabetically.
- **Change the voice** — any voice installed in the system TTS engine
  (free; more voice packs can be downloaded in system settings).
- **Change reading speed** — 0.5× to 2.0×.
- **Runs in the background** — foreground service with playback controls in
  the notification.
- **Dark and light themes** — follows the system by default, with an in-app
  toggle (toolbar icon) and a 3-way setting (system / light / dark).
- **First-time visual guide** — five illustrated onboarding pages explaining
  permissions, app selection, controls and themes.
- **Private by design** — no network calls for playback; message history is
  stored only in a local SQLite database (max 1000 messages) and can be
  cleared in Settings.

## How it works

```
┌────────────────────────────┐        ┌─────────────────────────────┐
│ ChatNotificationListener   │ insert │ MessageStore (SQLite)       │
│ (NotificationListenerSvc)  ├───────►│ messages(id, app, sender,   │
│  captures sender + text    │        │ text, read, ts)             │
└────────────┬───────────────┘        └──────────────┬──────────────┘
             │ ACTION_ENQUEUE (live)                │ sync on service start
             ▼                                      ▼
┌─────────────────────────────────────────────────────────────────────┐
│ ReadAloudService (foreground, mediaPlayback)                        │
│   TtsController (Android TextToSpeech) ◄── Speak events ──┐         │
│   nativeOnChunkDone() ──────────────────────────────────► │         │
│                                                            │         │
│   C++ core (libechocore.so, JNI):                          │         │
│     MessageQueue · split_sentences · sanitize_for_tts      │         │
│     PlayerController (idle/playing/paused state machine) ─┘         │
└─────────────────────────────────────────────────────────────────────┘
             ▲
             │ startService(action)
┌────────────┴───────────────┐
│ MainActivity / notification │  controls, message list, themes,
│ SettingsActivity            │  voice/speed, onboarding guide
│ OverlayService (floating)   │  playback bubble on top of chat apps
└─────────────────────────────┘
```

The C++ core is deliberately free of Android dependencies, so it is unit
tested natively on desktop (see below).

### Sentence-level playback

Every message is split into sentences by the C++ splitter, which handles:

- `.`, `!`, `?` boundaries with abbreviation guards (*Dr.*, *e.g.*, …) and
  decimal guards (*3.14*)
- hard splits on newlines (chat messages are line-structured)
- weak splits on `;` and on commas for very long runs (>220 chars)
- Cyrillic / Greek / Latin-1 uppercase detection after a terminator
- TTS cleaning: URLs → "link", emoji dropped, `&` → "and", `<3` → "love",
  `50%` → "50 percent", markdown markers stripped, whitespace collapsed

This is what makes *skip one sentence* meaningful even in messy chat text.

## Building

### Requirements

- Android Studio (Koala or newer) **or** JDK 17 + Android SDK
- Android SDK: platform 35, build-tools 35.0.0
- NDK 26.1.10909125 + CMake 3.22.1 (SDK Manager → "NDK" and "CMake")

### Build with Android Studio

1. Open the `EchoRead` folder (the one containing `settings.gradle`).
2. Let Gradle sync (it downloads AGP 8.5.2 / Kotlin 2.0.21).
3. Run ▶ on an emulator or device (minSdk 26 / Android 8.0).

### Build from the command line

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk
```

### Run the C++ core tests (no Android needed)

The native core has a desktop test suite (161 checks):

```bash
cd app/src/main/cpp
# Linux/macOS
g++ -std=c++17 -Iinclude src/*.cpp test/native_test.cpp -o /tmp/echoread_test && /tmp/echoread_test
# Windows (MSVC)
cl /std:c++17 /EHsc /Iinclude src\text_processor.cpp src\sentence_splitter.cpp ^
   src\message_queue.cpp src\player_controller.cpp test\native_test.cpp
native_test.exe
```

## First launch

1. The visual guide explains everything in 5 swipes.
2. Grant **notification access** (Settings → the in-guide button). This is
   required — it is how EchoRead sees incoming chat messages.
3. Choose which apps to listen to in **Settings → Watched apps**
   (WhatsApp, Telegram, Signal, IMO and other major messengers, SMS etc. are
   on by default; recommended messengers are pinned to the top).
4. Tap **Read from first unread** — or long-press any message for
   *Read this* / *Read all from here*.

## Permissions used

| Permission | Why |
|---|---|
| Notification listener (special access) | Capture messages from chat apps |
| Foreground service (mediaPlayback) | Keep reading while the app is in the background |
| POST_NOTIFICATIONS | Show the playback notification (Android 13+) |
| Display over other apps (special access) | Floating overlay playback controls (optional) |
| WAKE_LOCK | Keep reading when the screen is off |
| INTERNET | Only if you download network TTS voices |

## Notes & limits

- Voice quality depends on the system TTS engine. For better voices install
  Google Speech Services / Samsung TTS voice packs (free) in system settings.
- Group chats appear as separate messages per notification — each is read on
  its own.
- Messages are marked read when they are fully read aloud, or when you
  dismiss their notification in the source chat app.
- The app stores at most 1000 recent messages; "Clear message history" in
  Settings wipes them.

## Project layout

```
app/src/main/
├── cpp/                      C++ core (NDK)
│   ├── include/echoread/     message.h, message_queue.h, sentence_splitter.h,
│   │                         text_processor.h, player_controller.h
│   ├── src/                  implementations
│   ├── jni_bridge.cpp        JNI glue (Java_com_echoread_app_NativeBridge_*)
│   ├── test/native_test.cpp  desktop unit tests (150 checks)
│   └── CMakeLists.txt
├── java/com/echoread/app/
│   ├── MainActivity.kt       message list + player bar
│   ├── OnboardingActivity.kt first-time visual guide
│   ├── SettingsActivity.kt   voice/speed/theme/apps/data
│   ├── NativeBridge.kt       JNI declarations
│   ├── data/                 MessageStore (SQLite), Prefs
│   ├── service/              ReadAloudService (foreground), ChatNotificationListener,
│   │                         OverlayService (floating controls on top of other apps)
│   ├── tts/TtsController.kt  TextToSpeech wrapper
│   └── ui/                   MessageAdapter, AppAdapter
└── res/                      layouts, themes (light/dark), vectors, illustrations
```
