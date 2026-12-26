# MainActivity hub (spec §9.1, §5.6)

MainActivity is the app hub: settings entry, voice/speed/theme controls, and the
read-only message history with tap-to-replay. No live capture list, no "read from
first unread".

## Layout

- **Toolbar.** Title "EchoRead". Two menu items: theme cycle
  (`ic_dark_mode`, description `menu_theme`) and settings (`ic_settings`,
  description `menu_settings`).
- **History list.** RecyclerView fills the space below the toolbar. Entries come
  from MessageStore (local SQLite, cap 1000, §5.6).
- **Empty state.** Centered text, key `empty_hint`, rewritten in copy.md.
- **Player card** at the bottom (keep the existing `playerBar` MaterialCardView):
  progress line (`tvProgress`), speed text button (opens the speed dialog), voice
  text button (opens the voice picker), transport row: previous message, previous
  sentence, play/pause, next sentence, next message. Same icons, descriptions,
  and tinting as the current layout.

## History item

- Line 1: sender · time (`message_sender_line`), 13sp bold.
- Line 2: message text, 13sp, max 3 lines, ellipsized.
- Row action: trailing replay icon button (`ic_play` 24dp, description
  `action_read_from_here`). Tapping anywhere on the row replays too.
- Replay starts playback from that message onward (§5.6). The player card shows
  progress while it plays.
- No read/unread badge: the spec has no unread concept (§7). Read state lives
  only in local storage and is not shown.

## Removed

- The "Read from first unread" tonal button and its unread count.
- Per-item "Mark as read" and "Read this message" actions.
- Any live capture list: the history is a read-only record of stored messages.

## Theme toolbar toggle

- Tapping the theme menu item cycles system → light → dark, updates the stored
  setting, and shows a toast naming the mode (`theme_toast_system`,
  `theme_toast_light`, `theme_toast_dark`).
- The same setting is a radio group in Settings (§5.7). Default: follow system.