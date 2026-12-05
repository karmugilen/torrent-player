# Coding standards (review)

Judgement calls for `/review` and architecture peels. Mechanical rules stay in hooks/CI.

## Deep modules

- Prefer a **small interface** over a thin pass-through. Pure planners (`EngineSettingsPlan`, `PlaybackWindowPlan`, `PlaybackOpenPlan`) and evaluate functions (`SeedPolicy::evaluate`) own rules; adapters (`EngineClient`, `PlaybackSession`, HTTP server) post/apply.
- `LibrarySession` stays a **coordinator** (event loop, retries, UI). Entry lifecycle locality (list, poll merge, transfer reconcile, restore) lives in `LibraryCatalog`.
- User settings load/clamp/persist live in `SettingsCatalog`. Session is the adapter (UiState + `EngineSettingsPlan` posts). Do not re-inline prefs clamps into Session.
- `PlaybackSession::update_window` stays the adapter: adaptive `observe`, coordinator park, demand `raise_span`, keyframe High inserts, and the 1 s republish throttle. Window/phase math lives in `PlaybackWindowPlan`.
- `PlaybackSession::open` / `open_with_backend` stay adapters: host I/O, focus, session construction. Gates, initial forward/head/tail sizing, startup spans, and open-scrub detection live in `PlaybackOpenPlan`.
- Android seeding posts keep `uploadRateBytesSec = 0` (2.7.0 rule). Do not silently reintroduce a seed upload cap in the planner.

## Tests

- New pure modules ship with unit tests at the same seam callers use.
- Do not “fix” a failing test by widening `scripts/known-test-failures.txt` when the product semantics changed — update the assertion (see `seedTimeMinutes` / `seedRatioMilli` `0` = unlimited).
