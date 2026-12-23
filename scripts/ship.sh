#!/usr/bin/env bash
# One-shot release: version bump, tests, Play bundle, GitHub + F-Droid, Google Play.
#
#   scripts/ship.sh 2.7.0             do it all
#   scripts/ship.sh 2.7.0 --dry-run   everything local (tests, both builds' checks), publish nothing
#
# Before running, write (both in fastlane/metadata/android/en-US/changelogs/):
#   <code>.txt      short notes, 500 characters max: F-Droid and Google Play show these
#   <code>.md       optional long GitHub notes in the 2.6.0 style; the SHA-256 line is added
# <code> is the current versionCode + 1; the script prints it if the file is missing.
#
# Order: everything that can fail locally runs first, so nothing public happens
# until the tests pass and the Play bundle is checked (key, 16 KB pages, features).
# Then: push -> release.sh --publish (F-Droid build, GitHub release, fdroiddata MR
# only if the recipe changed) -> Google Play closed test (scripts/play-upload.py).
#
# Google Play upload needs a service account key at $PLAY_KEY
# (default ~/.config/webtor/play-service-account.json); see docs/PLAY_STORE.md.
# Without it the script stops after GitHub and prints the manual Play steps.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
NAME="${1:-}"
DRY=0; [ "${2:-}" = --dry-run ] && DRY=1
REPO=karmugilen/torrent-player
BRANCH=karmugilen/rust-engine
PLAY_PACKAGE=torrentplayer.app
PLAY_TRACK="${PLAY_TRACK:-alpha}"
PLAY_KEY="${PLAY_KEY:-$HOME/.config/webtor/play-service-account.json}"
SIGNER=b26e9a22c1a40c5f8bd2bb5ba9e8639f7835c1ca986e9607e240beeddbd9f71f
GRADLE=android/app/build.gradle.kts
KNOWN="$ROOT/scripts/known-test-failures.txt"
LOG="/tmp/ship-$NAME.log"

step() { printf '\n== %s\n' "$*"; }
fail() { printf '\nship: %s\n' "$*" >&2; exit 1; }

[[ "$NAME" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "usage: scripts/ship.sh <x.y.z> [--dry-run]"
OLD_CODE="$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' "$GRADLE")"
OLD_NAME="$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' "$GRADLE")"
CODE=$((OLD_CODE + 1))
NOTES="fastlane/metadata/android/en-US/changelogs/$CODE.txt"
LONG="fastlane/metadata/android/en-US/changelogs/$CODE.md"

# ---- 1. Checks that cost nothing --------------------------------------------
step "1/8 checks: $OLD_NAME ($OLD_CODE) -> $NAME ($CODE)"
[ "$(printf '%s\n%s\n' "$OLD_NAME" "$NAME" | sort -V | tail -1)" = "$NAME" ] && [ "$NAME" != "$OLD_NAME" ] ||
    fail "$NAME is not above $OLD_NAME"
[ -z "$(git status --porcelain --untracked-files=no)" ] || fail "commit or stash your changes first"
[ -f "$NOTES" ] || fail "write $NOTES first (short notes, 500 characters max)"
[ "$(wc -c <"$NOTES")" -le 500 ] || fail "$NOTES is $(wc -c <"$NOTES") characters, 500 max"
git fetch -q origin
git ls-remote --heads origin | grep -q "refs/heads/$BRANCH$" || fail "origin has no $BRANCH"
git merge-base --is-ancestor "origin/$BRANCH" HEAD || fail "origin/$BRANCH has commits you do not have: pull first"
git ls-remote --tags origin | grep -q "refs/tags/v$NAME$" && fail "tag v$NAME already exists"
[ "$(date +%u)" = 7 ] || echo "note: today is not Sunday (weekly releases go out on Sundays)"
if [ -f "$PLAY_KEY" ]; then
    python3 "$ROOT/scripts/play-upload.py" "$PLAY_KEY" "$PLAY_PACKAGE" --check | tail -1 || fail "Play key check failed"
else
    echo "note: no Play key at $PLAY_KEY; Play will be manual"
fi
echo "notes: $NOTES ($(wc -c <"$NOTES") chars)$([ -f "$LONG" ] && echo ", long GitHub notes: $LONG")"

# ---- 2. Version bump ---------------------------------------------------------
step "2/8 version bump"
sed -i "s/^\( *versionCode = \)$OLD_CODE$/\1$CODE/; s/^\( *versionName = \)\"$OLD_NAME\"$/\1\"$NAME\"/" "$GRADLE"
grep -qE "versionCode = $CODE$" "$GRADLE" && grep -q "versionName = \"$NAME\"" "$GRADLE" || fail "version bump failed"
COMMITTED=0
restore() { if [ $COMMITTED = 0 ]; then git checkout -q -- "$GRADLE"; echo "version bump undone (nothing committed)"; fi; }
trap restore EXIT

# Release toolchain (MISTAKES.md: rustup Rust, no sccache, no configuration cache).
set -a; . "$HOME/.config/webtor/credentials.env"; set +a
export PATH="$HOME/.cargo/bin:$PATH" RUSTC_WRAPPER=

# ---- 3. Unit tests: only the known failures may fail --------------------------
step "3/8 Kotlin unit tests (log: $LOG)"
( cd android && ./gradlew -q --no-configuration-cache :app:testDebugUnitTest -x :app:buildRustEngine ) >"$LOG" 2>&1 || true
FAILED="$(python3 - <<'EOF'
import glob, xml.etree.ElementTree as E
for f in sorted(glob.glob("android/app/build/test-results/testDebugUnitTest/*.xml")):
    for t in E.parse(f).getroot().iter("testcase"):
        if t.find("failure") is not None or t.find("error") is not None:
            print(f'{t.get("classname")}.{t.get("name")}')
EOF
)"
[ -n "$(ls android/app/build/test-results/testDebugUnitTest/*.xml 2>/dev/null)" ] || fail "tests did not run, see $LOG"
NEW="$(comm -23 <(printf '%s\n' "$FAILED" | sed '/^$/d' | sort) <(grep -v '^#' "$KNOWN" | sed '/^$/d' | sort))"
[ -z "$NEW" ] || fail "new test failures:
$NEW"
echo "tests OK ($(printf '%s\n' "$FAILED" | sed '/^$/d' | wc -l) known failures, none new)"

# ---- 4. Google Play bundle, checked before anything goes public ---------------
step "4/8 Play bundle"
( cd android && ./gradlew -q --no-configuration-cache clean :app:bundleRelease -Pwebtor.applicationId=$PLAY_PACKAGE -Pwebtor.abis=arm64-v8a,armeabi-v7a ) >>"$LOG" 2>&1 ||
    fail "bundle build failed, see $LOG"
AAB="artifacts/torrent-player-$NAME.aab"
mkdir -p artifacts
cp android/app/build/outputs/bundle/release/app-release.aab "$AAB"
SIG="$(keytool -printcert -jarfile "$AAB" | sed -n 's/.*SHA256: //p' | head -1 | tr -d ':' | tr 'A-F' 'a-f')"
[ "$SIG" = "$SIGNER" ] || fail "$AAB is signed with $SIG, expected the release key $SIGNER"
T="$(mktemp -d)"; unzip -q "$AAB" 'base/lib/*' -d "$T"
[ -f "$T/base/lib/arm64-v8a/libengine.so" ] && [ -f "$T/base/lib/armeabi-v7a/libengine.so" ] ||
    fail "bundle missing arm64-v8a or armeabi-v7a native libraries"
for so in "$T"/base/lib/arm64-v8a/*.so "$T"/base/lib/x86_64/*.so; do
    [ -f "$so" ] || continue
    readelf -lW "$so" | awk '/LOAD/{print $NF}' | grep -qvE '^0x(4000|10000)$' && fail "$(basename "$so") is not 16 KB aligned"
done
rm -rf "$T"
FEAT="$(git diff "v$OLD_NAME" -- android/app/src/main/AndroidManifest.xml | grep -E '^\+.*<uses-(feature|permission)' | grep -v 'android:required="false"' || true)"
[ -z "$FEAT" ] || fail "new manifest features or permissions (Play may drop devices); check, then rerun:
$FEAT"
echo "bundle OK: $AAB (arm64-v8a + armeabi-v7a), release key, 16 KB pages, no new features"

# ---- 4b. Standalone armeabi-v7a + universal APKs for GitHub Releases ---------
step "4b/8 armeabi-v7a and universal APKs"
BT="$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/* | sort -V | tail -1)"
( cd android && ./gradlew -q --no-configuration-cache :app:assembleRelease -Pwebtor.abis=armeabi-v7a ) >>"$LOG" 2>&1 ||
    fail "armeabi-v7a APK build failed, see $LOG"
APK_ARMV7="artifacts/torrent-player-$NAME-armeabi-v7a.apk"
cp android/app/build/outputs/apk/release/app-release.apk "$APK_ARMV7"
SIG_ARMV7="$("$BT/apksigner" verify --print-certs "$APK_ARMV7" 2>/dev/null | sed -n 's/.*SHA-256 digest: //p' | head -1 | tr 'A-F' 'a-f')"
[ "$SIG_ARMV7" = "$SIGNER" ] || fail "$APK_ARMV7 is signed with $SIG_ARMV7, expected the release key $SIGNER"
APK_ARMV7_SHA="$(sha256sum "$APK_ARMV7" | cut -d' ' -f1)"
( cd android && ./gradlew -q --no-configuration-cache :app:assembleRelease -Pwebtor.abis=arm64-v8a,armeabi-v7a ) >>"$LOG" 2>&1 ||
    fail "universal APK build failed, see $LOG"
APK_UNIV="artifacts/torrent-player-$NAME-universal.apk"
cp android/app/build/outputs/apk/release/app-release.apk "$APK_UNIV"
SIG_UNIV="$("$BT/apksigner" verify --print-certs "$APK_UNIV" 2>/dev/null | sed -n 's/.*SHA-256 digest: //p' | head -1 | tr 'A-F' 'a-f')"
[ "$SIG_UNIV" = "$SIGNER" ] || fail "$APK_UNIV is signed with $SIG_UNIV, expected the release key $SIGNER"
"$BT/zipalign" -c -P 16 4 "$APK_UNIV" >/dev/null || fail "$APK_UNIV is not 16 KB aligned"
APK_UNIV_SHA="$(sha256sum "$APK_UNIV" | cut -d' ' -f1)"
echo "extra APKs OK: $APK_ARMV7, $APK_UNIV, release key"

if [ $DRY = 1 ]; then
    step "dry run done: tests and Play bundle OK; nothing committed, pushed or published"
    exit 0
fi

# ---- 5. Commit and push --------------------------------------------------------
step "5/8 commit and push to $BRANCH"
git add "$GRADLE" "$NOTES"; [ -f "$LONG" ] && git add "$LONG"
git commit -q -m "Release $NAME ($CODE)"
COMMITTED=1
git push -q origin "HEAD:$BRANCH"
echo "pushed $(git rev-parse --short HEAD)"

# ---- 6. F-Droid build + GitHub release (+ fdroiddata MR if the recipe changed) --
step "6/8 F-Droid build and GitHub release (about 10 min)"
if ! "$ROOT/scripts/release.sh" --publish >>"$LOG" 2>&1; then
    tail -15 "$LOG"
    fail "release.sh failed (the release commit is pushed; fix, then run scripts/release.sh --publish and the steps after it)"
fi
grep -E '^(Signed|recipe|Build took|GitHub release|No fdroiddata)' "$LOG" | tail -5
APK_SHA="$(sha256sum "artifacts/torrent-player-$NAME.apk" | cut -d' ' -f1)"

# ---- 7. Long GitHub notes + armeabi-v7a & universal APKs ---------------------
step "7/8 GitHub notes and extra APKs"
gh release upload "v$NAME" "$APK_ARMV7" "$APK_UNIV" -R "$REPO" --clobber >/dev/null
echo "uploaded $(basename "$APK_ARMV7") and $(basename "$APK_UNIV")"
if [ -f "$LONG" ]; then
    { cat "$LONG"; printf '\n\n---\nSHA-256 (`arm64-v8a`): `%s`\nSHA-256 (`armeabi-v7a`): `%s`\nSHA-256 (`universal`): `%s`\n' "$APK_SHA" "$APK_ARMV7_SHA" "$APK_UNIV_SHA"; } >"/tmp/ship-notes-$NAME.md"
    gh release edit "v$NAME" -R "$REPO" --notes-file "/tmp/ship-notes-$NAME.md" >/dev/null
    echo "long notes from $LONG"
else
    { cat "$NOTES"; printf '\n\n---\nSHA-256 (`arm64-v8a`): `%s`\nSHA-256 (`armeabi-v7a`): `%s`\nSHA-256 (`universal`): `%s`\n' "$APK_SHA" "$APK_ARMV7_SHA" "$APK_UNIV_SHA"; } >"/tmp/ship-notes-$NAME.md"
    gh release edit "v$NAME" -R "$REPO" --notes-file "/tmp/ship-notes-$NAME.md" >/dev/null
    echo "short notes only (write $LONG next time for the detailed style)"
fi

# ---- 7b. Desktop apps (optional; never blocks the Android release) -----------
# GitHub Actions builds Linux, Windows and macOS (.github/workflows/desktop.yml) and
# attaches them to v$NAME. Publishing the release above already starts it when the
# workflow is in the tagged commit; otherwise start it here. See docs/DESKTOP_RELEASE.md.
step "7b/8 desktop apps (GitHub Actions, optional)"
DESKTOP=""
if ! gh workflow view desktop.yml -R "$REPO" >/dev/null 2>&1; then
    echo "note: no desktop workflow on GitHub; skipping desktop apps"
else
    for _ in 1 2 3 4 5 6; do
        DESKTOP="$(gh run list -R "$REPO" --workflow desktop.yml --event release --branch "v$NAME" -L 1 \
            --json url --jq '.[0].url // empty' 2>/dev/null || true)"
        [ -n "$DESKTOP" ] && break
        sleep 10
    done
    if [ -z "$DESKTOP" ] && gh workflow run desktop.yml -R "$REPO" --ref "$BRANCH" -f tag="v$NAME" >/dev/null 2>&1; then
        sleep 5
        DESKTOP="$(gh run list -R "$REPO" --workflow desktop.yml --event workflow_dispatch -L 1 \
            --json url --jq '.[0].url // empty' 2>/dev/null || true)"
        DESKTOP="${DESKTOP:-started (gh run list -R $REPO --workflow desktop.yml)}"
    fi
    if [ -n "$DESKTOP" ]; then
        echo "desktop apps building (about 30 min): $DESKTOP"
    else
        echo "note: could not start the desktop workflow; Android release is unaffected"
    fi
fi

# ---- 8. Google Play closed test ------------------------------------------------
step "8/8 Google Play ($PLAY_TRACK)"
if [ -f "$PLAY_KEY" ]; then
    python3 "$ROOT/scripts/play-upload.py" "$PLAY_KEY" "$PLAY_PACKAGE" "$AAB" "$PLAY_TRACK" "$CODE ($NAME)" "$NOTES"
    PLAY="sent for review"
else
    PLAY="NOT uploaded (no $PLAY_KEY)"
    cat <<EOF
No Play key, so upload by hand (2 min):
  Play Console > Torrent Player > Test and release > Closed testing > Alpha >
  Create new release > Upload $AAB > paste $NOTES > Next > Save >
  Publishing overview > Submit for review (bring the tab to the front for the dialog).
EOF
fi

command -v mem >/dev/null && mem log "webtor: shipped $NAME ($CODE): GitHub v$NAME, F-Droid via tag, Play $PLAY" >/dev/null || true
cat <<EOF

== Done: $NAME ($CODE)
  GitHub   https://github.com/$REPO/releases/tag/v$NAME
  F-Droid  picks up v$NAME by itself (a few days)
  Play     $PLAY
  APK sha256 $APK_SHA
  Desktop  ${DESKTOP:-not started}
EOF
