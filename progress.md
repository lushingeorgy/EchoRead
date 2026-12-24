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
- User instruction (2026-12-24): execute the §8 migration per spec v1.0.0.
  This counts as the **final confirmation of the spec** — v1.0.0 is now
  binding; the "awaiting final user confirmation" status is resolved.