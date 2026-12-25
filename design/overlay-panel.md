# Overlay panel (spec §5.2)

One TYPE_APPLICATION_OVERLAY window with two surfaces, matching the existing
overlay_player.xml structure. Only one surface is visible at a time.

1. **Bubble** (collapsed): 56dp circle.
2. **Panel** (expanded): 300dp-wide card.

## Bubble

- 56dp, `bg_overlay_bubble`, icon `ic_notification` 26dp centered, tinted
  `overlay_on_surface`.
- State dot 10dp, top-end, `bg_dot`: idle `dot_inactive`, reading `dot_active`,
  paused `status_warn`.
- Drag: move with the finger, position persists in Prefs, clamped to screen.
- Tap: expand the panel.
- Long-press (500ms): open SettingsActivity.

## Panel

Vertical LinearLayout, 300dp wide, `bg_overlay_panel`, 14dp padding. Top to bottom:

1. **Header row.** App icon 18dp, then "EchoRead" 14sp bold
   (`overlay_on_surface`), then × (36dp, `ic_close`, description `overlay_close`)
   and the collapse chevron (36dp, `ic_chevron_down`, description
   `overlay_collapse`).
2. **Now-playing block.**
   - `tvOverlaySender`: 13sp bold, single line, ellipsized. Shows the state word
     when idle (`overlay_idle`), otherwise the sender or app name.
   - `tvOverlayText`: 13sp, max 2 lines, alpha 0.85. Current sentence or message
     preview.
   - `tvOverlayProgress`: 11sp `overlay_on_surface_variant`. Shows
     `notif_sentence_of` ("Sentence X of Y") while reading.
3. **Read chat button.** Full width, 8dp vertical padding,
   `bg_overlay_chip_primary`, text `overlay_read_chat` 12sp bold, color
   `md_on_primary`. This is the primary trigger (§5.1). Disabled with hint
   `overlay_read_chat_hint` when the foreground app is not a watched chat. Tapping
   it while already reading restarts from the oldest visible message.
4. **Session history.**
   - Header "Session history", 11sp bold `overlay_on_surface_variant`
     (`overlay_recent`).
   - List container: fixed 160dp height with a ScrollView, entries added in code.
   - Entry: single line 12sp, ellipsized, 8dp padding, ripple background. Shows a
     "sender · text" preview. Tapping replays from that message; content
     description `action_read_from_here`.
   - Empty state: `overlay_no_messages`, 12sp `overlay_on_surface_variant`.
5. **Transport row.** Five buttons, heights 40/40/48/40/40dp, weighted:
   previous message (`ic_skip_previous`, `action_prev_message`), previous sentence
   (`ic_chevron_left`, `action_prev_sentence`), play/pause (`ic_play`/`ic_pause`,
   tinted `colorPrimary`, `action_play`/`action_pause`), next sentence
   (`ic_chevron_right`, `action_next_sentence`), next message (`ic_skip_next`,
   `action_next_message`).
6. **Secondary row.** Stop (40dp, `ic_stop`, `action_stop`) plus the speed chip
   (`bg_overlay_chip`, 12sp bold, opens the speed dialog, range 0.5×–2.0× per
   §5.5), then a trailing spacer.

Removed from the legacy panel: the "Read unread" button (replaced by Read chat),
the "Open EchoRead" button (Settings is reachable by long-press), and the
captured-messages list (replaced by the session list).

## States

| State | Bubble dot | Panel status line | Read chat | Transport |
|---|---|---|---|---|
| Collapsed / idle | gray | (panel hidden) | enabled if a watched chat is foreground, else hint | disabled |
| Expanded / idle | gray | `overlay_idle` "Nothing playing" | enabled if a watched chat is foreground, else hint | disabled except speed chip |
| Reading | teal | `overlay_reading` "Reading…" + progress | enabled, restarts from oldest visible | play/pause shows pause; skips and stop active |
| Paused | amber | `overlay_paused` "Paused" | enabled, restarts from oldest visible | play/pause shows play; skips and stop active |

## Colors and typography

All colors come from the existing `overlay_*` palette (values/colors.xml light,
values-night/colors.xml dark). Typography follows the type scale in README.md.
No new colors, no new fonts, no new drawables except the speed dialog string fix
noted in settings.md.