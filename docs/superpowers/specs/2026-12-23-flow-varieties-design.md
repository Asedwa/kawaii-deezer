# Flow varieties (moods and genres) — design

Date: 2026-12-23
Status: approved by the user on 2026-12-23

## Intent

Deezer lets people steer Flow by mood (Happy, Chill, Focus, ...) or genre (Pop, Rock, ...). The app only has
the plain Flow. The user wants the varieties in the app and, after seeing three picker designs, asked for all
three to ship so that each person can choose the one they like in settings.

## Current state

- Flow is a single tap: `MainViewModel.startFlow()` calls `DeezerSession.flow()` / `DeezerGateway.flow()` and
  hands one batch to `PlaybackManager.playTrackList`. Nothing adds tracks when the batch ends.
- Flow appears in the home hero card (`DeezerFlowHeroCard`), quick access, and the library (`lib_flow`).
- Visual choices such as `seekbar_style` and `nav_bar_style` are string ids in `core-settings::Settings`,
  normalized in Rust, and chosen in `CustomizationScreen`. The Flow location switches live there too.
- `DeezerGwTransport` (UniFFI callback) lets Rust build gw-light requests and parse responses while Kotlin owns
  the session. It only reaches gw-light.
- The home widget "Ruh Haline Göre Anında Miks" builds mixes from the user's own tracks. It is unrelated.

## Goals

1. Start Flow in any mood or genre Deezer offers the account, or in the plain Flow ("Karışık").
2. Three picker styles, chosen in Kişiselleştirme:
   - `WHEEL` "Çark": full-screen disc, one page for moods and one for genres.
   - `SHEET` "Alt sayfa": bottom sheet with everything on one page. Default.
   - `INLINE` "Kart üstünde": chip rails in the home card and in the player.
3. Show the playing variety in the player and allow changing it there.
4. Keep Flow going: fetch more tracks before the queue runs out.
5. Remember the last variety.

## Non-goals

- Deezer's "Customize mood" and the familiar/discovery tuner.
- Changing the "Anında Miks" widget.
- Migrating the existing plain Flow request or the Deezer session to Rust.
- Desktop UI. The Rust part stays platform independent.

## Anti-goals

- A hardcoded variety list that drifts from what Deezer offers.
- Stopping the current song because a variety failed to load.
- Three pickers with three copies of the selection logic.
- Losing the player's close button or the "Çalıyor x / y" counter.

## Approaches

1. **Ship one picker.** Least code to maintain. The bottom sheet was recommended.
2. **Ship all three, chosen in settings (picked by the user).** One Rust state and one Kotlin picker state feed
   three thin views. Costs more UI to maintain and test on every theme.

For fetching:

1. **gw-light `radio.getUserRadio` with a variety id.** Reuses today's transport, but no source confirms the
   parameter.
2. **GraphQL at `pipe.deezer.com` (chosen).** The open-source `music-assistant/deezer-python-gql` client has
   working queries for both the list and the tracks. Needs a short-lived token from the existing cookie.

## Behaviour

### Choosing

- A tap on a variety starts it immediately and closes the wheel or the sheet. The queue is replaced.
- The current song keeps playing until the new tracks arrive. If loading fails or returns nothing, playback is
  untouched and a message says so: "Mutlu Flow yüklenemedi. Yeniden dene."
- While loading, the tapped variety shows progress and further taps are ignored.
- The play button on every Flow entry point starts the last variety. The first time that is "Karışık".
- "Karışık" is always first in the sheet and the rails, and in the centre of the wheel.

### Where the picker opens

| Place | Çark / Alt sayfa | Kart üstünde |
|---|---|---|
| Home hero card | "Çeşidi değiştir" row opens the picker | Two chip rails (moods, genres) in the card |
| Home hero card, compact size | Same row | One rail with everything |
| Full player, only while Flow plays | Pill "Flow: Mutlu" on its own row under the header | One rail on that row |
| Quick access and library Flow items | Menu item "Çeşidi değiştir" opens the picker | Same menu item, opens the bottom sheet |

The player header (close button with "Çalıyor x / y", lyrics, Jam, menu) does not change.

### Wheel

- Items sit around the disc; each is a real button of at least 48 dp with icon and label.
- Moods and genres are pages: swipe, or tap the "Ruh hâli" / "Tür" title.
- At most 10 items per disc. More items continue on another disc of the same group.
- Opening animation is skipped when the system disables animations.
- Colours are the app's own Flow purple and pink. The other two styles use theme colours only.

### Settings

In Kişiselleştirme, a "Flow seçici" section directly above "Deezer Flow Konumları": three selectable rows with a
small preview, title and one-line description. The change applies at once.

### Variety list

- Comes from Deezer, split into moods and genres, in Deezer's order.
- Cached with the owning account id. The cache shows at once and refreshes in the background when a picker is
  first shown in an app session. An empty or failed response never clears the cache.
- Known ids get Turkish names and the app's own icons. Unknown ids show Deezer's title and a generic Flow icon.
- With no cache and no network, "Karışık" stays usable, with "Çeşitler yüklenemedi" and "Yeniden dene".
- Not signed in: the existing "Deezer'a giriş yapın" message.

### Endless Flow

- When 5 or fewer tracks remain in a Flow queue, the next batch of the same variety is appended.
- Tracks already in the Flow session are dropped. If two batches in a row bring nothing new, refilling stops
  until the next track change.
- One refill at a time. A failed refill is silent and retried on the next track change.
- Any other queue replacement ends the Flow session, so the player pill or rail disappears. Adding a track or
  "play next" does not end it.
- No refill while repeat-one or repeat-all is on.
- After an app restart the restored queue is a normal queue, not a Flow session.

## How it is built

### Rust

- `core-settings`: `flow_picker_style` (`ui.flow_picker_style`; `SHEET`, `WHEEL`, `INLINE`; normalized, unknown
  values become `SHEET`) and `flow_last_variety` (`ui.flow_last_variety`; default `mix`).
- `provider-deezer`: new `flow` module, transport-free like `gw_albums`: builds the two GraphQL bodies, parses
  the variety list and tracks, maps known ids to Turkish names and icon keys.
- `android-ffi`: typed records and calls to read the cached list, refresh it, start a variety, and accept a refill.
  The Flow session (variety, seen track ids, refill rule) lives here, next to the queue, as the only source of
  truth. `queue_replace` ends it unless the replacement came from Flow.
- `DeezerGwTransport` gains one method that posts a GraphQL body to `pipe.deezer.com` and returns the raw text.

### Kotlin, and why it is needed

- Token exchange (`auth.deezer.com/login/arl`) and the HTTP post: the session cookie lives in Android's Keystore
  storage and `DeezerGateway` already owns the session. The token is kept in memory only, renewed shortly before
  expiry or once when Deezer rejects it, and never logged. Checked on 2026-12-23: the API reports a bad token as
  HTTP 200 with an error type starting with `JwtToken`, and a token lives about 6 minutes.
- "Karışık" keeps using today's `DeezerSession.flow()`, for the first batch and for refills.
- `PlaybackManager` asks Rust whether a refill is due when the track changes.
- Compose: one `FlowPickerState` in `MainViewModel`, three views (`FlowWheelPicker`, `FlowSheetPicker`,
  `FlowInlineRail`), the player row, the settings section. Both the modern and the legacy UI mode are covered.

## Order of work

1. **Prove the source first.** Fetch the variety list and one variety's tracks with the user's own session on a
   device. If Deezer refuses, stop and report before any UI is built.
2. Rust parsing, settings, Flow session, bindings.
3. Bottom sheet, player row and home card row.
4. Settings section, then the wheel, then the rails.
5. Endless refill.

Each step ends with a debug build. The user agreed to running the automated tests for this work.

## Risks

- The GraphQL API is unofficial and can change without notice. Plain Flow does not depend on it.
- Not checked yet: the ids and title language this account gets, and Deezer Family profiles, which sign in
  differently in the reference client.
- Regenerate the UniFFI bindings after the interface change; stale bindings crashed a debug build on 2026-12-04.

## Decided by Claude, open to correction

Default style (bottom sheet), refill at 5 tracks, 10 items per wheel disc, immediate start on tap, the Flow row
under the player header, and the bottom sheet as the picker for quick access and library in "Kart üstünde".

## Left to the builder

Exact record and function names, icon drawing, animation timing, chip spacing, paging through long lists.
