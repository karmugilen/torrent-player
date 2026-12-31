import QtQml
import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import TorrentPlayer

Page {
    id: page
    readonly property bool isPlayer: true
    property var media: ({})
    readonly property string torrentKey: media.key || ""
    readonly property string pageTitle: media.title || ""
    readonly property bool active: StackView.status === StackView.Active && !win.dialogOpen
    property bool controlsVisible: true
    property bool thumbnailTaken: false
    property bool left_: false
    property int subtitleChoice: -1      // torrent subtitle index, -2 a picked file, -1 none
    property string subtitleLabel: ""
    property string pendingSubtitlePath: ""
    property bool holdFast: false        // Right held: 2x until released
    readonly property var torrent: library.revision >= 0 ? library.details(torrentKey) : ({})
    readonly property var embeddedSubtitles: player.subtitleTracks.filter(t => !t.external)
    // The episode run (natural order, extras left out) and where this file is in it.
    readonly property var playlist: media.playlist || []
    readonly property int playlistPos: playlist.findIndex(item => item.index === media.fileIndex)
    readonly property bool hasPrevious: playlistPos > 0
    readonly property bool hasNext: playlistPos >= 0 && playlistPos < playlist.length - 1
    readonly property bool playNext: media.playNext !== false
    property int upNext: -1              // playlist place of the "Up next" card, -1 hidden
    property int upNextLeft: 0
    property bool endHandled: false
    property bool switching: false
    // After release/arrow seek, hold the bar at the target until mpv gets there (Android pendingSeek).
    property real pendingSeekMs: -1
    readonly property var playingFile: (torrent.files || []).find(f => f.index === media.fileIndex) || ({})
    // Seek bar and clock: drag target, else pending seek, else mpv position.
    readonly property real displayMs: playback.shownPlayheadMs(seekBar.dragging, seekBar.targetMs, pendingSeekMs, player.position)
    readonly property bool seekSpinning: pendingSeekMs >= 0 && !seekBar.dragging
    // Layout steps: narrow windows fold buttons into the ⋮ menu; tiny ones (and PiP) keep the bare minimum.
    readonly property bool narrow: width < 720
    readonly property bool tiny: width < 480 || height < 320
    readonly property bool fullScreen: win.visibility === Window.FullScreen
    // The times sit beside the seek bar until there is room for them next to the buttons.
    readonly property bool roomy: width >= 820 && !tiny
    readonly property bool menuOpen: panel.open || playerMenu.visible
    // Series with more than one episode. Two ways to see the list:
    //  - peek: rest the pointer on the right edge (between the bars) → a floating card
    //    over the video that slides away shortly after the pointer leaves;
    //  - pinned (E, the Episodes button or the card's pin) → a docked panel that pushes
    //    the controls aside and stays until Esc / E / close.
    readonly property bool canShowEpisodes: playlist.length > 1 && !win.inPip
    readonly property bool episodesPinned: canShowEpisodes && stats.episodesShown
    // No hover peek in tiny windows (the card would cover the picture) or while another
    // control owns the pointer: a menu, the side panel, a seek-bar drag.
    readonly property bool canPeekEpisodes: canShowEpisodes && !tiny && !menuOpen && !seekBar.dragging
    property bool episodesPeek: false   // pointer rested on the right edge / is on the card
    readonly property bool episodesOpen: episodesPinned || (canPeekEpisodes && episodesPeek)
    readonly property int episodeRailWidth: Math.min(340, Math.max(240, Math.round(width * 0.28)))
    readonly property int episodeEdgeWidth: 24
    // 0 → 1 as the list slides in; and as it docks (pinned). Animated, so nothing jumps.
    property real episodeReveal: episodesOpen ? 1 : 0
    Behavior on episodeReveal {
        enabled: !settings.reducedEffects
        NumberAnimation { duration: page.episodesOpen ? 200 : 160; easing.type: page.episodesOpen ? Easing.OutCubic : Easing.InCubic }
    }
    property real episodeDocked: episodesPinned ? 1 : 0
    Behavior on episodeDocked {
        enabled: !settings.reducedEffects
        NumberAnimation { duration: 200; easing.type: Easing.OutCubic }
    }
    // Width the bars, panel and Up next card give up to a pinned list.
    readonly property real episodeDock: episodeRailWidth * episodeDocked
    readonly property bool subtitleFetching: pendingSubtitle.running
    // Waiting for data, for the file to open, or for a seek (including pending outside-buffer seeks).
    readonly property bool waiting: player.errorString === "" && (player.buffering || seekSpinning)
    property bool showWaiting: false     // `waiting` that lasted a moment (no flicker on quick seeks)
    property real wheelRest: 0           // wheel steps smaller than a notch (touchpads) add up here
    // What the wait is for, in words.
    readonly property string waitingTitle: {
        if (playback.complete) return player.loaded ? qsTr("Loading") : qsTr("Opening the video")
        if (seekSpinning) return qsTr("Loading %1").arg(fmt.clock(pendingSeekMs))
        if (player.loaded) return qsTr("Buffering")
        return playback.peers > 0 && playback.downloadSpeed > 0 ? qsTr("Opening the video") : qsTr("Waiting for the first part")
    }
    readonly property string waitingDetail: {
        if (engine.error !== "") return engine.error
        if (playback.complete) return ""
        if (playback.peers <= 0) return qsTr("Looking for peers")
        const peers = qsTr("%n peers", "", playback.peers)
        return (playback.downloadSpeed > 0 ? fmt.speed(playback.downloadSpeed) : qsTr("No data yet")) + " · " + peers
    }
    // mpv's own words for an address it could not read, as opposed to a format it can't play.
    readonly property bool loadFailed: /loading failed/i.test(player.errorString)
    readonly property color menuColor: win.surfaceHigh   // menus sit on video
    readonly property alias video: player   // the MpvPlayer, for scripts and tests
    // Menus open as their own windows, so they fit even over a tiny window or PiP
    // (the offscreen test platform has no windows to give them).
    readonly property int menuPopupType: Qt.platform.pluginName === "offscreen" ? Popup.Item : Popup.Window
    property int subtitleDelayMs: 0      // set here at once; mpv's sub-delay follows
    background: Rectangle { color: "black" }

    // ---------------------------------------------------------------- building blocks

    // A checkable menu row whose tick follows `on` (a plain checkable MenuItem loses its
    // binding the first time it is clicked, and then shows the wrong tick).
    component CheckItem: MenuItem {
        id: checkItem
        property bool on: false
        checkable: true
        checked: on
        onToggled: checked = Qt.binding(() => checkItem.on)
    }

    // ---------------------------------------------------------------- actions

    function refocus() { keyCatcher.forceActiveFocus() }
    function showControls() {
        if (win.inPip) return
        controlsVisible = true
        hideTimer.restart()
    }
    function togglePip() {
        if (!pipWindow) return
        if (win.inPip) {
            pipWindow.leave()
            showControls()
            return
        }
        // PipWindow leaves full screen itself and goes back to it after.
        closeMenus()
        controlsVisible = false
        pipWindow.enter(win, player.videoAspect || (16 / 9))
    }
    function closeMenus() {
        panel.close()
        playerMenu.close()
    }
    function toggleEpisodes() {
        if (!canShowEpisodes) return
        const wasOpen = episodesOpen
        stats.episodesShown = !stats.episodesShown
        // Unpinning while the pointer is on the card keeps it as a peek (it then slides
        // away on leave); otherwise it closes.
        episodesPeek = !stats.episodesShown && episodeHover.hovered
        episodePeekDelay.stop()
        episodeHideTimer.stop()
        if (stats.episodesShown) {
            showControls()
            if (!wasOpen) Qt.callLater(episodeList.revealCurrent)
        }
    }
    function closeEpisodes() {
        stats.episodesShown = false
        episodesPeek = false
        episodePeekDelay.stop()
        episodeHideTimer.stop()
    }
    function peekEpisodes() {
        if (!canPeekEpisodes) return
        episodeHideTimer.stop()
        if (episodesOpen) return
        episodesPeek = true
        showControls()
        Qt.callLater(episodeList.revealCurrent)
    }
    function scheduleHideEpisodesPeek() {
        episodePeekDelay.stop()
        if (episodesPinned || !episodesPeek) return
        episodeHideTimer.restart()
    }
    function hideEpisodesPeek() {
        if (episodesPinned) return
        if (episodeEdgeHover.hovered || episodeHover.hovered) return
        episodesPeek = false
    }
    onCanPeekEpisodesChanged: if (!canPeekEpisodes) { episodePeekDelay.stop(); episodesPeek = false }
    function clampMs(ms) { return Math.max(0, player.duration > 0 ? Math.min(player.duration, ms) : ms) }
    function clearPendingSeek() { pendingSeekMs = -1; pendingSeekClear.stop() }
    function maybeClearPendingSeek() {
        if (playback.pendingSeekCaughtUp(pendingSeekMs, player.position, player.seeking))
            clearPendingSeek()
    }
    function beginPendingSeek(target) {
        pendingSeekMs = target
        pendingSeekClear.restart()
    }
    // Arrow skips: ask the engine for the spot first, as a seek-bar release does.
    // Repeated presses add up from the pending target, not from where mpv still is.
    function seekBy(ms) {
        const from = pendingSeekMs >= 0 ? pendingSeekMs : player.position
        const target = clampMs(from + ms)
        beginPendingSeek(target)
        playback.prefetchNow(target)
        player.seek(target, false)
        showControls()
        osd.show((ms > 0 ? "+" : "−") + fmt.clock(Math.abs(ms)).replace(/^0:/, "") + (Math.abs(ms) < 60000 ? " s" : ""))
    }
    function seekTo(ms) {
        const target = clampMs(ms)
        beginPendingSeek(target)
        playback.prefetchNow(target)
        player.seek(target, false)
        showControls()
    }
    function seekToFraction(f) {
        if (player.duration <= 0) return
        seekTo(player.duration * f)
        osd.show(fmt.clock(player.duration * f))
    }
    function togglePlay() {
        player.paused = !player.paused
        showControls()
    }
    function toggleFullScreen() {
        if (win.inPip) return
        if (fullScreen) win.showNormal()
        else win.showFullScreen()
    }
    function setVolume(v) {
        stats.volume = Math.max(0, Math.min(1, v))
        player.volume = stats.volume
        player.muted = false
    }
    // From the remembered value, which is current at once (mpv reports back a moment later).
    function changeVolume(step) {
        setVolume(stats.volume + step)
        osd.show(qsTr("Volume %1").arg(fmt.percent(stats.volume)))
    }
    // One notch (120) is 5%; touchpads send many small steps that add up to it.
    function wheelVolume(wheel) {
        if (win.inPip) return
        wheelRest += wheel.angleDelta.y
        const notches = Math.trunc(wheelRest / 120)
        if (notches === 0) return
        wheelRest -= notches * 120
        changeVolume(0.05 * notches)
    }
    function toggleMute() {
        player.muted = !player.muted
        osd.show(player.muted ? qsTr("Muted") : qsTr("Sound on"))
    }
    function setSpeed(x) {
        stats.speed = x
        player.speed = stats.speed
        holdFast = false
        osd.show(qsTr("Speed %1").arg(stats.speedLabel(stats.speed)))
    }
    function stepSpeed(direction) { setSpeed(stats.stepSpeed(stats.speed, direction)) }
    function setAspect(mode) {
        stats.aspect = mode
        player.aspectMode = stats.aspect
        osd.show(stats.aspectLabel(stats.aspect))
    }
    function frameStep(forward) {
        if (forward) player.frameStep()
        else player.frameBackStep()
        osd.show(forward ? qsTr("Next frame") : qsTr("Previous frame"))
    }
    function shiftSubtitles(ms) {
        subtitleDelayMs = ms === 0 ? 0 : subtitleDelayMs + ms
        player.subtitleDelay = subtitleDelayMs
        osd.show(qsTr("Subtitle delay %1").arg(stats.delayLabel(subtitleDelayMs)))
    }
    function scaleSubtitles(step) {
        stats.subtitleScale = step === 0 ? 1.0 : Math.round((stats.subtitleScale + step) * 10) / 10
        player.subtitleScale = stats.subtitleScale
        osd.show(qsTr("Subtitle size %1").arg(fmt.percent(stats.subtitleScale)))
    }
    function cycleAudio() {
        const tracks = player.audioTracks
        if (tracks.length < 2) return
        const at = tracks.findIndex(t => t.id === player.audioId)
        const next = tracks[(at + 1) % tracks.length]
        chooseAudio(next.id)
        osd.show(qsTr("Audio: %1").arg(next.label))
    }
    function chooseAudio(id) {
        player.audioId = id
        rememberAudio(id)
    }
    // Keep the audio / subtitle pick for the next episode of this torrent (Android TrackPrefs).
    // Takes the chosen id: player.audioId / subtitleId only follow once mpv reports back,
    // so reading them right after a set would save the previous track.
    function rememberAudio(id) {
        audioPicked = true
        if (!torrentKey) return
        const t = player.audioTracks.find(x => x.id === id)
        if (!t) return
        trackPrefs.save(torrentKey, "audio", false, t.lang || "", t.title || "", !!t.external)
    }
    function rememberSubtitle(id) {
        subtitlePicked = true
        if (!torrentKey) return
        if (id < 0) {
            trackPrefs.save(torrentKey, "sub", true, "", "", false)
            return
        }
        const t = player.subtitleTracks.find(x => x.id === id)
        if (!t) return
        trackPrefs.save(torrentKey, "sub", false, t.lang || "", t.title || "", !!t.external)
    }
    // Saved picks apply until the viewer picks by hand in this episode; after that a later
    // tracksChanged (an added subtitle file) must not undo the pick or a download in flight.
    property bool audioPicked: false
    property bool subtitlePicked: false
    function applyTrackPrefs() {
        if (!torrentKey || applyingTrackPrefs) return
        applyingTrackPrefs = true
        applySavedTracks()
        applyingTrackPrefs = false
    }
    function applySavedTracks() {
        if (!audioPicked) {
            const aid = trackPrefs.matchId(torrentKey, "audio", player.audioTracks)
            if (aid >= 0 && aid !== player.audioId)
                player.audioId = aid
        }
        if (subtitlePicked || pendingSubtitle.running) return
        const sid = trackPrefs.matchId(torrentKey, "sub", player.subtitleTracks)
        if (sid === -1) {
            if (player.subtitleId >= 0) {
                subtitleChoice = -1
                subtitleLabel = ""
                player.subtitleId = -1
            }
        } else if (sid >= 0 && sid !== player.subtitleId) {
            subtitleChoice = -1
            subtitleLabel = ""
            player.subtitleId = sid
        }
    }
    property bool applyingTrackPrefs: false
    function chapterStep(direction) {
        const chapters = player.chapters
        if (chapters.length === 0) return
        const now = pendingSeekMs >= 0 ? pendingSeekMs : player.position
        const target = direction > 0 ? stats.chapterAt(chapters, now) + 1 : stats.previousChapter(chapters, now)
        if (target >= chapters.length) return
        seekTo(target < 0 ? 0 : chapters[target].time)
        osd.show(target < 0 ? fmt.clock(0) : stats.chapterTitle(chapters, target))
    }
    function openInMpv() {
        if (library.openInMpv(page.media.url, player.position, page.pageTitle))
            player.paused = true
        else
            win.toast(qsTr("mpv is not installed"))
    }
    // Opens the same file again in a fresh player, at the place it had.
    function retry() {
        if (switching) return
        switching = true
        library.play(torrentKey, media.fileIndex)
        switchReset.restart()
    }
    function openPanel(kind) {
        showControls()
        panel.toggle(kind)
    }
    // An external subtitle mpv already has is selected again, not added twice.
    function selectExternal(path, label) {
        const known = player.subtitleTracks.find(t => t.external && t.externalFilename === path)
        if (known) player.subtitleId = known.id
        else player.addSubtitle(path, label)
    }
    function loadSubtitleFile(path) {
        pendingSubtitle.stop()
        subtitleChoice = -2
        subtitleLabel = decodeURIComponent(path.split("/").pop())
        subtitlePicked = true
        selectExternal(path, subtitleLabel)
        trackPrefs.save(torrentKey, "sub", false, "", subtitleLabel, true)
        osd.show(subtitleLabel)
    }
    function chooseTorrentSubtitle(sub) {
        pendingSubtitle.stop()
        subtitleChoice = sub.index
        subtitleLabel = sub.label
        subtitlePicked = true
        const path = sub.ready ? sub.path : library.finishedFilePath(torrentKey, sub.index)
        if (path !== "") {
            selectExternal(path, sub.label)
            // Prefer this external file on later episodes (match by title once mpv lists it).
            trackPrefs.save(torrentKey, "sub", false, "", sub.label || "", true)
        } else {
            // Not downloaded yet: fetch it (it's small) and load it when it lands.
            library.setFileSelected(torrentKey, sub.index, true)
            player.subtitleId = -1
            pendingSubtitle.restart()
            osd.show(qsTr("Downloading %1…").arg(sub.label))
        }
    }
    function chooseEmbedded(track) {
        pendingSubtitle.stop()
        subtitleChoice = -1
        subtitleLabel = ""
        player.subtitleId = track.id
        rememberSubtitle(track.id)
    }
    function subtitlesOff() {
        pendingSubtitle.stop()
        subtitleChoice = -1
        subtitleLabel = ""
        player.subtitleId = -1
        rememberSubtitle(-1)
    }
    function currentSubtitleName() {
        if (subtitleChoice !== -1) return subtitleLabel
        const t = player.subtitleTracks.find(t => t.id === player.subtitleId)
        return t ? t.label : ""
    }
    function cycleSubtitles() {
        // Off → each torrent subtitle → each embedded track → off.
        const list = media.subtitles || []
        let order = [{ kind: "off" }]
        for (const s of list) order.push({ kind: "file", sub: s })
        for (const t of embeddedSubtitles) order.push({ kind: "track", track: t })
        let current = 0
        for (let i = 0; i < order.length; ++i) {
            const o = order[i]
            if ((o.kind === "file" && o.sub.index === subtitleChoice) ||
                (o.kind === "track" && subtitleChoice === -1 && o.track.id === player.subtitleId))
                current = i
        }
        const next = order[(current + 1) % order.length]
        if (next.kind === "off") { subtitlesOff(); osd.show(qsTr("Subtitles off")) }
        else if (next.kind === "file") { chooseTorrentSubtitle(next.sub); osd.show(next.sub.label) }
        else { chooseEmbedded(next.track); osd.show(next.track.label) }
    }
    // Another episode in this player (Android switchTo / Stremio side drawer / YouTube playlist).
    // library.play → Main.adoptMedia keeps this page so the episode rail stays put.
    function switchEpisode(pos) {
        if (pos < 0 || pos >= playlist.length || switching) return
        if (playlist[pos].index === media.fileIndex) return
        upNext = -1
        switching = true
        osd.show(playlist[pos].title)
        library.play(torrentKey, playlist[pos].index)
        switchReset.restart()
    }
    // Same player shell, new episode — like Android switchTo and Stremio's in-player jump.
    function adoptMedia(next) {
        if (!next || !next.url) return
        if (!left_ && torrentKey) {
            const opened = player.loaded && player.duration > 0
            const at = !opened ? (media.startMs || 0) : pendingSeekMs >= 0 ? pendingSeekMs : player.position
            const nearEnd = opened && (player.eof || at > player.duration * 0.95)
            library.savePosition(torrentKey, media.fileIndex, nearEnd ? player.duration : at,
                                 player.duration > 0 ? player.duration : -1)
        }
        endHandled = false
        upNext = -1
        switching = false
        clearPendingSeek()
        thumbnailTaken = false
        subtitleChoice = -1
        subtitleLabel = ""
        pendingSubtitle.stop()
        audioPicked = false
        subtitlePicked = false
        // Bindings on MpvPlayer pick up url and startMs; loadfile is queued after.
        media = next
        showControls()
        Qt.callLater(() => { if (episodesOpen) episodeList.revealCurrent() })
    }
    function nextEpisode() { if (hasNext) switchEpisode(playlistPos + 1) }
    function previousEpisode() { if (hasPrevious) switchEpisode(playlistPos - 1) }
    // End of an episode: kept as watched, then the Up next card, or close after the last one.
    function onEpisodeEnd() {
        if (endHandled || player.duration <= 0) return
        endHandled = true
        if (!hasNext) {
            page.StackView.view.pop()
            return
        }
        upNextLeft = Math.max(1, media.playNextCountdownSeconds || 5)
        upNext = playlistPos + 1
    }
    function leave() {
        if (left_) return
        left_ = true
        closeMenus()
        // Near the end counts as watched: the full length is saved, which the library keeps
        // as place 0 and marks watched, so Continue moves on to the next episode.
        // Closed before the file opened (or a quick episode switch): keep the place it had,
        // not 0. A seek still on its way counts as where the viewer is.
        const opened = player.loaded && player.duration > 0
        const at = !opened ? (media.startMs || 0) : pendingSeekMs >= 0 ? pendingSeekMs : player.position
        const nearEnd = opened && (player.eof || at > player.duration * 0.95)
        library.savePosition(torrentKey, media.fileIndex, nearEnd ? player.duration : at,
                             player.duration > 0 ? player.duration : -1)
        player.stop()
        // The next episode replaces this page: it keeps full screen and PiP as they are.
        if (switching) return
        if (pipWindow && win.inPip)
            pipWindow.leave()
        if (win.visibility === Window.FullScreen)
            win.showNormal()
    }

    StackView.onRemoved: leave()
    Component.onDestruction: {
        leave()
        idleInhibit.release("player-page")
    }
    onActiveChanged: if (active) keyCatcher.forceActiveFocus()
    onMediaChanged: clearPendingSeek()
    onWaitingChanged: {
        if (waiting) waitingDelay.restart()
        else { waitingDelay.stop(); showWaiting = false }
    }
    Timer { id: waitingDelay; interval: 350; onTriggered: page.showWaiting = page.waiting }
    Component.onCompleted: if (waiting) waitingDelay.restart()
    // Hover intent: the pointer has to rest on the edge a moment, so passing by on the
    // way to another window, a screen edge or a scroll bar opens nothing.
    Timer {
        id: episodePeekDelay
        interval: 180
        onTriggered: if (episodeEdgeHover.hovered) page.peekEpisodes()
    }
    // Grace after leaving the edge / card: a slip off the card does not snap it shut.
    Timer {
        id: episodeHideTimer
        interval: 450
        onTriggered: page.hideEpisodesPeek()
    }

    readonly property var engineHandle: engine
    PlaybackControl {
        id: playback
        engine: page.engineHandle
        media: page.media
        durationMs: player.duration
    }

    MpvPlayer {
        id: player
        anchors.fill: parent
        startMs: (page.media.startMs || 0) > 5000 ? page.media.startMs : 0
        source: page.media.url || ""
        // What the last video left: volume, subtitle size and picture shape (saved), speed (this run).
        Component.onCompleted: {
            volume = stats.volume
            subtitleScale = stats.subtitleScale
            aspectMode = stats.aspect
            speed = stats.speed
            page.syncIdleInhibit()
        }
        onFileLoaded: {
            if (startMs > 0) osd.show(qsTr("Resumed at %1").arg(fmt.clock(startMs)))
            page.applyTrackPrefs()
        }
        onTracksChanged: page.applyTrackPrefs()
        onScreenshotSaved: (path, ok) => { if (!ok) page.thumbnailTaken = false }
        onNotice: (text) => win.toast(text)
        onEofChanged: {
            if (eof) page.onEpisodeEnd()
            else { page.endHandled = false; page.upNext = -1 }
            page.syncIdleInhibit()
        }
        onPausedChanged: page.syncIdleInhibit()
        onSourceChanged: page.syncIdleInhibit()
    }
    // Playing: inhibit idle (no screen-off / screensaver). Paused or ended: release
    // so Omarchy can blank the panel and run the screensaver (OLED burn-in).
    function syncIdleInhibit() {
        if (idleInhibit.shouldHold(!!player.source, player.paused, player.eof))
            idleInhibit.hold("player-page")
        else
            idleInhibit.release("player-page")
    }
    PlayerStats { id: stats }
    // Play next on: the card counts down, then the next episode plays.
    Timer {
        interval: 1000
        repeat: true
        running: page.upNext >= 0 && page.playNext
        onTriggered: {
            page.upNextLeft -= 1
            if (page.upNextLeft <= 0) page.switchEpisode(page.upNext)
        }
    }
    // library.play gave nothing (an error message instead): allow another try.
    Timer { id: switchReset; interval: 10000; onTriggered: page.switching = false }
    // Drop the held seek target if mpv never reaches it (same 4 s as Android).
    Timer {
        id: pendingSeekClear
        interval: 4000
        onTriggered: page.clearPendingSeek()
    }
    Connections {
        target: player
        function onPositionChanged() { page.maybeClearPendingSeek() }
        function onBufferingChanged() { page.maybeClearPendingSeek() }
    }

    // A frame for the home card, once real picture is on screen.
    Timer {
        interval: 8000
        running: !player.paused && !player.buffering && player.loaded && !page.thumbnailTaken && !page.torrent.thumbnail
        onTriggered: { page.thumbnailTaken = true; player.screenshotTo(library.thumbnailPath(page.torrentKey)) }
    }
    Timer {
        id: pendingSubtitle
        interval: 1000
        repeat: true
        onTriggered: {
            const path = library.finishedFilePath(page.torrentKey, page.subtitleChoice)
            if (path !== "") {
                stop()
                page.selectExternal(path, page.subtitleLabel)
                trackPrefs.save(page.torrentKey, "sub", false, "", page.subtitleLabel || "", true)
            }
        }
    }

    // Keys: Right is here, not a Shortcut, because holding it plays at 2x until it is let go.
    // Backspace resets a changed speed (as in mpv); at normal speed it stays Back.
    // Esc closes an open panel first.
    Item {
        id: keyCatcher
        focus: true
        Component.onCompleted: forceActiveFocus()
        Keys.onShortcutOverride: (event) => {
            event.accepted = page.active && event.modifiers === Qt.NoModifier
                             && ((event.key === Qt.Key_Backspace && Math.abs(stats.speed - 1) > 0.001)
                                 || (event.key === Qt.Key_Escape && (panel.open || page.episodesOpen)))
        }
        Keys.onPressed: (event) => {
            if (!page.active) return
            if (event.key === Qt.Key_Escape && panel.open) {
                event.accepted = true
                panel.close()
                return
            }
            if (event.key === Qt.Key_Escape && page.episodesOpen) {
                event.accepted = true
                page.closeEpisodes()
                return
            }
            if (event.key === Qt.Key_Backspace && event.modifiers === Qt.NoModifier) {
                event.accepted = true
                page.setSpeed(1.0)
                return
            }
            if (event.key !== Qt.Key_Right || event.modifiers !== Qt.NoModifier) return
            event.accepted = true
            if (event.isAutoRepeat && !page.holdFast) {
                page.holdFast = true
                player.speed = 2.0
            }
        }
        Keys.onReleased: (event) => {
            if (event.key !== Qt.Key_Right || event.modifiers !== Qt.NoModifier || !page.active) return
            event.accepted = true
            if (event.isAutoRepeat) return
            if (page.holdFast) { page.holdFast = false; player.speed = stats.speed }
            else page.seekBy(10000)
        }
    }

    // Subtitle files dropped on the video load as subtitles.
    DropArea {
        anchors.fill: parent
        keys: ["text/uri-list"]
        onEntered: (drag) => { drag.accepted = drag.hasUrls && /\.(srt|vtt|ass|ssa|sub)$/i.test(drag.urls[0].toString()) }
        onDropped: (drop) => {
            if (drop.hasUrls) page.loadSubtitleFile(drop.urls[0].toString())
            drop.accept()
        }
    }

    // ---------------------------------------------------------------- the video's mouse

    MouseArea {
        id: videoMouse
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.LeftButton | Qt.RightButton
        cursorShape: win.inPip ? (pressed ? Qt.SizeAllCursor : Qt.ArrowCursor)
                               : (page.controlsVisible || page.menuOpen ? Qt.ArrowCursor : Qt.BlankCursor)
        property point pressAt
        property bool moved: false
        property bool dismissed: false   // the last click only closed the panel
        onPositionChanged: (mouse) => {
            // PiP: drag the little window around.
            if (win.inPip && pressed && !moved
                    && Math.abs(mouse.x - pressAt.x) + Math.abs(mouse.y - pressAt.y) > 6) {
                moved = true
                win.startSystemMove()
                return
            }
            page.showControls()
        }
        onExited: if (!win.inPip) hideTimer.restart()
        onPressed: (mouse) => {
            pressAt = Qt.point(mouse.x, mouse.y)
            moved = false
            keyCatcher.forceActiveFocus()
            if (mouse.button === Qt.RightButton) {
                panel.close()
                playerMenu.popup()
                page.showControls()
            }
        }
        onClicked: (mouse) => {
            if (mouse.button !== Qt.LeftButton || moved) return
            dismissed = panel.open
            if (dismissed) panel.close()
            else page.togglePlay()
        }
        onDoubleClicked: (mouse) => {
            if (mouse.button !== Qt.LeftButton || dismissed) return
            // The first click paused; the second puts it back.
            page.togglePlay()
            if (win.inPip) page.togglePip()
            else page.toggleFullScreen()
        }
        onWheel: (wheel) => page.wheelVolume(wheel)
    }
    Timer {
        id: hideTimer
        interval: 3000
        running: true
        // Android keeps the controls up while paused.
        onTriggered: if (!page.menuOpen && !seekBar.dragging && !controlsHover.hovered && !topHover.hovered && !episodeHover.hovered && !episodeEdgeHover.hovered && !player.paused) page.controlsVisible = false
    }
    // Paused and playing again: count down from there.
    Connections {
        target: player
        function onPausedChanged() { if (!player.paused) hideTimer.restart(); else page.controlsVisible = !win.inPip }
    }

    // ---------------------------------------------------------------- overlays

    // Before the first picture there is nothing to cover: say what is happening in the middle.
    Column {
        anchors.centerIn: parent
        visible: page.showWaiting && !player.loaded
        spacing: 12
        BusyIndicator {
            anchors.horizontalCenter: parent.horizontalCenter
            width: page.tiny ? 32 : 44
            height: width
            running: visible
        }
        Label {
            anchors.horizontalCenter: parent.horizontalCenter
            visible: !win.inPip
            text: page.waitingTitle
            color: win.textColor
            font.pixelSize: 15
            font.weight: Font.DemiBold
        }
        Label {
            anchors.horizontalCenter: parent.horizontalCenter
            visible: text !== "" && !win.inPip
            width: Math.min(implicitWidth, page.width - 32)
            horizontalAlignment: Text.AlignHCenter
            wrapMode: Text.Wrap
            text: page.waitingDetail
            color: win.muted
            font.pixelSize: 12
        }
    }

    // Everything short that sits over the picture, stacked under the title so nothing overlaps:
    // the speed pill, what the player is waiting for, and messages (seek steps, volume, subtitles).
    Column {
        id: notes
        anchors { top: parent.top; horizontalCenter: parent.horizontalCenter; topMargin: win.inPip ? 6 : page.controlsVisible ? topBar.height + 4 : 16 }
        z: 2
        spacing: 8

        // 2x while Right is held, or the chosen speed (click for normal), as Android's.
        Rectangle {
            anchors.horizontalCenter: parent.horizontalCenter
            visible: !win.inPip && (page.holdFast || (Math.abs(stats.speed - 1) > 0.001 && !page.controlsVisible))
            width: fastRow.implicitWidth + 24
            height: 32
            radius: win.radius
            color: Qt.alpha(win.surface, 0.85)
            Row {
                id: fastRow
                anchors.centerIn: parent
                spacing: 6
                Label { text: page.holdFast ? stats.speedLabel(2) : stats.speedLabel(stats.speed); color: win.textColor; font.pixelSize: 14; font.weight: Font.DemiBold }
                AppIcon { anchors.verticalCenter: parent.verticalCenter; name: page.holdFast ? "fastForward" : "close"; size: 16; width: 16; height: 16; color: page.holdFast ? win.textColor : win.muted }
            }
            MouseArea {
                anchors.fill: parent
                enabled: !page.holdFast
                cursorShape: Qt.PointingHandCursor
                onClicked: page.setSpeed(1.0)
            }
            ToolTip.text: qsTr("Normal speed (Backspace)")
            ToolTip.visible: speedHover.hovered && !page.holdFast
            ToolTip.delay: 600
            HoverHandler { id: speedHover }
        }

        // Waiting with a picture on screen: one line at the top edge, not over the middle.
        Rectangle {
            anchors.horizontalCenter: parent.horizontalCenter
            visible: page.showWaiting && player.loaded
            width: waitingRow.implicitWidth + (win.inPip ? 12 : 24)
            height: win.inPip ? 28 : 36
            radius: win.radius
            color: Qt.alpha(win.surface, 0.85)
            RowLayout {
                id: waitingRow
                anchors.centerIn: parent
                spacing: 8
                BusyIndicator { Layout.preferredWidth: 20; Layout.preferredHeight: 20; padding: 0; running: visible }
                Label { visible: !win.inPip; text: page.waitingTitle; color: win.textColor; font.pixelSize: 14; font.features: { "tnum": 1 } }
                Label {
                    visible: text !== "" && !win.inPip
                    Layout.maximumWidth: Math.max(80, page.width - 220)
                    text: page.waitingDetail
                    color: win.muted
                    font.pixelSize: 12
                    font.features: { "tnum": 1 }
                    elide: Text.ElideRight
                }
            }
        }

        Rectangle {
            id: osd
            function show(text) { osdLabel.text = text; opacity = 1; osdTimer.restart() }
            anchors.horizontalCenter: parent.horizontalCenter
            width: Math.min(osdLabel.implicitWidth + 32, page.width - 24)
            height: 36
            radius: win.radius
            color: Qt.alpha(win.surface, 0.85)
            opacity: 0
            visible: opacity > 0 && !win.inPip
            Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 150 } }
            Label {
                id: osdLabel
                anchors.centerIn: parent
                width: Math.min(implicitWidth, osd.width - 24)
                elide: Text.ElideRight
                color: win.textColor
                font.pixelSize: 15
                font.weight: Font.DemiBold
                font.features: { "tnum": 1 }
            }
            Timer { id: osdTimer; interval: 1200; onTriggered: osd.opacity = 0 }
        }
    }

    // It didn't play: what happened, one thing to do about it, and the way out.
    Rectangle {
        id: errorBox
        anchors.centerIn: parent
        visible: player.errorString !== ""
        z: 3
        width: Math.min(440, parent.width - 32)
        height: Math.min(errorColumn.implicitHeight + 48, parent.height - 16)
        radius: win.radius
        color: win.surface
        clip: true
        MouseArea { anchors.fill: parent; hoverEnabled: true }
        ColumnLayout {
            id: errorColumn
            anchors { left: parent.left; right: parent.right; top: parent.top; margins: page.tiny ? 16 : 24 }
            spacing: 8
            Label {
                Layout.fillWidth: true
                text: page.loadFailed ? qsTr("The video didn't open") : qsTr("The built-in player can't play this file")
                color: win.textColor
                font.pixelSize: 15
                font.weight: Font.DemiBold
                wrapMode: Text.Wrap
            }
            Label {
                Layout.fillWidth: true
                text: engine.error !== "" ? engine.error
                      : page.loadFailed ? qsTr("Its first part may not have arrived yet, or the peers that have it left.")
                                        : qsTr("It may be damaged or in a format this player doesn't know. mpv can often still play it.")
                color: win.muted
                font.pixelSize: 14
                wrapMode: Text.Wrap
            }
            Label {
                Layout.fillWidth: true
                visible: page.height >= 320
                text: qsTr("Details: %1").arg(player.errorString)
                color: win.muted
                font.pixelSize: 12
                wrapMode: Text.Wrap
            }
            Flow {
                Layout.fillWidth: true
                Layout.topMargin: 8
                spacing: 8
                AccentButton {
                    text: page.loadFailed ? qsTr("Try again") : qsTr("Open in mpv")
                    onClicked: page.loadFailed ? page.retry() : page.openInMpv()
                }
                Button { text: page.loadFailed ? qsTr("Open in mpv") : qsTr("Try again"); flat: true; onClicked: page.loadFailed ? page.openInMpv() : page.retry() }
                Button { text: qsTr("Back"); flat: true; onClicked: page.StackView.view.pop() }
            }
        }
    }

    // Info panel (I): Android's stats line, the file's progress and a compact piece map.
    Rectangle {
        id: infoPanel
        anchors { left: parent.left; top: parent.top; leftMargin: 16; topMargin: page.tiny ? 48 : 72 }
        visible: stats.shown && !win.inPip
        z: 1
        width: Math.min(340, page.width - 32)
        height: infoColumn.implicitHeight + 24
        radius: win.radius
        color: Qt.alpha(win.surface, 0.88)
        ColumnLayout {
            id: infoColumn
            anchors { left: parent.left; right: parent.right; top: parent.top; margins: 12 }
            spacing: 4
            Label {
                Layout.fillWidth: true
                text: stats.line(page.media.directPlay === true,
                                 page.playingFile.progress !== undefined ? page.playingFile.progress : -1,
                                 playback.peers, playback.downloadSpeed)
                color: win.textColor
                font.pixelSize: 12
                wrapMode: Text.Wrap
            }
            Label {
                Layout.fillWidth: true
                visible: text !== ""
                text: stats.buffered(player.position, player.cacheEndMs)
                color: win.muted
                font.pixelSize: 12
            }
            Label {
                Layout.fillWidth: true
                visible: text !== ""
                text: stats.fileLine(page.playingFile.progress !== undefined ? page.playingFile.progress : -1,
                                     page.playingFile.length || 0, page.torrent.uploadSpeed || 0)
                color: win.muted
                font.pixelSize: 12
            }
            Label {
                Layout.topMargin: 4
                visible: playerPieces.hasMap && !page.tiny
                text: (page.media.directPlay ? qsTr("RAM pieces") : qsTr("Pieces")) + " · " + (playerPieces.summary.titlePrimary || "")
                color: win.muted
                font.pixelSize: 12
            }
            PieceGrid {
                id: playerPieces
                visible: !page.tiny
                Layout.fillWidth: true
                Layout.preferredHeight: implicitHeight
                engine: page.engineHandle
                torrentId: page.media.engineId || ""
                active: stats.shown && page.active
                frozen: page.torrent.paused === true
                memoryBuffer: page.media.directPlay === true
                doneColor: theme.accent
                outlineColor: win.muted
                onSurfaceColor: win.textColor
            }
            Label {
                Layout.fillWidth: true
                visible: text !== "" && !page.tiny
                text: playerPieces.summary.bufferLine || ""
                color: win.muted
                font.pixelSize: 12
            }
        }
    }

    // Up next: the following episode starts after the countdown (Play next on); Cancel stays here.
    Rectangle {
        id: upNextCard
        anchors {
            right: parent.right; bottom: parent.bottom
            rightMargin: (page.tiny ? 8 : 16) + page.episodeDock
            bottomMargin: page.controlsVisible ? bottomBar.height + 8 : page.tiny ? 8 : 16
        }
        visible: page.upNext >= 0 && !win.inPip
        width: Math.min(page.width - 16, 340)
        height: upNextColumn.implicitHeight + 32
        radius: win.radius
        color: win.surface
        z: 2
        MouseArea { anchors.fill: parent; hoverEnabled: true }
        ColumnLayout {
            id: upNextColumn
            anchors { left: parent.left; right: parent.right; top: parent.top; margins: 16 }
            spacing: 4
            Label {
                Layout.fillWidth: true
                text: page.playNext ? qsTr("Up next in %1").arg(page.upNextLeft) : qsTr("Up next")
                color: win.muted
                font.pixelSize: 12
                font.features: { "tnum": 1 }
            }
            Label {
                Layout.fillWidth: true
                text: page.upNext >= 0 && page.playlist[page.upNext] ? page.playlist[page.upNext].title : ""
                color: win.textColor
                font.pixelSize: 15
                font.weight: Font.DemiBold
                wrapMode: Text.Wrap
                maximumLineCount: 2
                elide: Text.ElideRight
            }
            // The countdown, running out.
            Rectangle {
                Layout.fillWidth: true
                Layout.topMargin: 8
                visible: page.playNext
                implicitHeight: 3
                radius: 1.5
                color: win.surfaceHigh
                Rectangle {
                    anchors.left: parent.left
                    height: parent.height
                    radius: parent.radius
                    color: theme.accent
                    width: parent.width * Math.max(0, Math.min(1, page.upNextLeft / Math.max(1, page.media.playNextCountdownSeconds || 5)))
                    Behavior on width { enabled: !settings.reducedEffects; NumberAnimation { duration: 180 } }
                }
            }
            RowLayout {
                Layout.alignment: Qt.AlignRight
                Layout.topMargin: 4
                spacing: 8
                Button { text: qsTr("Cancel"); flat: true; focusPolicy: Qt.NoFocus; onClicked: { page.upNext = -1; page.showControls() } }
                AccentButton { text: qsTr("Play now"); focusPolicy: Qt.NoFocus; onClicked: page.switchEpisode(page.upNext) }
            }
        }
    }

    // ---------------------------------------------------------------- PiP overlay

    // In PiP: a thin progress line, and on hover play/pause, back to the app and close.
    HoverHandler { id: pipHover; enabled: win.inPip }
    Rectangle {
        anchors { left: parent.left; bottom: parent.bottom }
        visible: win.inPip && player.duration > 0
        height: 3
        width: Math.min(1, page.displayMs / Math.max(1, player.duration)) * parent.width
        color: theme.accent
        z: 3
    }
    Item {
        anchors.fill: parent
        visible: win.inPip && (pipHover.hovered || player.paused)
        z: 3
        Rectangle { anchors.fill: parent; color: Qt.rgba(0, 0, 0, 0.35) }
        PlayerButton {
            anchors.centerIn: parent
            visible: !page.showWaiting || player.loaded
            iconName: player.paused ? "play" : "pause"
            implicitHeight: 56
            iconSize: 40
            tip: player.paused ? qsTr("Play") : qsTr("Pause")
            onClicked: page.togglePlay()
        }
        Row {
            anchors { top: parent.top; right: parent.right; margins: 4 }
            PlayerButton { iconName: "expand"; implicitHeight: 32; iconSize: 20; tip: qsTr("Back to the app (P)"); onClicked: page.togglePip() }
            PlayerButton { iconName: "close"; implicitHeight: 32; iconSize: 20; tip: qsTr("Stop"); onClicked: page.StackView.view.pop() }
        }
    }

    // ---------------------------------------------------------------- top bar

    component Fade: Rectangle {
        opacity: page.controlsVisible && !win.inPip ? 1 : 0
        visible: opacity > 0
        Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 160 } }
    }
    // The gradients reach further than the bars; the picture under them still takes clicks.
    Fade {
        anchors { left: parent.left; right: parent.right; top: parent.top }
        height: topBar.height * 1.6
        gradient: Gradient {
            GradientStop { position: 0; color: Qt.rgba(0, 0, 0, 0.6) }
            GradientStop { position: 0.5; color: Qt.rgba(0, 0, 0, 0.25) }
            GradientStop { position: 1; color: "transparent" }
        }
    }
    Fade {
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
        height: Math.min(page.height * 0.6, bottomBar.height * 2)
        gradient: Gradient {
            GradientStop { position: 0; color: "transparent" }
            GradientStop { position: 0.5; color: Qt.rgba(0, 0, 0, 0.4) }
            GradientStop { position: 1; color: Qt.rgba(0, 0, 0, 0.8) }
        }
    }

    Fade {
        id: topBar
        anchors { left: parent.left; right: parent.right; top: parent.top; rightMargin: page.episodeDock }
        z: 2
        height: page.tiny ? 44 : 60
        color: "transparent"
        HoverHandler { id: topHover; onHoveredChanged: if (!hovered) hideTimer.restart() }
        // Clicks between the buttons don't reach the video (no pause by a near miss); the wheel is volume.
        MouseArea {
            anchors.fill: parent
            onPressed: page.showControls()
            onWheel: (wheel) => page.wheelVolume(wheel)
        }
        RowLayout {
            anchors { fill: parent; leftMargin: page.tiny ? 4 : 12; rightMargin: page.tiny ? 12 : 24 }
            spacing: 8
            PlayerButton { iconName: "back"; tip: qsTr("Back (Esc)"); onClicked: page.StackView.view.pop() }
            Label {
                Layout.fillWidth: true
                text: page.playlist.length > 1 && page.media.episode ? page.media.episode : page.pageTitle
                color: "white"
                elide: Text.ElideMiddle
                font.pixelSize: page.tiny ? 14 : 15
                font.weight: Font.DemiBold
            }
            Label {
                visible: (page.torrent.progress || 0) < 1 && !page.tiny
                text: qsTr("%1 downloaded · %2").arg(fmt.percent(page.torrent.progress || 0)).arg(fmt.speed(page.torrent.downloadSpeed || 0))
                color: Qt.rgba(1, 1, 1, 0.7)
                font.pixelSize: 12
                font.features: { "tnum": 1 }
            }
            PlayerButton {
                visible: page.canShowEpisodes
                iconName: "playlist"
                tip: page.episodesPinned ? qsTr("Hide episodes (E)") : qsTr("Episodes (E)")
                active: page.episodesOpen
                onClicked: page.toggleEpisodes()
            }
        }
    }

    // Right-edge hit zone for the peek: invisible, and only between the bars, so the
    // corners stay free for Back / Episodes above and full screen / volume below.
    Item {
        id: episodeEdge
        anchors {
            top: parent.top; bottom: parent.bottom; right: parent.right
            topMargin: topBar.height; bottomMargin: bottomBar.height
        }
        width: page.canPeekEpisodes && !page.episodesOpen ? page.episodeEdgeWidth : 0
        visible: width > 0
        z: 3
        HoverHandler {
            id: episodeEdgeHover
            onHoveredChanged: {
                if (hovered) episodePeekDelay.restart()
                else page.scheduleHideEpisodesPeek()
            }
        }
    }

    // Episodes while playing: pick one to switch in place (Main.adoptMedia).
    // Peek: a card floating between the bars. Pinned: docked full height, controls pushed aside.
    Rectangle {
        id: episodeRail
        readonly property real inset: (1 - page.episodeDocked) * 10
        anchors {
            top: parent.top; bottom: parent.bottom; right: parent.right
            topMargin: (1 - page.episodeDocked) * (topBar.height + 4)
            bottomMargin: (1 - page.episodeDocked) * (bottomBar.height + 4)
            rightMargin: inset
        }
        width: page.episodeRailWidth
        visible: page.episodeReveal > 0
        enabled: page.episodesOpen
        opacity: Math.min(1, page.episodeReveal * 1.4)
        transform: Translate { x: (1 - page.episodeReveal) * (episodeRail.width + episodeRail.inset) }
        z: 3
        radius: (1 - page.episodeDocked) * 12
        color: Qt.rgba(0.06, 0.06, 0.07, 0.92)
        border.width: page.episodesPinned ? 0 : 1
        border.color: Qt.rgba(1, 1, 1, 0.08)
        clip: true
        // Pinned: a hairline where the panel meets the picture.
        Rectangle {
            anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
            width: 1
            visible: page.episodesPinned
            color: Qt.rgba(1, 1, 1, 0.08)
        }
        HoverHandler {
            id: episodeHover
            onHoveredChanged: {
                if (hovered) {
                    episodeHideTimer.stop()
                    page.showControls()
                } else {
                    hideTimer.restart()
                    page.scheduleHideEpisodesPeek()
                }
            }
        }
        // Clicks and the wheel on the card stay on the card (no pause, no volume change).
        MouseArea {
            anchors.fill: parent
            acceptedButtons: Qt.LeftButton | Qt.RightButton
            onWheel: (wheel) => wheel.accepted = true
        }

        ColumnLayout {
            anchors.fill: parent
            spacing: 0

            // Header: what this is, where we are in the run, pin / close.
            RowLayout {
                Layout.fillWidth: true
                Layout.preferredHeight: 56
                Layout.leftMargin: 16
                Layout.rightMargin: 8
                spacing: 4
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 1
                    Label {
                        Layout.fillWidth: true
                        text: qsTr("Episodes")
                        color: "white"
                        font.pixelSize: 15
                        font.weight: Font.DemiBold
                    }
                    Label {
                        Layout.fillWidth: true
                        text: page.playlistPos >= 0
                              ? qsTr("Playing %1 of %2").arg(page.playlistPos + 1).arg(page.playlist.length)
                              : qsTr("%n episodes", "", page.playlist.length)
                        color: Qt.rgba(1, 1, 1, 0.55)
                        font.pixelSize: 12
                        font.features: { "tnum": 1 }
                    }
                }
                PlayerButton {
                    visible: !page.episodesPinned
                    iconName: "pin"
                    tip: qsTr("Keep open (E)")
                    implicitHeight: 36
                    iconSize: 18
                    onClicked: page.toggleEpisodes()
                }
                PlayerButton {
                    iconName: "close"
                    tip: qsTr("Hide episodes (Esc)")
                    implicitHeight: 36
                    iconSize: 20
                    onClicked: page.closeEpisodes()
                }
            }
            Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Qt.rgba(1, 1, 1, 0.08) }

            ListView {
                id: episodeList
                Layout.fillWidth: true
                Layout.fillHeight: true
                clip: true
                model: page.playlist
                currentIndex: page.playlistPos
                topMargin: 6
                bottomMargin: 6
                spacing: 2
                boundsBehavior: Flickable.StopAtBounds
                highlightFollowsCurrentItem: false
                ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }
                // The library's saved place for each file of this torrent, by file index.
                readonly property var files: {
                    const byIndex = {}
                    for (const f of (page.torrent.files || [])) byIndex[f.index] = f
                    return byIndex
                }
                // Keep the playing episode in view (centred) when the list opens or the episode changes.
                function revealCurrent() {
                    if (page.playlistPos >= 0 && count > 0)
                        positionViewAtIndex(page.playlistPos, ListView.Center)
                }
                Component.onCompleted: Qt.callLater(revealCurrent)
                Connections {
                    target: page
                    function onPlaylistPosChanged() { Qt.callLater(episodeList.revealCurrent) }
                }

                delegate: ItemDelegate {
                    id: epRow
                    required property var modelData
                    required property int index
                    readonly property bool playing: index === page.playlistPos
                    readonly property var file: episodeList.files[modelData.index] || ({})
                    readonly property real durationMs: file.durationMs || 0
                    readonly property real positionMs: file.positionMs || 0
                    // As the torrent page: a saved length with place 0 (finished) or near the end.
                    readonly property bool watched: !playing && durationMs > 0
                                                    && (positionMs === 0 || positionMs >= durationMs * 0.95)
                    readonly property real watchedPart: !playing && !watched && durationMs > 0 && positionMs > 0
                                                        ? Math.min(1, positionMs / durationMs) : 0
                    readonly property real downloaded: file.progress === undefined ? 1 : file.progress
                    width: episodeList.width
                    height: 60
                    padding: 0
                    leftPadding: 20
                    rightPadding: 18
                    focusPolicy: Qt.NoFocus
                    hoverEnabled: true
                    Accessible.name: titleLabel.text + (playing ? ", " + qsTr("Playing") : watched ? ", " + qsTr("Watched") : "")
                    ToolTip.text: titleLabel.text
                    ToolTip.visible: hovered && titleLabel.truncated
                    ToolTip.delay: 700
                    onClicked: if (!playing) page.switchEpisode(index)

                    background: Item {
                        Rectangle {
                            anchors.fill: parent
                            anchors.leftMargin: 8
                            anchors.rightMargin: 8
                            radius: win.radius
                            color: epRow.playing ? Qt.rgba(1, 1, 1, 0.12)
                                 : epRow.down ? Qt.rgba(1, 1, 1, 0.14)
                                 : epRow.hovered ? Qt.rgba(1, 1, 1, 0.07) : "transparent"
                            Behavior on color { enabled: !settings.reducedEffects; ColorAnimation { duration: 110 } }
                            // Playing: an accent bar on the leading edge.
                            Rectangle {
                                visible: epRow.playing
                                anchors { left: parent.left; verticalCenter: parent.verticalCenter }
                                width: 3
                                height: parent.height - 20
                                radius: 1.5
                                color: theme.accent
                            }
                            // Partly watched: how far, along the bottom.
                            Rectangle {
                                visible: epRow.watchedPart > 0
                                anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: 12; rightMargin: 12; bottomMargin: 6 }
                                height: 2
                                radius: 1
                                color: Qt.rgba(1, 1, 1, 0.15)
                                Rectangle {
                                    width: parent.width * epRow.watchedPart
                                    height: parent.height
                                    radius: 1
                                    color: theme.accent
                                }
                            }
                        }
                    }

                    contentItem: RowLayout {
                        spacing: 12
                        // Number, or a tick once watched, or the play mark while playing.
                        Item {
                            Layout.preferredWidth: 22
                            Layout.preferredHeight: 22
                            Label {
                                anchors.centerIn: parent
                                visible: !epRow.playing && !epRow.watched
                                text: String(epRow.index + 1)
                                color: Qt.rgba(1, 1, 1, 0.5)
                                font.pixelSize: 13
                                font.features: { "tnum": 1 }
                            }
                            AppIcon {
                                anchors.centerIn: parent
                                visible: epRow.playing || epRow.watched
                                name: epRow.playing ? "play" : "ready"
                                size: epRow.playing ? 18 : 16
                                width: size
                                height: size
                                color: epRow.playing ? theme.accent : Qt.rgba(1, 1, 1, 0.4)
                            }
                        }
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 2
                            Label {
                                id: titleLabel
                                Layout.fillWidth: true
                                text: epRow.modelData.title || epRow.modelData.name || qsTr("Episode %1").arg(epRow.index + 1)
                                color: epRow.playing ? "white" : epRow.watched ? Qt.rgba(1, 1, 1, 0.6) : Qt.rgba(1, 1, 1, 0.9)
                                elide: Text.ElideRight
                                maximumLineCount: 1
                                font.pixelSize: 13
                                font.weight: epRow.playing ? Font.DemiBold : Font.Normal
                            }
                            Label {
                                Layout.fillWidth: true
                                readonly property string detail: {
                                    const parts = []
                                    if (epRow.playing) parts.push(qsTr("Playing"))
                                    else if (epRow.watched) parts.push(qsTr("Watched"))
                                    else if (epRow.watchedPart > 0)
                                        parts.push(qsTr("%1 left").arg(fmt.clock(epRow.durationMs - epRow.positionMs)))
                                    else if (epRow.durationMs > 0) parts.push(fmt.clock(epRow.durationMs))
                                    if (epRow.downloaded < 1 && !epRow.watched)
                                        parts.push(qsTr("%1 downloaded").arg(fmt.percent(epRow.downloaded)))
                                    return parts.join(" · ")
                                }
                                visible: detail !== ""
                                text: detail
                                color: epRow.playing ? theme.accent : Qt.rgba(1, 1, 1, 0.5)
                                elide: Text.ElideRight
                                font.pixelSize: 11
                                font.features: { "tnum": 1 }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- bottom bar

    component TimeLabel: Label {
        color: "white"
        font.pixelSize: page.tiny ? 12 : 13
        font.features: { "tnum": 1 }
    }

    Fade {
        id: bottomBar
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; rightMargin: page.episodeDock }
        z: 2
        height: barColumn.implicitHeight + (page.tiny ? 4 : 12)
        color: "transparent"
        HoverHandler { id: controlsHover; onHoveredChanged: if (!hovered) hideTimer.restart() }
        // Clicks between the buttons don't reach the video (no pause by a near miss); the wheel is volume.
        MouseArea {
            anchors.fill: parent
            onPressed: page.showControls()
            onWheel: (wheel) => page.wheelVolume(wheel)
        }
        ColumnLayout {
            id: barColumn
            readonly property int side: page.tiny ? 4 : 12
            anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: side; rightMargin: side; bottomMargin: page.tiny ? 2 : 8 }
            spacing: 0
            RowLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 8
                Layout.rightMargin: 8
                spacing: 12
                // Time runs left to right in every language.
                LayoutMirroring.enabled: false
                LayoutMirroring.childrenInherit: true
                TimeLabel { visible: !page.roomy; text: fmt.clock(page.displayMs) }

                // Seek bar as Android's: downloaded parts, mpv's read-ahead, and a drag that
                // seeks live over ready spots and only prefetches the others until release.
                Item {
                    id: seekBar
                    Layout.fillWidth: true
                    Layout.preferredHeight: 32
                    property bool dragging: false
                    property real originMs: 0
                    property real targetMs: 0
                    property string bubble: ""
                    property string note: ""
                    readonly property real span: Math.max(1, player.duration)
                    readonly property real hoverMs: msAt(seekArea.mouseX)
                    function msAt(x) { return Math.max(0, Math.min(1, x / width)) * player.duration }
                    function drag(x) {
                        targetMs = msAt(x)
                        const step = playback.scrub(targetMs, originMs, player.position, player.cacheEndMs, player.seeking)
                        bubble = step.label
                        note = step.note
                        if (step.action === "seek") player.seek(targetMs, false)
                        page.showControls()
                    }

                    PlayerTrack {
                        anchors.fill: parent
                        duration: player.duration
                        position: player.position
                        shownMs: page.displayMs
                        cacheEnd: player.cacheEndMs
                        ranges: playback.readyRanges
                        chapters: player.chapters
                        active: seekArea.containsMouse || seekBar.dragging
                    }
                    // Drag: Android's scrub bubble. Hover: the time (and chapter) under the mouse.
                    Rectangle {
                        id: bubbleBox
                        readonly property bool hovering: seekArea.containsMouse && !seekBar.dragging && player.duration > 0
                        readonly property real atMs: seekBar.dragging ? seekBar.targetMs : seekBar.hoverMs
                        visible: (seekBar.dragging && seekBar.bubble !== "") || hovering
                        y: -height - 2
                        x: Math.max(-8, Math.min(seekBar.width - width + 8, atMs / seekBar.span * seekBar.width - width / 2))
                        width: bubbleColumn.implicitWidth + 20
                        height: bubbleColumn.implicitHeight + 12
                        radius: win.radius
                        color: win.surface
                        Column {
                            id: bubbleColumn
                            anchors.centerIn: parent
                            Label {
                                anchors.horizontalCenter: parent.horizontalCenter
                                text: bubbleBox.hovering ? fmt.clock(bubbleBox.atMs) : seekBar.bubble
                                color: win.textColor
                                font.pixelSize: 14
                                font.weight: Font.DemiBold
                                font.features: { "tnum": 1 }
                            }
                            Label {
                                anchors.horizontalCenter: parent.horizontalCenter
                                readonly property int chapter: stats.chapterAt(player.chapters, bubbleBox.atMs)
                                visible: text !== ""
                                text: stats.chapterTitle(player.chapters, chapter)
                                color: win.muted
                                font.pixelSize: 12
                            }
                            Label { anchors.horizontalCenter: parent.horizontalCenter; visible: text !== "" && seekBar.dragging; text: seekBar.note; color: win.muted; font.pixelSize: 12 }
                        }
                    }
                    MouseArea {
                        id: seekArea
                        anchors.fill: parent
                        hoverEnabled: true
                        enabled: player.duration > 0
                        cursorShape: Qt.PointingHandCursor
                        onPressed: (mouse) => {
                            seekBar.dragging = true
                            seekBar.originMs = player.position
                            seekBar.drag(mouse.x)
                        }
                        onPositionChanged: (mouse) => { if (pressed) seekBar.drag(mouse.x); else page.showControls() }
                        onReleased: (mouse) => {
                            // Recompute from release x (a click has no move). seekTo sets
                            // pendingSeek before dragging clears so the bar does not snap
                            // back to demuxer-cache-time when the spot is not ready yet.
                            seekBar.targetMs = seekBar.msAt(mouse.x)
                            seekBar.bubble = ""
                            seekBar.note = ""
                            page.seekTo(seekBar.targetMs)
                            seekBar.dragging = false
                            keyCatcher.forceActiveFocus()
                        }
                        onCanceled: {
                            seekBar.dragging = false
                            seekBar.bubble = ""
                            seekBar.note = ""
                        }
                    }
                }
                TimeLabel { visible: !page.roomy; text: fmt.clock(player.duration); color: Qt.rgba(1, 1, 1, 0.7) }
            }
            RowLayout {
                Layout.fillWidth: true
                spacing: 0

                // Left: moving through the video, then the sound.
                RowLayout {
                    spacing: 0
                    LayoutMirroring.enabled: false
                    LayoutMirroring.childrenInherit: true
                    // A series adds Previous and Next episode on both sides of play.
                    PlayerButton {
                        visible: page.playlist.length > 1 && !page.tiny
                        enabled: page.hasPrevious
                        iconName: "previous"
                        tip: qsTr("Previous episode (Shift+N)")
                        onClicked: page.previousEpisode()
                    }
                    PlayerButton {
                        iconName: player.paused ? "play" : "pause"
                        iconSize: 30
                        tip: player.paused ? qsTr("Play (Space)") : qsTr("Pause (Space)")
                        onClicked: page.togglePlay()
                    }
                    PlayerButton {
                        visible: page.playlist.length > 1 && !page.tiny
                        enabled: page.hasNext
                        iconName: "next"
                        tip: qsTr("Next episode (N)")
                        onClicked: page.nextEpisode()
                    }
                    PlayerButton { iconName: "replay10"; tip: qsTr("Back 10 seconds (←)"); onClicked: page.seekBy(-10000) }
                    PlayerButton { iconName: "forward10"; tip: qsTr("Forward 10 seconds (→)"); onClicked: page.seekBy(10000) }
                    PlayerButton {
                        Layout.leftMargin: page.narrow ? 0 : 8
                        iconName: player.muted || player.volume === 0 ? "muted" : player.volume < 0.5 ? "volumeLow" : "volume"
                        tip: player.muted ? qsTr("Sound on (M)") : qsTr("Mute (M)")
                        onClicked: page.toggleMute()
                    }
                    Slider {
                        id: volumeSlider
                        visible: !page.tiny
                        Layout.preferredWidth: page.narrow ? 72 : 88
                        Layout.preferredHeight: 32
                        from: 0; to: 1
                        padding: 6
                        focusPolicy: Qt.NoFocus
                        value: player.muted ? 0 : player.volume
                        onMoved: page.setVolume(value)
                        background: Rectangle {
                            x: volumeSlider.leftPadding
                            y: (volumeSlider.height - height) / 2
                            width: volumeSlider.availableWidth
                            height: 3
                            radius: 1.5
                            color: Qt.rgba(1, 1, 1, 0.25)
                            Rectangle { width: volumeSlider.position * parent.width; height: parent.height; radius: parent.radius; color: "white" }
                        }
                        handle: Rectangle {
                            x: volumeSlider.leftPadding + volumeSlider.position * volumeSlider.availableWidth - width / 2
                            y: (volumeSlider.height - height) / 2
                            width: 12
                            height: 12
                            radius: 6
                            color: "white"
                        }
                        Accessible.name: qsTr("Volume")
                        ToolTip.text: fmt.percent(value)
                        ToolTip.visible: pressed
                    }
                    TimeLabel { Layout.leftMargin: 12; visible: page.roomy; text: fmt.clock(page.displayMs) }
                    TimeLabel { visible: page.roomy; text: " / " + fmt.clock(player.duration); color: Qt.rgba(1, 1, 1, 0.7) }
                }
                Label {
                    Layout.leftMargin: 12
                    visible: text !== "" && page.width >= 960
                    text: stats.buffered(player.position, player.cacheEndMs)
                    color: Qt.rgba(1, 1, 1, 0.55)
                    font.pixelSize: 12
                    font.features: { "tnum": 1 }
                }
                Label {
                    Layout.fillWidth: true
                    Layout.leftMargin: 12
                    Layout.rightMargin: 12
                    horizontalAlignment: Text.AlignRight
                    text: page.width >= 960 && player.chapters.length > 0 ? stats.chapterTitle(player.chapters, player.chapter) : ""
                    color: Qt.rgba(1, 1, 1, 0.7)
                    elide: Text.ElideRight
                    font.pixelSize: 12
                }

                // Right: Netflix-style Episodes control, then subtitles / audio / window.
                PlayerButton {
                    visible: page.canShowEpisodes && !page.tiny
                    iconName: "playlist"
                    label: page.roomy ? qsTr("Episodes") : ""
                    tip: page.episodesPinned ? qsTr("Hide episodes (E)") : qsTr("Episodes (E)")
                    active: page.episodesOpen
                    onClicked: page.toggleEpisodes()
                }
                PlayerButton {
                    iconName: "subtitles"
                    tip: page.currentSubtitleName() !== "" ? qsTr("Subtitles: %1 (C)").arg(page.currentSubtitleName()) : qsTr("Subtitles (C)")
                    active: panel.kind === "subtitles"
                    marked: page.currentSubtitleName() !== ""
                    onClicked: page.openPanel("subtitles")
                }
                PlayerButton {
                    visible: player.audioTracks.length > 0 && !page.narrow
                    iconName: "audio"
                    tip: qsTr("Audio (A)")
                    active: panel.kind === "audio"
                    onClicked: page.openPanel("audio")
                }
                PlayerButton {
                    visible: page.width >= 560 && !page.tiny
                    iconName: "speed"
                    label: Math.abs(stats.speed - 1) > 0.001 ? stats.speedLabel(stats.speed) : ""
                    tip: qsTr("Speed ([ and ])")
                    active: panel.kind === "speed"
                    onClicked: page.openPanel("speed")
                }
                PlayerButton {
                    Layout.leftMargin: 8
                    visible: !page.narrow
                    iconName: "pip"
                    tip: qsTr("Picture-in-picture (P)")
                    onClicked: page.togglePip()
                }
                PlayerButton {
                    iconName: page.fullScreen ? "fullscreenExit" : "fullscreen"
                    iconSize: 28
                    tip: page.fullScreen ? qsTr("Exit full screen (F)") : qsTr("Full screen (F)")
                    onClicked: page.toggleFullScreen()
                }
                PlayerButton {
                    iconName: "more"
                    tip: qsTr("More")
                    active: playerMenu.visible
                    onClicked: { panel.close(); playerMenu.popup(this, 0, -playerMenu.implicitHeight) }
                }
            }
        }
    }

    PlayerPanel {
        id: panel
        anchors {
            right: parent.right
            bottom: parent.bottom
            rightMargin: (page.tiny ? 8 : 16) + page.episodeDock
            bottomMargin: bottomBar.height + 4
        }
        z: 4
        page: page
        player: player
        stats: stats
        maxHeight: page.height - bottomBar.height - (page.tiny ? 8 : topBar.height + 8)
        onOpenChanged: if (!open) hideTimer.restart()
    }

    // ---------------------------------------------------------------- right-click menu

    // Everything the player can do: the More button and a right-click on the video.
    Menu {
        id: playerMenu
        Material.roundedScale: theme.radius
        Material.background: page.menuColor
        Material.elevation: 0
        popupType: page.menuPopupType
        onClosed: { keyCatcher.forceActiveFocus(); hideTimer.restart() }
        MenuItem { text: player.paused ? qsTr("Play") : qsTr("Pause"); onTriggered: page.togglePlay() }
        Menu {
            title: qsTr("Speed: %1").arg(stats.speedLabel(stats.speed))
            popupType: page.menuPopupType
            Material.roundedScale: theme.radius
            Material.background: page.menuColor
            Material.elevation: 0
            Repeater {
                model: stats.speeds
                delegate: CheckItem {
                    text: stats.speedLabel(modelData)
                    on: Math.abs(stats.speed - modelData) < 0.001
                    onTriggered: page.setSpeed(modelData)
                }
            }
        }
        Menu {
            title: qsTr("Picture: %1").arg(stats.aspectLabel(stats.aspect))
            popupType: page.menuPopupType
            Material.roundedScale: theme.radius
            Material.background: page.menuColor
            Material.elevation: 0
            Repeater {
                model: ["fit", "crop", "stretch", "16:9", "4:3"]
                delegate: CheckItem {
                    text: stats.aspectLabel(modelData)
                    on: stats.aspect === modelData
                    onTriggered: page.setAspect(modelData)
                }
            }
        }
        Menu {
            title: qsTr("Audio")
            popupType: page.menuPopupType
            Material.roundedScale: theme.radius
            Material.background: page.menuColor
            Material.elevation: 0
            enabled: player.audioTracks.length > 0
            Repeater {
                model: player.audioTracks
                delegate: CheckItem {
                    text: modelData.label
                    on: player.audioId === modelData.id
                    onTriggered: page.chooseAudio(modelData.id)
                }
            }
        }
        // The panel's choices again, for picture-in-picture and for whoever right-clicks.
        Menu {
            title: qsTr("Subtitles")
            width: Math.max(implicitWidth, 340)
            popupType: page.menuPopupType
            Material.roundedScale: theme.radius
            Material.background: page.menuColor
            Material.elevation: 0
            CheckItem { text: qsTr("Off"); on: page.subtitleChoice === -1 && player.subtitleId < 0; onTriggered: page.subtitlesOff() }
            Repeater {
                model: page.media.subtitles || []
                delegate: CheckItem {
                    text: modelData.ready ? modelData.label : qsTr("%1 (download)").arg(modelData.label)
                    on: page.subtitleChoice === modelData.index
                    onTriggered: page.chooseTorrentSubtitle(modelData)
                }
            }
            Repeater {
                model: page.embeddedSubtitles
                delegate: CheckItem {
                    text: qsTr("Embedded: %1").arg(modelData.label)
                    on: page.subtitleChoice === -1 && player.subtitleId === modelData.id
                    onTriggered: page.chooseEmbedded(modelData)
                }
            }
            CheckItem {
                text: page.subtitleChoice === -2 ? qsTr("File: %1").arg(page.subtitleLabel) : ""
                visible: page.subtitleChoice === -2
                height: visible ? implicitHeight : 0
                on: true
            }
            MenuSeparator {}
            MenuItem { text: qsTr("Open subtitle file…"); onTriggered: picker.open("subtitle") }
            MenuSeparator {}
            PlayerStepRow {
                label: qsTr("Delay (Z, X)")
                value: stats.delayLabel(page.subtitleDelayMs)
                onDown: page.shiftSubtitles(-100)
                onUp: page.shiftSubtitles(100)
                onReset: page.shiftSubtitles(0)
            }
            PlayerStepRow {
                label: qsTr("Size (Ctrl −, Ctrl +)")
                value: fmt.percent(stats.subtitleScale)
                onDown: page.scaleSubtitles(-0.1)
                onUp: page.scaleSubtitles(0.1)
                onReset: page.scaleSubtitles(0)
            }
        }
        Menu {
            title: qsTr("Chapters")
            popupType: page.menuPopupType
            Material.roundedScale: theme.radius
            Material.background: page.menuColor
            Material.elevation: 0
            enabled: player.chapters.length > 0
            Repeater {
                model: player.chapters
                delegate: CheckItem {
                    text: fmt.clock(modelData.time) + "  " + stats.chapterTitle(player.chapters, index)
                    on: player.chapter === index
                    onTriggered: page.seekTo(modelData.time)
                }
            }
        }
        MenuSeparator {}
        MenuItem { text: qsTr("Previous episode"); enabled: page.hasPrevious; onTriggered: page.previousEpisode() }
        MenuItem { text: qsTr("Next episode"); enabled: page.hasNext; onTriggered: page.nextEpisode() }
        CheckItem {
            text: qsTr("Episode list")
            visible: page.canShowEpisodes
            height: visible ? implicitHeight : 0
            on: page.episodesOpen
            onTriggered: page.toggleEpisodes()
        }
        MenuSeparator {}
        MenuItem { text: page.fullScreen ? qsTr("Exit full screen") : qsTr("Full screen"); onTriggered: page.toggleFullScreen() }
        MenuItem { text: win.inPip ? qsTr("Leave picture-in-picture") : qsTr("Picture-in-picture"); onTriggered: page.togglePip() }
        CheckItem { text: qsTr("Stats and pieces"); on: stats.shown; onTriggered: stats.shown = !stats.shown }
        MenuItem { text: qsTr("Open in mpv"); onTriggered: page.openInMpv() }
        MenuItem { text: qsTr("Keyboard shortcuts"); enabled: !win.inPip; onTriggered: win.helpVisible = true }
    }

    // ---------------------------------------------------------------- keys

    Shortcut { sequences: ["Space", "K"]; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.togglePlay() }
    Shortcut { sequence: "Left"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.seekBy(-10000) }
    // Right normally goes to keyCatcher (tap skips, hold plays 2x); this covers it losing focus.
    Shortcut { sequence: "Right"; context: Qt.ApplicationShortcut; enabled: page.active && !keyCatcher.activeFocus; onActivated: page.seekBy(10000) }
    Shortcut { sequence: "J"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.seekBy(-10000) }
    Shortcut { sequence: "L"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.seekBy(10000) }
    Shortcut { sequence: "Shift+Left"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.seekBy(-60000) }
    Shortcut { sequence: "Shift+Right"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.seekBy(60000) }
    Shortcut { sequence: "Up"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.changeVolume(0.05) }
    Shortcut { sequence: "Down"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.changeVolume(-0.05) }
    Shortcut { sequence: "M"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.toggleMute() }
    Shortcut { sequence: "F"; context: Qt.ApplicationShortcut; enabled: page.active && !win.inPip; onActivated: page.toggleFullScreen() }
    Shortcut { sequence: "P"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.togglePip() }
    Shortcut { sequences: ["C", "S"]; context: Qt.ApplicationShortcut; enabled: page.active && !win.inPip; onActivated: page.cycleSubtitles() }
    Shortcut { sequence: "A"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.cycleAudio() }
    Shortcut { sequence: "Z"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.shiftSubtitles(-100) }
    Shortcut { sequence: "X"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.shiftSubtitles(100) }
    Shortcut { sequences: ["Ctrl+=", "Ctrl++"]; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.scaleSubtitles(0.1) }
    Shortcut { sequence: "Ctrl+-"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.scaleSubtitles(-0.1) }
    Shortcut { sequence: "Ctrl+0"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.scaleSubtitles(0) }
    Shortcut { sequence: "["; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.stepSpeed(-1) }
    Shortcut { sequence: "]"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.stepSpeed(1) }
    Shortcut { sequence: "V"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.openInMpv() }
    Shortcut { sequence: "."; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.frameStep(true) }
    Shortcut { sequence: ","; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.frameStep(false) }
    Shortcut { sequence: "N"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.nextEpisode() }
    Shortcut { sequence: "Shift+N"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.previousEpisode() }
    Shortcut { sequence: "PgDown"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.chapterStep(1) }
    Shortcut { sequence: "PgUp"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.chapterStep(-1) }
    Shortcut { sequence: "I"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: stats.shown = !stats.shown }
    Shortcut { sequence: "E"; context: Qt.ApplicationShortcut; enabled: page.active && page.canShowEpisodes; onActivated: page.toggleEpisodes() }
    Shortcut { sequence: "Home"; context: Qt.ApplicationShortcut; enabled: page.active; onActivated: page.seekTo(0) }
    // 0–9: that tenth of the video, as on YouTube.
    Instantiator {
        model: 10
        delegate: Shortcut {
            required property int index
            sequence: String(index)
            context: Qt.ApplicationShortcut
            enabled: page.active
            onActivated: page.seekToFraction(index / 10)
        }
    }
}
