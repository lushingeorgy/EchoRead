# Settings (spec §5.4–§5.7, §6, §8.5)

One scrollable screen, sections with 13sp bold colorPrimary headers. Section
order below.

## 1. Reading (section_reading)

Replaces the legacy notification-access block (§8.5).

- Status line (`tvAccStatus`): `acc_status_on` when the EchoRead accessibility
  service is enabled, colored `status_ok`; `acc_status_off` when not, colored
  `status_warn`.
- Subtext (`acc_desc`): one sentence on what the service does and that EchoRead
  reads only watched apps, only on request.
- Outlined button (`open_accessibility`): opens the system accessibility screen
  (`ACTION_ACCESSIBILITY_SETTINGS`).

## 2. Watched apps (section_apps)

- Description (`settings_apps_desc`): "Tick the apps EchoRead should read".
- **Recommended group** (`apps_group_recommended` header): the §5.4 messengers,
  pinned: WhatsApp, Telegram, Signal, IMO, Snapchat, Skype, Threema, Discord,
  Viber, Line, SMS apps. Listed even when not installed; not-installed rows are
  disabled with the suffix `app_not_installed_format`.
- **Other installed apps** (`apps_group_other` header): every other installed app
  with a chat-like package or launcher activity, alphabetical.
- Row: app icon, app name, checkbox (`item_app_setting`); group headers use
  `item_app_header`.
- Defaults on: WhatsApp, Telegram, Signal, IMO, SMS (§5.4). Note: the spec says
  "SMS and other major messengers"; this design reads that as exactly those
  five, with the rest of the recommended list off by default. Flagged for user
  veto.
- The watched list gates the accessibility reader: only watched apps are read
  (§5.1).

## 3. Overlay controls (section_overlay)

- Switch (`swOverlay`): enables the floating bubble. Default on. Toggling it on
  without the display-over-other-apps permission opens the system permission
  screen instead.
- Status line (`tvOverlayStatus`): `overlay_perm_enabled` (`status_ok`) or
  `overlay_perm_disabled` (`status_warn`).
- Outlined button (`open_overlay_permission`), shown while the permission is
  missing: the one-time "display over other apps" request (§5.2, §6).

## 4. Voice and speed (section_playback)

- **Voice.** Spinner (`spinnerVoice`) of system TTS voices. First entry
  `voice_default` means the system default voice (§5.5). Hint line `voice_none`
  when no voices are installed. EchoRead never bundles audio (§5.5).
- **Speed.** SeekBar (`seekSpeed`), range 0.5–2.0, step 0.1 (§5.5). Value label
  `tvSpeedValue` uses `speed_format`. The speed dialog (`dialog_speed.xml`)
  shows the same range. Fix the two hardcoded range labels there: they are
  currently corrupted ("0.5Г—" and "2.0Г—"); replace with `speed_min_label` and
  `speed_max_label`.

## 5. Appearance (section_appearance)

- RadioGroup `rgTheme`: follow system / light / dark (`theme_system`,
  `theme_light`, `theme_dark`). Default: follow system (§5.7). Mirrors the
  MainActivity toolbar toggle.

## 6. Data (section_data)

- Outlined button `clear_history`: confirmation dialog (`clear_history_title`,
  `clear_history_body`), then wipes MessageStore and shows `clear_history_done`.
  History cap stays 1000 (invariant 3).

## Removed

- The auto-play switch and its setting: reading starts only on explicit action
  (§5.1).
- The notification-access status line and button (§8.5).
- The "Message sources" section header (`section_sources`).