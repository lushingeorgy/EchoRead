# EchoRead

**Your chats, read aloud.** EchoRead is a free, open, fully offline Android
companion app that reads the conversation currently displayed in your chat apps
(WhatsApp, Telegram, Signal, IMO, …) out loud with the device's text-to-speech
voice. While you are inside a chat, a floating overlay bubble lets you trigger
read-aloud of the on-screen messages — oldest first, sentence by sentence —
with full playback control, in the background. EchoRead never modifies, sends,
or intercepts anything in your chat apps; it only reads aloud what the screen
already shows you.

The playback brain (message queue, chat-screen parsing, sentence splitter,
TTS-oriented text cleaning, player state machine) is written in **C++17** and
compiled for Android via the NDK. The Android glue (accessibility reader,
foreground service, UI) is Kotlin.

## 🤖 This is a fully AI-driven project

EchoRead was built end to end by AI coding agents: every line of the C++
core, the Kotlin app, the UI, the tests, and this documentation was designed
and written by AI, working from a human-provided specification and review.
No part of the codebase was hand-written by a human. It is published openly,
as-is, as a demonstration of agentic AI building a complete, working Android
application.

## Features

- **Companion to other apps** — reads the conversation displayed on screen
  through Android's accessibility service. It never modifies, sends, or
  intercepts your chats; it only reads aloud what the screen already shows you.
- **Read chat on demand** — tap the overlay bubble → *Read chat* to read the
  current conversation, oldest visible message first. Reading never starts
  automatically (privacy).
- **Keeps up with the chat** — continues reading new messages as they arrive
  while you stay in the chat; stops when you leave the chat or press stop.
- **Play / pause / resume** · **skip** one sentence or one whole message,
  forward or backward · **stop**.
- **Floating overlay controls** — a draggable bubble on top of your chat apps
  with the full transport (play/pause, skip, stop, speed) plus *Read chat*, and
  a *session recent-messages* list: the messages read aloud during the current
  session — tap any to replay from that message. Tap to expand, drag anywhere,
  close with the × button (turns the overlay off until you re-enable it in
  Settings), long-press to open Settings. Enable it in Settings → *Overlay
  controls* (needs the one-time "display over other apps" permission).
- **Watched apps** — Settings → *Watched apps* chooses which apps EchoRead may
  read. Recommended messengers (WhatsApp, Telegram, Signal, IMO, Snapchat,
  Skype, Threema, Discord, Viber, Line, SMS, …) are pinned in a *Recommended*
  group, listed even when not installed; your other installed apps appear below,
  alphabetically. By default WhatsApp, Telegram, Signal, IMO, and SMS are on.
- **Read-only history** — the app hub (MainActivity) shows the messages read
  aloud, stored locally; tap any message to replay from that message onward.
- **Change the voice** — any voice installed in the system TTS engine (the app
  never bundles audio or voice packs).
- **Change reading speed** — 0.5× to 2.0×.
- **Runs in the background** — foreground service with playback controls in the
  notification.
- **Dark and light themes** — follows the system by default, with a toolbar
  toggle and a 3-way setting (system / light / dark).
- **English + Russian** — the UI is fully localized and follows your system
  language.
- **First-time visual guide** — five illustrated onboarding pages explaining
  the accessibility and overlay permissions, watched apps, controls, and themes.
- **Private by design** — no network calls for playback; no analytics, ads,
  accounts, or telemetry; message history is stored only in a local SQLite
  database (max 1000 messages, oldest trimmed) and can be cleared in Settings.

## How it works

```
┌───────────────────────────────┐  nativeParseChatScreen  ┌─────────────────────────┐
│ ChatAccessibilityService      │  (C++ core parses the   │ MessageStore (SQLite)   │
│ reads the on-screen chat of   │   displayed cells into  │ messages(id, app,       │
│ watched apps — only on an     │   ordered messages)     │ sender, text, read, ts) │
│ explicit "Read chat" trigger  ├────────────────────────►│                         │
└───────────────┬───────────────┘                         └──────────────┬──────────┘
                │ ACTION_READ_CHAT                                       │ history
                ▼                                                        ▼
   ┌────────────────────────────────────────────────────────────────────────────┐
   │ ReadAloudService (foreground, mediaPlayback)                               │
   │   TtsController (Android TextToSpeech) ◄── Speak events ──┐                │
   │   C++ core (libechocore.so, JNI):                          │                │
   │     MessageQueue · chat_screen_parser · split_sentences ·  │                │
   │     sanitize_for_tts · PlayerController ───────────────────┘                │
   └────────────────────────────────▲───────────────────────────────────────────┘
                                    │ state broadcasts / commands
   OverlayService (floating bubble on top of chat apps):
     "Read chat" trigger · session recent-messages list · transport (speed/skip/stop)
   MainActivity (hub) · SettingsActivity:
     history replay · voice/speed · theme · watched apps · accessibility · onboarding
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

On Windows, `build_apk.bat` (assembleDebug), `run_lint.bat` (lint + assemble),
and `run_tests.bat` (native suite; `run_tests.bat full` adds lint + assemble)
wrap Gradle with a workspace-local toolchain.

### Run the C++ core tests (no Android needed)

The native core has a desktop test suite (395 checks):

```bash
# Easiest: from the repo root
run_tests.bat            # native suite only
run_tests.bat full       # native suite + gradle lintDebug + assembleDebug

# Or build the suite directly (MSVC):
cd app/src/main/cpp
cl /std:c++17 /EHsc /Iinclude src\text_processor.cpp src\sentence_splitter.cpp ^
   src\message_queue.cpp src\player_controller.cpp src\chat_screen_parser.cpp ^
   test\native_test.cpp
native_test.exe
```

## First launch

1. The visual guide explains everything in 5 swipes (welcome, accessibility
   permission, overlay permission, watched apps, controls & themes).
2. Grant **accessibility access** (Settings → the in-guide button →
   Accessibility → EchoRead). This is required — it is how EchoRead reads the
   conversation displayed on screen. EchoRead reads only the apps you watch, and
   only when you trigger *Read chat*.
3. (Optional) Grant **"display over other apps"** for the floating overlay
   (Settings → *Overlay controls*).
4. Choose which apps to read in **Settings → Watched apps** (WhatsApp,
   Telegram, Signal, IMO, and SMS are on by default; recommended messengers are
   pinned to the top).
5. Open a chat in a watched app and tap the overlay bubble → **Read chat**.
   EchoRead reads the on-screen conversation oldest-first and keeps reading new
   messages while you stay in the chat.

## Permissions used

| Permission | Why |
|---|---|
| Accessibility service (special access) | Read the chat conversation displayed in watched chat apps |
| Foreground service (`mediaPlayback`) | Keep reading while the app is in the background |
| POST_NOTIFICATIONS (Android 13+) | Show the playback notification |
| Display over other apps (special access) | Floating overlay controls (optional) |

Not used: notification-listener access (removed), INTERNET (removed — the app
makes no network calls; voice downloads belong to system TTS engines).

## Notes & limits

- Voice quality depends on the system TTS engine. For better voices install
  Google Speech Services / Samsung TTS voice packs (free) in system settings.
- Group chats are read message-by-message, exactly as displayed.
- Reading is driven by you — from the overlay or from history. There is no
  "unread" tracking, and EchoRead never marks messages read inside the source
  chat apps.
- A message is marked read in EchoRead's local history when it has been fully
  read aloud.
- Accessibility screen-reading is best-effort across messenger UIs (layouts
  vary); it reads the messages currently displayed on screen.
- The app stores at most 1000 recent messages (oldest trimmed); "Clear message
  history" in Settings wipes them.
- Fully offline: no network calls for playback, no analytics, no ads, no
  accounts, no telemetry.

## Project layout

```
app/src/main/
├── cpp/                      C++ core (NDK) — Android-free, desktop-testable
│   ├── include/echoread/     message.h, message_queue.h, sentence_splitter.h,
│   │                         text_processor.h, player_controller.h, chat_screen_parser.h
│   ├── src/                  implementations (incl. chat_screen_parser.cpp)
│   ├── jni_bridge.cpp        JNI glue (Java_com_echoread_app_NativeBridge_*)
│   ├── test/native_test.cpp  desktop unit tests (395 checks)
│   └── CMakeLists.txt
├── java/com/echoread/app/
│   ├── MainActivity.kt       app hub: history + replay, player card, voice/speed, theme
│   ├── OnboardingActivity.kt first-time visual guide (5 pages)
│   ├── SettingsActivity.kt   reading (accessibility), watched apps, overlay, voice/speed, theme, data
│   ├── NativeBridge.kt       JNI declarations
│   ├── data/                 MessageStore (SQLite), Prefs
│   ├── service/              ReadAloudService (foreground), ChatAccessibilityService
│   │                         (reads watched-app chats), OverlayService (floating controls)
│   ├── tts/TtsController.kt  TextToSpeech wrapper
│   └── ui/                   MessageAdapter, AppAdapter
└── res/                      layouts, themes (light/dark), values-ru (Russian),
                              vectors, illustrations, xml (accessibility config)
```