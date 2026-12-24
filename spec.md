# EchoRead — Specification

**Version:** 1.0.0 (draft) · **Date:** 2026-12-24 · **Language:** English
**Status:** awaiting final user confirmation — binding once confirmed

This document is the **forward-looking, binding contract** for EchoRead. It
describes the product as it must be, not as the current code happens to be.
Every future change must conform to this spec or explicitly amend it (see §2).
Project progress is tracked separately in [progress.md](progress.md) (§10).

---

## 1. Purpose

EchoRead is a free, open, fully offline Android companion app that **reads chat
messages aloud** with the device's text-to-speech engine. It reads **actual
chats**, not notifications: while the user is inside a chat app, a floating
overlay bubble lets the user trigger read-aloud of the conversation on screen.
The app never modifies, sends, or intercepts anything in chat apps.

EchoRead is a fully AI-driven project: designed and implemented by AI coding
agents from this human-provided specification. This spec is the single source
of truth for all future work.

## 2. Governance — how this spec is enforced

1. **Strict conformance.** Before any task, work is checked against this spec.
   If a request conflicts with the spec, work stops and the conflict is
   flagged — never silently deviated from.
2. **Amendments.** Changes to this spec require the user's explicit approval
   and are recorded in the changelog (§11) with rationale. The user may
   override the spec explicitly; overrides are written back into the spec.
3. **Pinned toolchain.** Versions in §4.2 are part of the contract. Upgrades
   are spec amendments, not casual changes.
4. **Quality gates (definition of done).** A change is done only when ALL of:
   - `./gradlew assembleDebug` succeeds;
   - the native desktop test suite (`app/src/main/cpp/test/native_test.cpp`)
     passes;
   - no new lint errors;
   - README.md is updated so documentation matches behavior.
5. **Change management.** Every completed change gets a git commit with a
   descriptive message. Adding any new Android permission requires the user's
   explicit approval *before* implementation.
6. **Testing policy.**
   - New or changed C++ logic must come with native desktop test coverage.
   - New pure Kotlin logic gets JVM unit tests where feasible without heavy
     new dependencies.
   - UI/service changes are verified by build + a manual checklist recorded
     in the task.
7. **Progress tracking.** Project progress is maintained in `progress.md`
   (§10): consulted at the start of work sessions and updated after
   meaningful progress.

## 3. Product invariants (non-negotiable)

1. **Companion only.** EchoRead never modifies, sends, or interacts with
   anything inside chat apps. It only reads aloud what the user is shown.
2. **Fully offline.** No network calls for playback. No analytics, no ads,
   no in-app purchases, no accounts, no telemetry. Free, open publication.
3. **Local history only.** Message history is stored only in a local SQLite
   database, capped at 1000 messages, and can be cleared by the user in
   Settings.
4. **Always-controllable playback.** Playback control is always available via
   the foreground-service notification and the floating overlay.

## 4. Architecture invariants

### 4.1 Structure

1. The **C++17 core is free of Android dependencies** and stays unit-testable
   on desktop. It owns: message queue, sentence splitting, TTS text cleaning,
   player state machine, and parsing of captured chat screens into messages.
2. All Android interaction goes through the **JNI boundary** (`NativeBridge`)
   and Kotlin services/activities.
3. **No new heavy dependencies** without discussion with the user.

### 4.2 Pinned toolchain

| Item | Version |
|---|---|
| minSdk | 26 (Android 8.0) |
| targetSdk | 34 |
| compileSdk | 35 |
| AGP | 8.5.2 |
| Kotlin | 2.0.21 |
| NDK | 26.1.10909125 |
| CMake | 3.22.1 |
| JDK | 17 |
| ABIs | arm64-v8a, armeabi-v7a, x86_64 |

## 5. Feature contract (target product)

### 5.1 Reading chats via the overlay (core flow)

- EchoRead reads the **conversation currently displayed in a foreground chat
  app**, via an AccessibilityService. There is **no notification capture**
  (§7 non-goals).
- Reading starts **only on explicit user action** — a "Read chat" control on
  the overlay. It never auto-reads when a chat is opened (privacy).
- On trigger it reads the current chat's **on-screen messages, oldest visible
  first**, one by one, sentence by sentence.
- It **continues reading new messages as they arrive** while the user stays in
  that chat.
- It **stops when the user leaves the chat** or presses stop.
- Only **watched apps** (§5.4) are read; the accessibility reader activates
  only for them.
- Group chats are read message-by-message, exactly as displayed.

### 5.2 Floating overlay

- Draggable bubble on top of chat apps; tap to expand the panel.
- Panel controls: play/pause, skip sentence/message forward & backward, stop,
  speed, and **Read chat**.
- **Recent messages list:** messages read aloud during the current session;
  tap any to replay from that message.
- × closes the overlay until re-enabled in Settings; long-press opens Settings.
- Enabled in Settings → *Overlay controls* (one-time "display over other
  apps" permission).

### 5.3 Playback engine

- Foreground service (`mediaPlayback`) keeps playback alive in the background,
  with playback controls in the notification (invariant 4).
- Sentence-level playback: messages are split into sentences by the C++
  splitter (terminators with abbreviation/decimal guards, hard splits on
  newlines, weak splits on `;` and long comma runs, Cyrillic/Greek/Latin-1
  uppercase detection) and cleaned for TTS (URLs → "link", emoji dropped,
  `&` → "and", `<3` → "love", `50%` → "50 percent", markdown stripped,
  whitespace collapsed).
- A message is marked read (in local history) when it has been fully read
  aloud.

### 5.4 Watched apps

- Settings → *Watched apps* selects which apps EchoRead may read.
- Recommended messengers (WhatsApp, Telegram, Signal, IMO, Snapchat, Skype,
  Threema, Discord, Viber, Line, SMS apps, …) are pinned in a *Recommended*
  group, listed even when not installed; other installed apps appear below,
  alphabetically.
- Defaults on: WhatsApp, Telegram, Signal, IMO, SMS and other major
  messengers.

### 5.5 Voice and speed

- Any voice installed in the system TTS engine; default is the system default
  voice. The app **never bundles audio or voice packs**.
- Reading speed: 0.5× to 2.0×.

### 5.6 Message history

- Local SQLite only (invariant 3): messages captured by the reader are stored,
  max 1000, oldest trimmed.
- "Clear message history" in Settings wipes it.
- MainActivity shows the history; tapping a message replays it (from that
  message onward).

### 5.7 Themes

- Dark and light themes; 3-way setting (system / light / dark) plus a toolbar
  toggle. Follows the system by default.

### 5.8 Onboarding

- First-time visual guide: five illustrated pages explaining permissions
  (accessibility, overlay), watched apps, controls and themes — rewritten for
  the accessibility-based reading model.

### 5.9 Localization

- **English by default** (base language and fallback).
- **Russian as the second language** (`values-ru`): full UI string
  localization; language follows the system setting.
- No in-app language switcher for now (would be a later amendment).

### 5.10 Publication

- Open publication, as-is, free. No Play Store-specific requirements are
  encoded in this spec.

## 6. Permissions (target)

| Permission | Why |
|---|---|
| Accessibility service (special access) | Read the chat conversation displayed in watched chat apps |
| Foreground service (`mediaPlayback`) | Keep reading while the app is in the background |
| POST_NOTIFICATIONS (Android 13+) | Show the playback notification |
| Display over other apps (special access) | Floating overlay controls (optional) |

Not used: notification-listener access (removed), INTERNET (removed — the app
makes no network calls; voice downloads belong to system TTS engines).

## 7. Non-goals

- No notification capture or notification-based reading of any kind.
- No sending, replying, or modifying anything in chat apps.
- No network features, cloud sync, accounts, or telemetry.
- No ads, analytics, or monetization.
- No iOS or other platforms — Android only.
- No in-app language switcher (for now).
- No bundled voice/audio packs.
- No "unread" concept: there is no unread tracking; reading is driven by the
  user from the overlay or from history.

## 8. Required changes from the current build

The current build (commit `ba6891e`, version 1.0) implements the legacy
notification-based model and is **legacy to be migrated**, not gospel:

1. Remove `ChatNotificationListener`, its manifest registration, and all
   notification-access flows (including the onboarding page for it).
2. Remove the "Read from first unread" / unread-based flows and the
   notification-fed message-list reading.
3. Add an AccessibilityService that reads the foreground chat of watched apps
   (screen → messages parsing implemented in the C++ core with native tests).
4. Rebuild the overlay around the new model: transport + "Read chat" +
   session recent-messages list (replacing the captured-messages list).
5. Update Settings: watched apps now gate the accessibility reader; replace
   notification-access entries with the accessibility permission flow.
6. Rewrite onboarding for the accessibility-based model.
7. Remove the `INTERNET` permission from the manifest.
8. Extract all UI strings and add `values-ru` (Russian).
9. Update README.md to match the new model (including dropping the WAKE_LOCK
   row — it was never declared in the manifest; playback stays alive via the
   foreground service).

## 9. Details resolved during the interview

These follow from the user's answers (rounds 1–3, 2026-12-24); flagged for
final veto:

1. **MainActivity** becomes the app hub: settings entry, voice/speed/theme
   controls, and the read-only message history with replay — no live capture
   list, no "read from first unread".
2. **Overlay recent-messages list** survives the pivot as *session* history
   (messages read aloud via the reader), not captured notifications.
3. **Read state** exists only in EchoRead's local history; EchoRead never
   marks messages read inside the source chat apps (impossible without
   interacting with them).
4. **WAKE_LOCK** is not a target permission (never actually declared); queued
   playback continues via the foreground service.
5. **Accessibility permission** was explicitly chosen by the user as the
   reading mechanism (Q14 = a), with awareness of its sensitivity and of
   Google Play policy restrictions (acceptable for open/sideloaded publication).

## 10. Progress tracking — progress.md

`progress.md` (repo root) records the project's progress: a status snapshot,
the migration checklist from §8, and a dated log. It is **consulted at the
start of every work session and updated after meaningful progress**. It is a
running log, not a contract — this spec remains the binding document.

## 11. Changelog

| Version | Date | Change |
|---|---|---|
| 1.0.0 | 2026-12-24 | Initial specification from interview rounds 1–3. Forward-looking contract; notification-based reading removed, accessibility/overlay reading adopted; EN+RU localization; pinned toolchain; governance, quality gates, and progress.md rules added. |