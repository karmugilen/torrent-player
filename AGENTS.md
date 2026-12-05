# Torrent Player (webtor.app)

- **One session, one worktree.** Work on your own branch in your own worktree (Orca makes one). Before committing, run `git worktree list`: if another worktree has your branch checked out, stop and ask the user. To undo committed work, use `git revert`, never reset.
- **Release tip:** `karmugilen/rust-engine` (F-Droid builds from `v*` tags). Feature work: Orca/local branch → PR into that tip. Ship/release pushes go to `karmugilen/rust-engine` only (`scripts/ship.sh`).
- **Release:** `scripts/ship.sh <x.y.z>` does everything (see `docs/PLAY_STORE.md`, Each later release).
- **Worktree bootstrap:** copy `android/local.properties` from a sibling worktree (or the main clone). Unit tests: `./gradlew :app:testDebugUnitTest -x :app:buildRustEngine` from `android/`. Phone APK: `scripts/phone-build.sh <name>` (release key → `artifacts/`; refuses while the player is open). Reinstall: `scripts/install-apk.sh <name>`.
- **Before a build, push or release:** read the webtor section of `~/jornalAndLog/MISTAKES.md`. Releases go out weekly on Sundays only.
- **Engine:** Rust, in `engine-rs/` (Android build: `engine-rs/docs/ANDROID_BUILD.md`). Read `docs/DIRECT_PLAY.md` before code that reads the play buffer: most buffered bytes are blocks received but not yet verified.
- **Review judgement:** `CODING_STANDARDS.md` (deepen/planner rules). Pre-commit compiles only.
- **Protocol bounds:** before peer-discovery / “what torrents exist” ideas, read `docs/PROTOCOL_BOUNDS.md` (peer wire = one infohash; cannot catalog unknown torrents from current peers).
- **Peel vs feel:** architecture peels keep user feel the same (semantics freeze). Feel-changing product work: prefer local APK trial before PR; if the user says local-only / no GitHub, never push or open a PR — branch + `scripts/phone-build.sh` / `install-apk.sh` only; keep a named pre-change APK for reset.
- **Player logs:** logcat tags `webtor-player` (app) and `webtor-mpv` (mpv warnings and errors).
- **Checks:** `.githooks/pre-commit` compiles the side you staged (Kotlin and/or Rust); enable it once per clone with `git config core.hooksPath .githooks`. Known failing unit tests live in `scripts/known-test-failures.txt` (ship allows only those).
