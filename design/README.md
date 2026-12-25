# EchoRead design

Design deliverables for the spec v1.0.0 target model (accessibility-based reading).
Sources: [spec.md](../spec.md) (binding contract) and [agents.md](../agents.md) (workflow).
Every user-facing string is listed in [copy.md](copy.md) with English and Russian text
and resource keys.

## Files

| File | Covers | Spec |
|---|---|---|
| [overlay-panel.md](overlay-panel.md) | Floating bubble + expanded panel | §5.2 |
| [main-hub.md](main-hub.md) | MainActivity hub, history with replay | §9.1, §5.6 |
| [settings.md](settings.md) | Settings screen | §5.4–§5.7, §6, §8.5 |
| [onboarding.md](onboarding.md) | Five-page first-run guide | §5.8 |
| [copy.md](copy.md) | All strings, EN + RU, resource keys | §5.9 |

## Visual direction

Keep the existing teal Material 3 palette. Light theme primary `#00696D`, dark theme
primary `#4DDAE0` (values/themes.xml, values/colors.xml, values-night/colors.xml).
No new hues. Status colors: `status_ok` green and `status_warn` amber, used for the
overlay bubble dot and permission status lines.

Type scale, matching the existing layouts:

- Panel and card headers: 14sp bold
- Body text and controls: 13sp
- Section labels, chips, list items: 11sp bold, or 12sp for list rows
- Settings section headers: 13sp bold, colorPrimary
- Speed dialog value: 30sp bold

Spacing and shape:

- Overlay panel: 300dp wide, 14dp padding, corner radius from `bg_overlay_panel`
- Bubble: 56dp circle, `bg_overlay_bubble`
- Icon buttons: 36–48dp; every touch target at least 40dp
- Settings rows: 16dp side padding, 12dp between rows

Dark mode: values-night/colors.xml already overrides the `md_*` and `overlay_*`
palettes. The 3-way theme setting (system / light / dark) drives
`AppCompatDelegate.setDefaultNightMode`. Default follows the system (§5.7).

Accessibility:

- Every icon-only control has a contentDescription; the keys are in copy.md
- Text contrast passes 4.5:1 in both themes: `overlay_on_surface` on
  `overlay_surface`, `md_on_surface` on `md_surface`
- State is never shown by color alone: the bubble dot changes together with the
  icon tint and the panel text

## Interaction notes

- **Bubble drag.** The 56dp bubble is draggable anywhere on screen. The position
  persists across restarts (Prefs) and is clamped to the screen bounds.
- **Tap to expand.** Tapping the bubble swaps it for the 300dp panel, anchored at
  the bubble position and clamped to the screen. The chevron collapses back to the
  bubble.
- **Close.** The × button removes the overlay until the user turns it back on in
  Settings under Overlay controls (§5.2).
- **Long-press.** Long-press on the bubble (500ms) opens SettingsActivity.
- **Hidden inside EchoRead.** The bubble and panel hide while an EchoRead activity
  is foreground and reappear when the user returns to another app.
- **Read on trigger only.** Nothing is read until the user taps Read chat. Opening
  a chat never starts playback (§5.1).
- **Read chat gating.** The Read chat button is enabled only when the foreground app
  is a watched app with a detectable chat. Otherwise it is disabled and shows the
  hint string `overlay_read_chat_hint`.
- **Bubble states.** Three dot states: idle gray (`dot_inactive`), reading teal
  (`dot_active`), paused amber (`status_warn`). The panel header text mirrors the
  state: `overlay_idle`, `overlay_reading`, `overlay_paused`.
- **Session list.** The recent-messages list holds messages read aloud during the
  current overlay session. Newest first, capped at 50 entries, cleared when the
  overlay is closed. Tapping an entry replays from that message.
- **Leaving the chat stops reading.** When the user leaves the chat app, or the chat
  disappears from screen, the reader stops (§5.1). Playback controls stay available
  from the notification (invariant 4).
- **History replay.** Tapping a message in the MainActivity history starts playback
  from that message onward (§5.6).