# Shaped ambient scenes: design

Approved in chat on 2026-12-23.

**Intent.** The 12 live backgrounds are all soft light (orbs, ribbons, rings). Bring the cute, shaped look of the promo video into the app and grow the list from 12 to 20.

**New backgrounds**

| Id | Title | Look |
|---|---|---|
| `sun_rays` | Güneş Işınları | Slowly turning wide rays under faint polka dots (promo) |
| `cloud_night` | Bulut Gecesi | Stars, crescent moon, cloud layers drifting at different speeds (promo) |
| `kawaii_confetti` | Kawaii Konfeti | Floating hearts, stars and four-point sparkles (promo) |
| `note_staff` | Nota Şeridi | Waving staff lines with hopping notes (promo) |
| `sakura` | Sakura | Tumbling cherry blossom petals |
| `bubbles` | Baloncuklar | Rising glossy soap bubbles |
| `shooting_stars` | Kayan Yıldızlar | Calm sky with an occasional meteor |
| `snow_night` | Kar Gecesi | Slow snow at three depths |

**Goals.** Colours follow the active theme (light themes included), text stays readable, motion continues while scrolling (changed on request, for all 20), the loop has no visible jump, saved selections keep working.

**Speed.** The eight shaped scenes loop in 33 s, about 33% slower than the 22 s light effects (changed on request).

**Non-goals.** Music-reactive effects, porting the 12 existing backgrounds to Rust, desktop UI.

**Approaches**
- Rust builds a scene recipe once per selection, Kotlin only draws it (chosen): new logic is Rust, no per-frame FFI cost.
- Rust computes every frame: about 30 record-heavy FFI calls a second for each visible layer.
- Kotlin computes everything, like the existing 12: breaks the Rust-first rule in AGENTS.md.

**Also in scope.** The settings text claims every background is drawn by a Rust engine, which is untrue; reword it. `firefly_meadow` and `matrix_rain` use non-integer cycle counts and jump when the 22 s loop restarts; use whole cycles.
