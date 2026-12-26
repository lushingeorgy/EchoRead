# Onboarding (spec §5.8)

Five illustrated pages for the accessibility-based model. Same shell as
activity_onboarding.xml: app title on top, ViewPager2 in the middle, page dots,
Skip / Next row at the bottom. Last page button reads "Get started".

## Pages and illustrations

| # | Page | Illustration | Change |
|---|---|---|---|
| 1 | Welcome | `illus_welcome` | reuse |
| 2 | Accessibility permission | `illus_permission` | refresh: swap the bell for a chat bubble |
| 3 | Overlay permission | `illus_overlay` (new) | draw fresh in the same style |
| 4 | Watched apps | `illus_apps` | reuse |
| 5 | Controls and themes | `illus_controls` | reuse |

`illus_theme` stays in the repo unused; page 5 covers themes in copy.

Page text: keys `onboard1_title` … `onboard5_desc`, rewritten in copy.md. The
legacy notification-access copy is gone (§8.6).

## Buttons

- Pages 1, 4, 5: Skip / Next only, as today.
- Page 2: an extra outlined button `open_accessibility` above the row. It opens
  the system accessibility screen. Optional: the user can skip and enable later
  in Settings.
- Page 3: an extra outlined button `open_overlay_permission`. Same pattern.

## illus_permission refresh

Keep the halo (`#1F00696D`, circle center 160,120 r100) and the shield
(`#00696D`) paths. Replace the bell and clapper paths with a white chat bubble:
rounded rect x 118–202, y 80–140, corner radius 12, fill `#FFFFFF`, plus a small
tail triangle under it. Inside the bubble, three short lines stroked `#00696D`,
stroke width 5, round caps. Keep the check badge (`#26A69A` circle at 226,186 r26
with the white check).

## illus_overlay (new)

Vector 320×240, viewport 320×240, same style as the existing illus files:

1. Halo: circle center (160,120) r100, fill `#1F00696D`.
2. Chat window: rounded rect (48,56)–(272,184), corner radius 16, fill
   `#CFE8E7`.
3. Chat lines: three rounded bars, fill `#9FC9C8`, corner radius 6:
   (72,88) w176 h12, (72,116) w144 h12, (72,144) w120 h12.
4. Bubble: circle center (236,180) r30, fill `#00696D`, white stroke width 4.
5. Play glyph: white triangle, points (228,168) (252,180) (228,192).

The picture reads as a floating bubble over a chat window, which is what page 3
explains.