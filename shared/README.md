# shared/

`policy.json` holds the defaults and tuning that the Android and desktop apps share, so
both apps behave the same:

- `settings`: every user setting, keyed by its Android SharedPreferences key, with its
  default, its range (`min`/`max`) or choices (`options`, `optionLabels`), whether the
  Android settings screen shows it (`visible`), and `platforms` when only one app has it
  (no `platforms` means both), and what a settings screen needs to draw it (see
  "The settings catalog").
- `categories`: the pages of the settings screen (title, summary, the section they are
  listed under, order).
- `info`: rows the settings screen shows that are not settings (the incoming port).
- `ramCache`: the memory-per-torrent slider steps and the Auto rule.
- `play`: the flags sent with `POST /play` (one built-in playback mode, no switches).
- `engine`: the hidden engine switches sent with `POST /settings` after the engine starts,
  and the order of those requests.

## What reaches the desktop by itself

After a desktop rebuild, with no desktop code:

- **Engine changes**: the desktop runs `engine-host` from the same `engine-rs/`.
- **Defaults, ranges and tuning** in `policy.json`, including the hidden `engine` switches.
  A new hidden switch must also be named in `engine.startOrder`.
- **Catalog settings**: a setting in `policy.json` that is on or off, a choice from a list,
  or a number in a range. The desktop shows it, finds it in search, saves it, keeps it in
  range, and sends it to the engine if it has an `engine` route and field.

Still needs desktop work:

- A setting Android keeps only in its Kotlin code. It must be added to `policy.json` first
  (today: home layout, "No library" and tracker DNS are not there).
- A setting that changes what the app itself does, not the engine. The row appears and is
  saved, but nothing happens until desktop code reads it. Give it
  `"platforms": ["android"]` until then, so the desktop does not show a dead switch.
- Text fields, buttons, lists, and anything else that is not a switch, choice or slider.
- New screens, dialogs, player and library features.
- The desktop's own rows: video player, save folder, colors, incoming port, start at login,
  cache, updates, about (`handMadeRows` in `desktop/src/SettingsPage.qml`).

Android's settings screen is still written by hand in `SettingsScreen.kt`; it takes the
defaults, ranges and choices from here, but not the catalog texts.

## The settings catalog

| Field | Meaning |
| --- | --- |
| `kind` | `switch` (true/false), `choice` (`options` + `optionLabels`), `slider` (`min`, `max`, optional `step`; or `steps`, a list or the dotted path of one, like `ramCache.stepsMiB`) |
| `category`, `card`, `order` | The page (a key of `categories`), the card on it, and the place on the page (lower is higher up) |
| `title`, `summary` | The texts, in English; the desktop translates them like its other strings |
| `optionSummaries` | Instead of `summary`: one text per option, shown while that option is chosen |
| `unit` | Shown after a slider's number, and after a choice without a label |
| `showWhen` | Key of an on/off setting; the row is hidden while that one is off |
| `visibleOn` | Apps that show the setting although `visible` (Android's screen) is false |
| `engine` | How the engine hears about it, at engine start and on every change |

`engine` is `{ "route": "/settings", "field": "maxPeers" }`: the value is sent as
`POST route {field: value}`. `multiply` converts a number first (KiB to bytes: 1024).
`requests` names entries of `engine.startOrder` that carry the setting together with
others or with the device's state (all `seed...` settings go out as `seeding`); those are
composed in `desktop/src/settings.cpp`. A new setting normally needs only route and field.

`label` and `group` are older notes that nothing draws from.

Each section's `_source` names the Kotlin files the values come from. Keys starting
with `_` are notes; programs ignore them.

## Who reads it

- **Desktop** (`desktop/`): compiled into the binary through `desktop/src/resources.qrc`
  (alias `policy.json`) and read by `desktop/src/policy.cpp`. `Settings` takes its
  defaults, ranges and catalog from here, `SettingsPage.qml` draws the catalog, and
  `EngineSettings` sends the `engine` values and each setting's own request.
- **Android** (`android/`): the `generatePolicy` task in `android/app/build.gradle.kts`
  turns this file into the Kotlin object `webtor.app.Policy` at build time (same names,
  `_` keys left out), so the values are compile-time constants. The places each `_source`
  names read `Policy` instead of their own literals.

## Changing a value

1. Edit `policy.json` (keep it valid JSON: `python3 -m json.tool shared/policy.json`).
2. Update `android/app/src/test/java/webtor/app/PolicyTest.kt`, which pins the values
   on purpose so a change is never accidental, and run
   `cd android && ./gradlew :app:testDebugUnitTest`.
3. Run the desktop checks, which compare the desktop defaults with this file:
   `cd desktop && TORRENTPLAYER_SKIP_ENGINE=1 bin/build && bin/test`.

A new user setting needs only its entry here for the desktop; add a property in
`desktop/src/settings.h` only when other desktop code has to read it. The tests
`policyCatalogIsComplete` and `newCatalogSettingNeedsNoCode` guard this.
Saved user values are never rewritten: a new default reaches only users who never
changed that setting.
