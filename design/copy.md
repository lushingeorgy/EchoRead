# Copy list (spec §5.9)

Every user-facing string with English and Russian text and proposed resource
keys, ready for string extraction.

Rules:
- `values/strings.xml` stays English, the base and fallback language (§5.9).
- Create `values-ru/strings.xml` with the Russian column. No in-app language
  switcher (§5.9).
- Keys marked *rewrite* keep their name; only the text changes.
- Keys marked *new* must be added.
- Keys marked *remove* must be deleted, with both the English and any Russian
  entry.
- Icon buttons use the content-description keys listed here.

## App and service

| Key | Status | EN | RU |
|---|---|---|---|
| app_name | keep | EchoRead | EchoRead |
| channel_playback | keep | Playback | Воспроизведение |
| channel_playback_desc | keep | Ongoing playback status and controls | Статус и управление воспроизведением |
| notif_reading | keep | Reading messages aloud | Чтение сообщений вслух |
| notif_paused | new | Paused | Пауза |
| notif_sentence_of | keep | Sentence %1$d of %2$d | Предложение %1$d из %2$d |
| tts_unavailable | keep | Text-to-speech is unavailable. Install or enable a voice engine in system settings. | Текст в речь недоступен. Установите или включите голосовой движок в настройках системы. |
| message_unavailable | keep | Message no longer available | Сообщение больше недоступно |

## Transport actions (overlay, player card, notification)

| Key | Status | EN | RU |
|---|---|---|---|
| action_play | keep | Play | Воспроизвести |
| action_pause | keep | Pause | Пауза |
| action_resume | keep | Resume | Продолжить |
| action_stop | keep | Stop | Остановить |
| action_prev_sentence | keep | Previous sentence | Предыдущее предложение |
| action_next_sentence | keep | Next sentence | Следующее предложение |
| action_prev_message | keep | Previous message | Предыдущее сообщение |
| action_next_message | keep | Next message | Следующее сообщение |
| action_read_from_here | rewrite | Read from this message | Читать с этого сообщения |

Legacy `action_read_this` and `action_mark_read` are removed.

## Speed and voice

| Key | Status | EN | RU |
|---|---|---|---|
| speed_title | keep | Reading speed | Скорость чтения |
| speed_format | keep | %.1f× | %.1f× |
| speed_min_label | new | 0.5× | 0.5× |
| speed_max_label | new | 2.0× | 2.0× |
| action_apply | keep | Apply | Применить |
| settings_voice | keep | Voice | Голос |
| voice_default | keep | Default voice | Голос по умолчанию |
| voice_none | rewrite | No TTS voices found. Install a voice engine in system settings. | Голоса не найдены. Установите голосовой движок в настройках системы. |

## Main hub

| Key | Status | EN | RU |
|---|---|---|---|
| menu_settings | keep | Settings | Настройки |
| menu_theme | keep | Theme | Тема |
| player_idle | keep | Nothing playing | Ничего не воспроизводится |
| player_progress | keep | Sentence %1$d of %2$d  ·  Message %3$d of %4$d | Предложение %1$d из %2$d  ·  Сообщение %3$d из %4$d |
| empty_hint | rewrite | No messages yet.\nOpen a chat in a watched app and tap Read chat on the floating panel. | Сообщений пока нет.\nОткройте чат в отслеживаемом приложении и нажмите «Прочитать чат» на плавающей панели. |
| message_sender_line | keep | %1$s · %2$s | %1$s · %2$s |
| theme_toast_system | new | Theme: follow system | Тема: как в системе |
| theme_toast_light | new | Theme: light | Тема: светлая |
| theme_toast_dark | new | Theme: dark | Тема: тёмная |

## Overlay

| Key | Status | EN | RU |
|---|---|---|---|
| overlay_bubble_desc | keep | EchoRead playback controls | Управление воспроизведением EchoRead |
| overlay_close | rewrite | Close overlay | Закрыть панель |
| overlay_closed | rewrite | Overlay closed. Turn it back on in Settings under Overlay controls. | Панель закрыта. Включите её снова в настройках, в разделе «Плавающая панель». |
| overlay_collapse | keep | Collapse controls | Свернуть панель |
| overlay_expand | keep | Expand controls | Развернуть панель |
| overlay_idle | keep | Nothing playing | Ничего не воспроизводится |
| overlay_reading | keep | Reading… | Чтение… |
| overlay_paused | new | Paused | Пауза |
| overlay_read_chat | new | Read chat | Прочитать чат |
| overlay_read_chat_hint | new | Open a chat in a watched app to read it | Откройте чат в отслеживаемом приложении, чтобы прочитать его |
| overlay_recent | rewrite | Session history | История сессии |
| overlay_no_messages | rewrite | No messages read yet this session | В этой сессии пока нет прочитанных сообщений |
| overlay_speed_default | keep | 1.0× | 1.0× |

Legacy `overlay_read_unread`, `overlay_read_unread_with_count`,
`overlay_open_app`, `overlay_playback_start_failed`, `overlay_read_from_format`,
and the `overlay_unread` plurals are removed.

## Settings

| Key | Status | EN | RU |
|---|---|---|---|
| section_reading | new | Reading | Чтение |
| acc_status_on | new | Accessibility service: enabled | Сервис специальных возможностей: включён |
| acc_status_off | new | Accessibility service: NOT enabled. Tap the button below to open system settings. | Сервис специальных возможностей: не включён. Нажмите кнопку ниже, чтобы открыть настройки системы. |
| acc_desc | new | The accessibility service lets EchoRead read the chat shown on screen. It only reads apps you watch, and only when you tap Read chat. | Сервис специальных возможностей позволяет EchoRead читать чат, открытый на экране. Он читает только отслеживаемые приложения и только когда вы нажимаете «Прочитать чат». |
| open_accessibility | new | Open accessibility settings | Открыть специальные возможности |
| section_apps | keep | Watched apps | Отслеживаемые приложения |
| settings_apps_desc | rewrite | Tick the apps EchoRead should read | Отметьте приложения, которые EchoRead читает |
| apps_group_recommended | keep | Recommended | Рекомендуемые |
| apps_group_other | keep | Other installed apps | Другие установленные приложения |
| app_not_installed_format | keep | %1$s · not installed | %1$s · не установлено |
| section_overlay | rewrite | Overlay controls | Плавающая панель |
| settings_overlay_desc | rewrite | Floating playback bubble inside other apps | Плавающая панель управления поверх других приложений |
| overlay_perm_enabled | keep | Display over other apps: allowed | Поверх других приложений: разрешено |
| overlay_perm_disabled | rewrite | Display over other apps: NOT allowed. Tap the button to grant it. | Поверх других приложений: не разрешено. Нажмите кнопку, чтобы дать разрешение. |
| open_overlay_permission | keep | Allow display over other apps | Разрешить показ поверх других приложений |
| section_playback | rewrite | Voice and speed | Голос и скорость |
| settings_speed | keep | Reading speed | Скорость чтения |
| section_appearance | keep | Appearance | Оформление |
| theme_system | keep | Follow system | Как в системе |
| theme_light | keep | Light | Светлая |
| theme_dark | keep | Dark | Тёмная |
| section_data | keep | Data | Данные |
| clear_history | keep | Clear message history | Очистить историю сообщений |
| clear_history_title | new | Clear message history? | Очистить историю сообщений? |
| clear_history_body | new | EchoRead will delete all stored messages. This cannot be undone. | EchoRead удалит все сохранённые сообщения. Это действие нельзя отменить. |
| clear_history_done | new | History cleared | История очищена |

Legacy `section_sources`, `listener_enabled`, `listener_disabled`,
`open_notification_access`, `settings_autoplay`, and `settings_autoplay_desc`
are removed.

## Onboarding

| Key | Status | EN | RU |
|---|---|---|---|
| onboard1_title | keep | Your chats, read aloud | Ваши чаты вслух |
| onboard1_desc | rewrite | EchoRead reads the chat on your screen out loud with an on-device voice. It never sends or changes messages and never reads notifications. Nothing leaves your phone. | EchoRead читает вслух чат, открытый на экране, голосами устройства. Приложение не отправляет и не изменяет сообщения и не читает уведомления. Ничего не покидает телефон. |
| onboard2_title | rewrite | Allow special access | Специальные возможности |
| onboard2_desc | rewrite | EchoRead uses the accessibility service to read the conversation shown in your chat app. It only reads watched apps, and only when you tap Read chat. You can turn it off any time in system settings. | EchoRead использует сервис специальных возможностей, чтобы читать переписку, открытую в приложении чата. Он читает только отслеживаемые приложения и только когда вы нажимаете «Прочитать чат». Отключить его можно в любой момент в настройках системы. |
| onboard3_title | rewrite | Floating controls | Плавающая панель |
| onboard3_desc | rewrite | A small bubble sits over your chat apps. Tap it to read the chat, pause, skip, and change speed. You can turn it off any time in Settings. | Небольшой значок появляется поверх приложений чатов. Нажмите его, чтобы читать чат, ставить на паузу, перематывать и менять скорость. Отключить его можно в любой момент в настройках. |
| onboard4_title | keep | Choose your chat apps | Выберите приложения чатов |
| onboard4_desc | rewrite | EchoRead only reads apps you allow. WhatsApp, Telegram, Signal, IMO and other major messengers are on by default. Recommended apps are pinned at the top; everything else is ignored. | EchoRead читает только те приложения, которые вы разрешите. WhatsApp, Telegram, Signal, IMO и другие крупные мессенджеры включены по умолчанию. Рекомендуемые приложения закреплены сверху, остальные игнорируются. |
| onboard5_title | keep | Full playback control | Полное управление воспроизведением |
| onboard5_desc | rewrite | Pause, skip a sentence or a whole message, change voice and speed, switch between light and dark themes. Playback keeps running from the notification. | Ставьте на паузу, перематывайте предложение или сообщение, меняйте голос и скорость, переключайтесь между светлой и тёмной темами. Воспроизведение продолжается из уведомления. |
| grant_accessibility | new | Open accessibility settings | Открыть специальные возможности |
| onboard_next | keep | Next | Далее |
| onboard_finish | keep | Get started | Начать |
| onboard_skip | keep | Skip | Пропустить |

Legacy `grant_access` ("Grant notification access") is removed. `grant_accessibility`
duplicates `open_accessibility` on purpose: onboarding and Settings keep separate
keys so either can change without the other.

## Removed keys, full list

read_first_unread, read_first_unread_with_count, no_unread_messages,
action_read_this, action_mark_read, settings_autoplay, settings_autoplay_desc,
notif_listening, unread_count (plurals), overlay_unread (plurals),
overlay_read_unread, overlay_read_unread_with_count, overlay_open_app,
overlay_playback_start_failed, overlay_read_from_format, section_sources,
listener_enabled, listener_disabled, open_notification_access, grant_access.