# EchoRead — Progress

Running log of project progress. **Consulted at the start of every work
session; updated after meaningful progress.** The binding contract is
[spec.md](spec.md); this file records where the work stands against it.

## Status snapshot

- **Spec:** v1.0.0 — confirmed by the user 2026-12-24; binding contract.
- **Code:** legacy notification-based build (commit `ba6891e`, v1.0) — not yet
  migrated to the spec's target model.
- **Migration:** not started.
- **Tests:** automated native suite for the C++ core in place (366 checks,
  all passing); `run_tests.bat` runs the §2.4 quality gates.

## Migration checklist (spec §8)

| # | Item | Status |
|---|---|---|
| 1 | Remove `ChatNotificationListener` + notification-access flows | pending |
| 2 | Remove "Read from first unread" / unread-based flows | pending |
| 3 | Add AccessibilityService chat reader (C++ parsing + native tests) | pending |
| 4 | Rebuild overlay: transport + "Read chat" + session recent list | pending |
| 5 | Update Settings (watched apps gate reader; accessibility flow) | pending |
| 6 | Rewrite onboarding for accessibility-based model | pending |
| 7 | Remove `INTERNET` permission | pending |
| 8 | String extraction + Russian localization (`values-ru`) | pending |
| 9 | Update README to match new model (incl. WAKE_LOCK row) | pending |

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

### 2026-12-25

- Design step (agents.md workflow 2) done in this worktree: deliverables
  under `design/` — overlay panel, main hub, settings, onboarding (five
  pages), full EN/RU copy list with resource keys, visual direction and
  interaction notes.
- Design decisions: "Read chat" replaces "Read unread"; session-scoped
  recent list; accessibility permission block replaces notification access;
  auto-play removed (read-on-trigger only); 3-way theme setting plus toolbar
  cycle; new `illus_overlay` vector; `illus_permission` refreshed (bell
  becomes a chat bubble).
- Flagged for user veto: watched-app defaults read as WhatsApp, Telegram,
  Signal, IMO, SMS (§5.4 "other major messengers" interpreted as those five).
- User instruction (2026-12-24): execute the §8 migration per spec v1.0.0.
  This counts as the **final confirmation of the spec** — v1.0.0 is now
  binding; the "awaiting final user confirmation" status is resolved.
### 2026-12-25

- Task t1 (version control, agents.md workflow step 1): prepared the task
  worktree .agents/worktrees/dsh-17825d2a-0c72 (branch dsh-17825d2a-0c72)
  and verified the baseline:
  - Imported the main tree's uncommitted pre-workflow state (overlay
    recent-messages list, self-healing overlay watchdog, watched-apps
    robustness, messenger package-visibility queries, workspace-local gradle
    env in the build scripts) as commit 527c3ce.
  - Committed the binding contract docs (spec.md v1.0.0, agents.md,
    progress.md) as commit 9b6efff; the 2026-12-24 user instruction to
    execute the §8 migration is recorded there as the final spec
    confirmation.
  - Build environment: local.properties (sdk.dir -> 	ools/android-sdk);
    junctions 	ools/ -> main-tree tools (JDK 17, Android SDK) and
    .gradle-home/ -> main-tree gradle cache (warm; no re-downloads).
  - Baseline gates, verified in a clean detached worktree at 054f1f (so
    the in-progress t2/t3 edits in the shared worktree stay untouched):
    native suite 366/366 passed; uild_apk.bat assembleDebug succeeded
    (app-debug.apk produced).
- Fixed an environment blocker for fresh builds (commit 054f1f): endpoint
  security blocks java.exe writes outside the project tree, so
  :app:validateSigningDebug failed on ~/.android/debug.keystore.lock
  (the main tree's earlier successful build reused cached signing results).
  uild_apk.bat now sets JAVA_TOOL_OPTIONS=-Duser.home=<tree>\.android-home
  so AGP's debug keystore lands inside the workspace, seeded from the
  canonical keystore. un_lint.bat and un_tests.bat full still need the
  same treatment before their gradle gates run.
- Note: a stale main-tree copy of progress.md briefly overwrote the
  committed confirmation entry in the working tree; restored from git
  (commit 9b6efff). Worktree docs are canonical - do not re-copy them
  from the main tree.
