# EchoRead — Progress

Running log of project progress. **Consulted at the start of every work
session; updated after meaningful progress.** The binding contract is
[spec.md](spec.md); this file records where the work stands against it.

## Status snapshot

- **Spec:** v1.0.0 — confirmed by the user 2026-12-24; binding contract.
- **Code:** migrated to the accessibility-based reading model (spec.md
  v1.0.0 §8) — merged into `main` (merge commit `dff579c`) and pushed to
  origin 2026-12-26 (task t7). All spec §2.4 quality gates pass (t8 + t7
  re-run at HEAD `5fd65e3`).- **Migration:** checklist below; items 1–9 all done.
- **Tests:** automated native suite for the C++ core in place (395 checks,
  all passing); `run_tests.bat` runs the §2.4 quality gates.

## Migration checklist (spec §8)

| # | Item | Status |
|---|---|---|
| 1 | Remove `ChatNotificationListener` + notification-access flows | done (t4) |
| 2 | Remove "Read from first unread" / unread-based flows | done (t3 core + t4) |
| 3 | Add AccessibilityService chat reader (C++ parsing + native tests) | done (t3 + t4) |
| 4 | Rebuild overlay: transport + "Read chat" + session recent list | done (t4) |
| 5 | Update Settings (watched apps gate reader; accessibility flow) | done (t4) |
| 6 | Rewrite onboarding for accessibility-based model | done (t4) |
| 7 | Remove `INTERNET` permission | done (t4) |
| 8 | String extraction + Russian localization (`values-ru`) | done (t5) |
| 9 | Update README to match new model (incl. WAKE_LOCK row) | done (t5) |

## Log

### 2026-12-24

- Requirements interview completed (3 rounds); all decisions captured in
  spec.md v1.0.0.
- Key pivot: notification-based reading removed; target model is
  overlay-driven accessibility reading of the foreground chat.
- Created spec.md (draft, awaiting confirmation) and progress.md.
- Built the automated test suite for the C++ core (spec §2.4 gate):
  `app/src/main/cpp/test/native_test.cpp` rewritten as a spec-driven
  suite — 366 checks covering §5.3 TTS cleaning and sentence splitting,
  §4.1/§5.6 message queue, §5.3 player state machine, and the §5.5
  speed range. All pass.
- Spec-conformance fixes the suite surfaced: player speed cap aligned to
  §5.5 (3.0x -> 2.0x; every UI entry point already capped at 2.0x); a
  corrupted two-character guard literal in the TTS cleaner was repaired
  (its branch never fired for a real arrow).
- Added `run_tests.bat` (repo root): one-command runner — native suite
  by default; `run_tests.bat full` additionally runs gradle lintDebug +
  assembleDebug.
- User instruction (2026-12-24): execute the §8 migration per spec v1.0.0.
  This counts as the **final confirmation of the spec** — v1.0.0 is now
  binding; the "awaiting final user confirmation" status is resolved.

### 2026-12-25

- Task t1 (version control, agents.md workflow step 1): prepared the task
  worktree `.agents/worktrees/dsh-17825d2a-0c72` (branch `dsh-17825d2a-0c72`)
  and verified the baseline:
  - Imported the main tree's uncommitted pre-workflow state (overlay
    recent-messages list, self-healing overlay watchdog, watched-apps
    robustness, messenger package-visibility queries, workspace-local gradle
    env in the build scripts) as commit `527c3ce`.
  - Committed the binding contract docs (spec.md v1.0.0, agents.md,
    progress.md) as commit `9b6efff`; the 2026-12-24 user instruction to
    execute the §8 migration is recorded there as the final spec
    confirmation.
  - Build environment: `local.properties` (sdk.dir -> `tools/android-sdk`);
    junctions `tools/` -> main-tree tools (JDK 17, Android SDK) and
    `.gradle-home/` -> main-tree gradle cache (warm; no re-downloads).
  - Baseline gates, verified in a clean detached worktree at `f054f1f` (so
    the in-progress t2/t3 edits in the shared worktree stay untouched):
    native suite 366/366 passed; `build_apk.bat` assembleDebug succeeded
    (app-debug.apk produced).
- Fixed an environment blocker for fresh builds (commit `f054f1f`): endpoint
  security blocks java.exe writes outside the project tree, so
  `:app:validateSigningDebug` failed on `~/.android/debug.keystore.lock`
  (the main tree's earlier successful build reused cached signing results).
  `build_apk.bat` now sets `JAVA_TOOL_OPTIONS=-Duser.home=<tree>\.android-home`
  so AGP's debug keystore lands inside the workspace, seeded from the
  canonical keystore. `run_lint.bat` and `run_tests.bat full` still need the
  same treatment before their gradle gates run.
- Note: a stale main-tree copy of progress.md briefly overwrote the
  committed confirmation entry in the working tree; restored from git
  (commit `9b6efff`). Worktree docs are canonical - do not re-copy them
  from the main tree.
- Design step (agents.md workflow 2, task t2) done: deliverables under
  `design/` — overlay panel, main hub, settings, onboarding (five pages),
  full EN/RU copy list with resource keys, visual direction and interaction
  notes (commit ce7c5fe).
- Design decisions: "Read chat" replaces "Read unread"; session-scoped
  recent list; accessibility permission block replaces notification access;
  auto-play removed (read-on-trigger only); 3-way theme setting plus toolbar
  cycle; new `illus_overlay` vector; `illus_permission` refreshed (bell
  becomes a chat bubble).
- Flagged for user veto: watched-app defaults read as WhatsApp, Telegram,
  Signal, IMO, SMS (§5.4 "other major messengers" interpreted as those five).
- User veto resolved 2026-12-25: **Big 5 on, rest off** — WhatsApp,
  Telegram, Signal, IMO and the SMS apps on by default; the other
  recommended messengers (Snapchat, Skype, Threema, Discord, Viber, Line)
  listed but off. Matches `Prefs.DEFAULT_WATCHED` as implemented in t4.
- Task t4 (coder — Android side of the migration, spec §8.1–§8.7, §5.1,
  §5.2, §5.6–§5.8, §6, §9). Work committed in three chunks on
  `dsh-17825d2a-0c72`:
  - **(1/3) resources**: `strings.xml` rewritten per design/copy.md (all
    notification-access/unread strings removed, new accessibility-model
    keys added); manifest — `ChatNotificationListener` registration and the
    `INTERNET` permission removed (§8.1/§8.7), `ChatAccessibilityService`
    registered with `BIND_ACCESSIBILITY_SERVICE` +
    `res/xml/accessibility_service_config.xml`; `illus_permission`
    refreshed (bell → chat bubble) and new `illus_overlay` drawn per
    design/onboarding.md.
  - **(2/3) data/JNI/services**: `ChatNotificationListener` deleted; new
    `ChatAccessibilityService` (watched-app gated in code, on-demand cell
    extraction feeding the C++ parser; read-on-trigger only, never
    auto-read); `ReadAloudService` rewritten — `ACTION_READ_CHAT` captures
    → `nativeParseChatScreen` → local history → play oldest-first; session
    polling continues reading new messages while the user stays in the chat
    and stops when they leave or press stop (§5.1); all unread/auto-play/
    listener-enqueue flows removed (§8.2); notification keeps transport
    controls (invariant 4) with no unread counts; `OverlayService`
    rebuilt per design/overlay-panel.md — "Read chat" trigger (gated on a
    watched chat in the foreground, else the hint string) replaces "Read
    unread", session recent-messages list (newest first, cap 50, cleared on
    close) replaces the captured-messages list, open-app button removed
    (long-press opens Settings); `NativeBridge`/`jni_bridge.cpp` — unread
    natives removed, stateless `nativeParseChatScreen` added (signatures
    kept in sync); `Prefs` — auto-play removed, overlay default on,
    defaults = Big 5 per the resolved veto; `MessageStore` —
    content-based dedup insert for captured messages, unread queries and
    notification-era helpers removed.
  - **(3/3) UI**: `MainActivity` is the hub (§9.1) — settings entry,
    voice/speed/theme controls (3-way theme cycle with toast), read-only
    history with tap-to-replay (§5.6); no capture list, no unread button;
    `SettingsActivity` per design/settings.md — Reading (accessibility
    status + system screen), Watched apps, Overlay controls (permission
    flow), Voice and speed, Appearance, Data (clear history with
    confirmation dialog); onboarding rewritten to five accessibility-model
    pages (§5.8) with per-page permission buttons; `dialog_speed.xml`
    range labels now use `speed_min_label`/`speed_max_label` (the corrupted
    hardcoded "×" literals are gone); all new UI written against string
    resources from the start (§5.9; `values-ru` is the localize task).
  - Build: `build_apk.bat` assembleDebug **BUILD SUCCESSFUL** (two fixes
    during the work: `accessibilityFlags="default"` rejected by aapt —
    attribute dropped; wrong `android.service.accessibility` import —
    corrected to `android.accessibilityservice`).
  - JVM unit tests (§2.6): none added — the project has no JVM test
    infrastructure and adding a test dependency was not approved; all new
    logic worth testing lives in the C++ core (covered by the 395-check
    native suite), the Kotlin additions are thin Android-framework glue.
  - **Manual checklist for device testing** (§2.6, UI/service changes):
    1. fresh install → onboarding shows 5 pages; page 2/3 buttons open the
       system accessibility / overlay screens; Skip lands on the hub;
    2. Settings → Reading shows "NOT enabled" until the service is enabled
       in system settings, then "enabled" (green);
    3. overlay bubble visible over a watched chat app; "Read chat" enabled
       there, disabled + hint over a non-watched app or when the
       accessibility service is off;
    4. tap "Read chat" → oldest visible message read first, sentence by
       sentence; group chats read message-by-message as displayed;
    5. new message arriving while reading → picked up automatically while
       the user stays in the chat;
    6. leaving the chat app → playback stops; notification controls still
       work (prev/next sentence, pause/resume, stop);
    7. session list fills with messages read aloud (newest first, ≤50);
       tapping one replays from it; × clears the session list and closes
       the overlay until re-enabled in Settings;
    8. hub history lists captured messages (newest first); tap → replays
       from that message; no unread badges anywhere;
    9. Settings: watched-app toggles persist; overlay switch without the
       permission opens the system screen; clear history asks for
       confirmation and wipes the DB;
    10. theme cycle (toolbar) and Settings radio agree; speed/voice apply
        immediately; no INTERNET permission in the installed manifest.
- Task t3 (coder — C++ core side of the migration, spec §4.1/§5.1/§7/§8.3):
  - New `chat_screen_parser` module (headers `include/echoread/`, sources
    `src/`): `parse_chat_screen()` turns captured chat cells (sender / text /
    timestamp label) into ordered `Message`s, oldest visible first, ready for
    the player queue. Drops empty/whitespace-only cells (separators, empty
    bubbles), normalizes text (CRLF/CR -> LF, space/tab runs collapsed,
    indentation and surrounding whitespace trimmed, newlines preserved), and
    collapses consecutive duplicate captures from overlapping screen grabs.
    Android-free and desktop-testable.
  - Retired unread-based logic (spec §7 no-unread concept, §8.2): removed
    `MessageQueue::unread_count / unread_ids / mark_read_from`,
    `PlayerController::read_from_first_unread / unread_count`, the
    `unreadCount` field of the player state JSON, and the JNI exports
    `nativeReadFromFirstUnread` / `nativeUnreadCount`. Kept the local-history
    read-marking of §5.3 (a message is marked read when fully read aloud) —
    `MessageQueue::mark_read`, the player's read log and `mark_read_now` all
    stay.
  - JNI boundary in sync: new `nativeParseChatScreen` (parallel sender/text/
    timestamp-label string arrays in, JSON message list out); jni_bridge.cpp
    compile-checked standalone against the JDK 17 headers. CMakeLists and the
    `run_tests.bat` cl list gained `src/chat_screen_parser.cpp`.
  - Native suite (§2.6): four new parser test functions (ordering/fields,
    non-message dropping, text normalization, dedupe) plus a
    screen -> queue -> playback flow test; all unread-dependent tests rewritten
    around the new model. 395 checks, all passing.
  - `run_tests.bat full` mode: added the endpoint-security treatment from
    `f054f1f` (`JAVA_TOOL_OPTIONS=-Duser.home=<tree>\.android-home` plus
    in-tree debug-keystore seeding) so the tester's gradle gates run in fresh
    worktrees. `run_lint.bat` still needs the same one-liner.
  - Handoff note for the Kotlin migration task: `NativeBridge.kt` still
    declares `nativeReadFromFirstUnread` / `nativeUnreadCount` (the JNI
    exports are gone), `ReadAloudService` still calls the former (lines
    205/209), and `state_json` no longer carries `unreadCount` — these must
    be removed or rewired when the Kotlin side migrates.

- Task t9 (version control): applied the endpoint-security keystore fix to
  `run_lint.bat` - same block as `build_apk.bat` (f054f1f), byte-identical
  (commit `4c1001b`): `JAVA_TOOL_OPTIONS=-Duser.home=%~dp0.android-home` +
  in-tree debug-keystore seeding, so the lint gate (`:app:lintDebug` +
  `:app:assembleDebug`) works in fresh worktrees under the java.exe write
  restriction. Verified in a clean detached worktree at `4c1001b`:
  `run_lint.bat` FINAL_EXIT=0, BUILD SUCCESSFUL (1m55s, 56 tasks), lint
  report written, app-debug.apk produced, keystore + lock created in-tree
  (.android-home). This resolves the t3 log note that `run_lint.bat` still
  needed the one-liner; with the coder's `run_tests.bat` treatment (b7cb7b2)
  all gradle-gate scripts are now covered.

### 2026-12-26

- Task t5 (localization + README; captain takeover after the coder member hit
  three 300 s pi-ai stream-idle timeouts) — completed:
  - String audit: no hardcoded user-facing strings remain in any layout or menu
    (every android:text/hint resolves to @string/); values-ru/strings.xml has
    88/88 key parity with base values/strings.xml (no missing, no extra).
  - dialog_speed.xml: the two corrupted hardcoded speed labels replaced with
    @string/speed_min_label / @string/speed_max_label (default value with
    @string/speed_default_value).
  - README.md rewritten for the accessibility-based model (spec §8.9): overlay
    "Read chat" + session recent-messages list, watched apps, accessibility
    permission flow, EN+RU localization; permissions table drops the WAKE_LOCK
    row (never declared) and INTERNET (removed); native test count updated to
    395; project layout and build commands refreshed.
  - Build gate: build_apk.bat assembleDebug BUILD SUCCESSFUL (GRADLE_EXIT=0).
  - The values-ru translation and dialog_speed fix were already on disk from the
    earlier t5 attempts; this task finished the audit, README, build, and
    commits.

- Task t8 (tester — spec §2.4 quality gates on the migrated worktree):
  **ALL GATES PASSED.** Per-gate results:
  - **Gate 1 — `run_tests.bat full`** (in this worktree, HEAD `6e9cc0f`):
    native desktop suite **395/395 passed** (`[NATIVE] PASS`); gradle
    `:app:lintDebug :app:assembleDebug` **BUILD SUCCESSFUL** (`[GRADLE]
    PASS`, 1m35s); runner exit 0, "ALL SELECTED GATES PASSED".
  - **Gate 2 — lint baseline:** baseline report (main tree, 2026-12-22,
    pre-migration code): **0 errors / 32 warnings**; migrated report:
    **0 errors / 32 warnings** → no new lint errors (gate met). Warning
    composition shifted: HardcodedText 5→0 (the §8.8 string extraction
    removed all hardcoded UI text); UnusedResources 1→6 and VectorRaster
    5→6 (warning-level only: post-migration legacy drawables now unused —
    `bg_circle`, `ic_inbox`, `ic_light_mode`, `ic_open_in_new`,
    `illus_theme`, color `ic_launcher_background`; the new `illus_overlay`
    is 320×240 like the other illustrations). Optional cleanup candidates
    for a later pass, not gate failures.
  - **Gate 3 — README (§8.9):** matches behavior — accessibility-based
    reading, overlay "Read chat" + session recent list, watched apps,
    EN+RU, first-launch flow; permissions table drops WAKE_LOCK and
    INTERNET rows exactly as §8.9 requires; test count 395 correct;
    project layout matches the tree.
  - **Gate 4 — §8 checklist verified in code** (grep/inspect):
    1. no `ChatNotificationListener` / notification-listener registration /
       notification-access flows anywhere in `app/src`;
    2. no unread-based flows — `unread` appears only in comments stating
       the spec has no unread concept; `nativeReadFromFirstUnread` /
       `nativeUnreadCount` / `unreadCount` fully gone (Kotlin + JNI + C++);
    3. `ChatAccessibilityService` registered with
       `BIND_ACCESSIBILITY_SERVICE` + accessibility config, gated on
       watched apps in code (`Prefs.isWatched`), read-on-trigger only;
    4. overlay: full transport (`ibPrevMessage/ibPrevSentence/ibPlayPause/
       ibNextSentence/ibNextMessage/ibStop/btnSpeed`) + `btnReadChat` +
       session recent-messages list (`recentMessages`, cap 50, cleared on
       close) in `overlay_player.xml` / `OverlayService`;
    5. Settings: accessibility status + `ACTION_ACCESSIBILITY_SETTINGS`
       flow, watched-app gating, overlay permission flow;
    6. onboarding rewritten — exactly 5 illustrated pages
       (`OnboardingActivity.pages`), permission buttons on pages 2–3;
    7. no `INTERNET` permission (nor WAKE_LOCK) in the manifest;
    8. `values-ru/strings.xml` 88/88 key parity with base (no missing, no
       extra); no hardcoded UI strings in layouts/menus;
    9. manifest permissions are exactly the spec §6 set:
       POST_NOTIFICATIONS, FOREGROUND_SERVICE (+ `mediaPlayback` type),
       SYSTEM_ALERT_WINDOW; accessibility service is special access.
  - **Gate 5 — §4.1 invariants:** C++ core (`include/echoread/`, `src/`)
    has zero Android includes; the only `<jni.h>` user is `jni_bridge.cpp`
    (the JNI boundary); all 20 `NativeBridge` declarations have matching
    `Java_com_echoread_app_NativeBridge_*` exports (in sync);
    `app/build.gradle` dependencies are identical to the pre-migration
    baseline — no new dependencies.
  - Manual device testing remains: the t4 10-point checklist (on-device
    accessibility screen reading is best-effort per README "Notes & limits"
    and needs real-device validation — flagged as a manual item, not an
    automated-gate failure).

- Task t7 (version control - agents.md workflow step 5, finalize):
  - Gate re-run in this worktree (HEAD `5fd65e3`): `run_tests.bat full` -
    native suite 395/395 PASS (`[NATIVE] PASS`); gradle `:app:lintDebug` +
    `:app:assembleDebug` BUILD SUCCESSFUL (`[GRADLE] PASS`); runner exit 0,
    "ALL SELECTED GATES PASSED". Safe to merge.
  - progress.md reconciliation (step 2): the main tree held an untracked
    intermediate copy of this file; its 5 differing lines are a superseded
    snapshot ("items 1-7 done", "RU pending", "awaiting README rewrite") -
    no unique log content. The committed worktree version is canonical;
    nothing lost.
  - Pre-merge verification in the main tree: its 9 modified files are
    byte-identical to `527c3ce` (the imported pre-workflow state - preserved
    in branch history) and were discarded; untracked spec.md, agents.md and
    item_overlay_message.xml verified byte-identical to the branch versions
    and removed so the merge writes the tracked versions. `.android-user/`
    and `.avd/` (local emulator state) left untouched.
  - Next: merge `dsh-17825d2a-0c72` into `main` (--no-ff) and push to
    origin; results recorded in the follow-up entry below.

- Task t7 (finalize, results): merged and pushed.
  - Merge commit `dff579c` on `main` (--no-ff of `dsh-17825d2a-0c72` @
    `d5675be`): 48 files, +3111/-1091 - full migration on main.
  - Push succeeded: `main` -> origin (https://github.com/lushingeorgy/EchoRead.git),
    `d091262..dff579c main -> main` (origin/main was at `d091262`; no
    divergence - local main was 18 commits ahead).
  - DSH session worktree kept (cleanup happens after the session ends);
    main tree now carries the canonical tracked docs (spec.md, agents.md,
    progress.md) and the migrated code.