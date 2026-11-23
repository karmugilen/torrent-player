import QtQml
import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import QtQuick.Shapes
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
    readonly property bool menuOpen: subtitleMenu.visible || audioMenu.visible || playerMenu.visible
    // Waiting for data, for the file to open, or for a seek (including pending outside-buffer seeks).
    readonly property bool waiting: player.errorString === "" && (player.buffering || seekSpinning)
    property bool showWaiting: false     // `waiting` that lasted a moment (no flicker on quick seeks)
    property real wheelRest: 0
    readonly property color menuColor: "#2a2a30"   // lighter than the app's surfaces: menus sit on video
    readonly property alias video: player   // the MpvPlayer, for scripts and tests
    // Menus open as their own windows, so they fit even over a tiny window or PiP
    // (the offscreen test platform has no windows to give them).
    readonly property int menuPopupType: Qt.platform.pluginName === "offscreen" ? Popup.Item : Popup.Window
    property int subtitleDelayMs: 0      // set here at once; mpv's sub-delay follows           // wheel steps smaller than a notch (touchpads) add up here
    background: Rectangle { color: "black" }

    // Material Symbols (Apache 2.0), 24x24.
    readonly property var icons: ({
        play: "M8 5v14l11-7z",
        pause: "M6 19h4V5H6v14zm8-14v14h4V5h-4z",
        previous: "M6 6h2v12H6zm3.5 6l8.5 6V6z",
        next: "M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z",
        replay10: "M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8zm-1.1 11H10v-3.26L9 13v-.7l1.8-.6h.1V16zm4.3-1.76c0 .32-.03.6-.1.82s-.17.42-.29.57-.28.26-.45.33-.37.1-.59.1-.41-.03-.59-.1-.33-.18-.46-.33-.23-.34-.3-.57-.11-.5-.11-.82v-.74c0-.32.03-.6.1-.82s.17-.42.29-.57.28-.26.45-.33.37-.1.59-.1.41.03.59.1.33.18.46.33.23.34.3.57.11.5.11.82v.74zm-.85-.86c0-.19-.01-.35-.04-.48s-.07-.23-.12-.31-.11-.14-.19-.17-.16-.05-.25-.05-.18.02-.25.05-.14.09-.19.17-.09.18-.12.31-.04.29-.04.48v.97c0 .19.01.35.04.48s.07.24.12.32.11.14.19.17.16.05.25.05.18-.02.25-.05.14-.09.19-.17.09-.19.11-.32.04-.29.04-.48v-.97z",
        forward10: "M4 13c0 4.4 3.6 8 8 8s8-3.6 8-8h-2c0 3.3-2.7 6-6 6s-6-2.7-6-6 2.7-6 6-6v4l5-5-5-5v4c-4.4 0-8 3.6-8 8zm6.8 3H10v-3.3L9 13v-.7l1.8-.6h.1V16zm4.3-1.8c0 .3 0 .6-.1.8l-.3.6s-.3.3-.5.3-.4.1-.6.1-.4 0-.6-.1-.3-.2-.5-.3-.2-.3-.3-.6-.1-.5-.1-.8v-.7c0-.3 0-.6.1-.8l.3-.6s.3-.3.5-.3.4-.1.6-.1.4 0 .6.1.3.2.5.3.2.3.3.6.1.5.1.8v.7zm-.8-.8v-.5s-.1-.2-.1-.3-.1-.1-.2-.2-.2-.1-.3-.1-.2 0-.3.1l-.2.2s-.1.2-.1.3v2s.1.2.1.3.1.1.2.2.2.1.3.1.2 0 .3-.1l.2-.2s.1-.2.1-.3v-1.5z",
        volume: "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z",
        volumeLow: "M18.5 12c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM5 9v6h4l5 5V4L9 9H5z",
        muted: "M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z",
        fullscreen: "M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z",
        fullscreenExit: "M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z",
        pip: "M19 11h-8v6h8v-6zm4 8V4.98C23 3.88 22.1 3 21 3H3c-1.1 0-2 .88-2 1.98V19c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2zm-2 .02H3V4.97h18v14.05z",
        subtitles: "M20 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zM4 12h4v2H4v-2zm10 6H4v-2h10v2zm6 0h-4v-2h4v2zm0-4H10v-2h10v2z",
        audio: "M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z",
        more: "M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z",
        back: "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z",
        expand: "M21 11V3h-8l3.29 3.29-10 10L3 13v8h8l-3.29-3.29 10-10z",
        close: "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"
    })

    // ---------------------------------------------------------------- building blocks

    component Icon: Shape {
        id: icon
        property string path
        property color color: "white"
        property real size: 24
        implicitWidth: size
        implicitHeight: size
        preferredRendererType: Shape.CurveRenderer
        ShapePath {
            strokeColor: "transparent"
            strokeWidth: 0
            fillColor: icon.color
            scale: Qt.size(icon.size / 24, icon.size / 24)
            PathSvg { path: icon.path }
        }
    }

    component IconButton: ToolButton {
        id: button
        property string iconPath
        property string tip
        property real iconSize: 24
        focusPolicy: Qt.NoFocus
        padding: 6
        implicitWidth: iconSize + 2 * padding + 4
        implicitHeight: iconSize + 2 * padding + 4
        contentItem: Item {
            Icon {
                anchors.centerIn: parent
                path: button.iconPath
                size: button.iconSize
                color: button.enabled ? "white" : Qt.rgba(1, 1, 1, 0.35)
            }
        }
        ToolTip.text: tip
        ToolTip.visible: hovered && tip !== ""
        ToolTip.delay: 600
        Accessible.name: tip
    }

    // A checkable menu row whose tick follows `on` (a plain checkable MenuItem loses its
    // binding the first time it is clicked, and then shows the wrong tick).
    component CheckItem: MenuItem {
        id: checkItem
        property bool on: false
        checkable: true
        checked: on
        onToggled: checked = Qt.binding(() => checkItem.on)
    }

    // A menu row with − value + that stays open while you adjust (subtitle delay and size).
    component StepRow: Item {
        id: row
        property string label
        property string value
        signal down()
        signal up()
        signal reset()
        implicitWidth: 300
        implicitHeight: 44
        width: ListView.view ? ListView.view.width : implicitWidth
        RowLayout {
            anchors { fill: parent; leftMargin: 16; rightMargin: 8 }
            spacing: 2
            Label { Layout.fillWidth: true; Layout.minimumWidth: implicitWidth; text: row.label; color: win.textColor }
            ToolButton { text: "−"; focusPolicy: Qt.NoFocus; onClicked: row.down() }
            Label {
                Layout.preferredWidth: 64
                horizontalAlignment: Text.AlignHCenter
                text: row.value
                color: win.textColor
                font.features: { "tnum": 1 }
                MouseArea { anchors.fill: parent; onDoubleClicked: row.reset() }
                ToolTip.text: qsTr("Double-click to reset")
                ToolTip.visible: resetHover.hovered
                ToolTip.delay: 800
                HoverHandler { id: resetHover }
            }
            ToolButton { text: "+"; focusPolicy: Qt.NoFocus; onClicked: row.up() }
        }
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
        subtitleMenu.close()
        audioMenu.close()
        playerMenu.close()
    }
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
        player.audioId = next.id
        osd.show(qsTr("Audio: %1").arg(next.label))
    }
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
    }
    function openSubtitleMenu() { subtitleMenu.popup() }
    function openMenu() { playerMenu.popup() }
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
        selectExternal(path, subtitleLabel)
        osd.show(subtitleLabel)
    }
    function chooseTorrentSubtitle(sub) {
        pendingSubtitle.stop()
        subtitleChoice = sub.index
        subtitleLabel = sub.label
        const path = sub.ready ? sub.path : library.finishedFilePath(torrentKey, sub.index)
        if (path !== "") {
            selectExternal(path, sub.label)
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
    }
    function subtitlesOff() {
        pendingSubtitle.stop()
        subtitleChoice = -1
        subtitleLabel = ""
        player.subtitleId = -1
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
    // Another episode in this player (Android switchTo): this one is saved as the page closes.
    function switchEpisode(pos) {
        if (pos < 0 || pos >= playlist.length || switching) return
        upNext = -1
        switching = true
        osd.show(playlist[pos].title)
        library.play(torrentKey, playlist[pos].index)
        switchReset.restart()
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
    Component.onDestruction: leave()
    onActiveChanged: if (active) keyCatcher.forceActiveFocus()
    onMediaChanged: clearPendingSeek()
    onWaitingChanged: {
        if (waiting) waitingDelay.restart()
        else { waitingDelay.stop(); showWaiting = false }
    }
    Timer { id: waitingDelay; interval: 350; onTriggered: page.showWaiting = page.waiting }
    Component.onCompleted: if (waiting) waitingDelay.restart()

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
        }
        onFileLoaded: if (startMs > 0) osd.show(qsTr("Resumed at %1").arg(fmt.clock(startMs)))
        onScreenshotSaved: (path, ok) => { if (!ok) page.thumbnailTaken = false }
        onNotice: (text) => win.toast(text)
        onEofChanged: {
            if (eof) page.onEpisodeEnd()
            else { page.endHandled = false; page.upNext = -1 }
        }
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
            }
        }
    }

    // Keys: Right is here, not a Shortcut, because holding it plays at 2x until it is let go.
    // Backspace resets a changed speed (as in mpv); at normal speed it stays Back.
    Item {
        id: keyCatcher
        focus: true
        Component.onCompleted: forceActiveFocus()
        Keys.onShortcutOverride: (event) => {
            event.accepted = page.active && event.key === Qt.Key_Backspace && event.modifiers === Qt.NoModifier
                             && Math.abs(stats.speed - 1) > 0.001
        }
        Keys.onPressed: (event) => {
            if (!page.active) return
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
                playerMenu.popup()
                page.showControls()
            }
        }
        onClicked: (mouse) => {
            if (mouse.button !== Qt.LeftButton || moved) return
            page.togglePlay()
        }
        onDoubleClicked: (mouse) => {
            if (mouse.button !== Qt.LeftButton) return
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
        onTriggered: if (!page.menuOpen && !seekBar.dragging && !controlsHover.hovered && !topHover.hovered && !player.paused) page.controlsVisible = false
    }
    // Paused and playing again: count down from there.
    Connections {
        target: player
        function onPausedChanged() { if (!player.paused) hideTimer.restart(); else page.controlsVisible = !win.inPip }
    }

    // ---------------------------------------------------------------- overlays

    // Waiting for data: one quiet pill, after a moment so quick seeks don't flash it.
    Rectangle {
        id: waitingPill
        anchors.centerIn: parent
        visible: page.showWaiting
        width: waitingColumn.implicitWidth + 32
        height: waitingColumn.implicitHeight + 24
        radius: 14
        color: Qt.rgba(0, 0, 0, 0.55)
        ColumnLayout {
            id: waitingColumn
            anchors.centerIn: parent
            spacing: 6
            BusyIndicator {
                Layout.alignment: Qt.AlignHCenter
                Layout.preferredWidth: page.tiny ? 32 : 44
                Layout.preferredHeight: page.tiny ? 32 : 44
                running: waitingPill.visible
            }
            Label {
                Layout.alignment: Qt.AlignHCenter
                visible: !page.tiny && !win.inPip && !playback.complete
                text: (player.loaded ? qsTr("Buffering · %1 · %n peers", "", playback.peers)
                                     : qsTr("Opening · %1 · %n peers", "", playback.peers)).arg(fmt.speed(playback.downloadSpeed))
                color: "#dddddd"
                font.pixelSize: 13
            }
        }
    }
    Rectangle {
        id: errorBox
        anchors.centerIn: parent
        visible: player.errorString !== ""
        z: 3
        width: Math.min(520, parent.width - 32)
        height: errorColumn.implicitHeight + 40
        radius: win.radius
        color: win.surface
        border.color: win.line
        ColumnLayout {
            id: errorColumn
            anchors { fill: parent; margins: 20 }
            spacing: 12
            Label { Layout.fillWidth: true; text: qsTr("The built-in player can't play this file"); color: win.textColor; font.pixelSize: 16; font.weight: Font.Medium; wrapMode: Text.Wrap }
            Label { Layout.fillWidth: true; text: player.errorString; color: win.muted; wrapMode: Text.Wrap }
            RowLayout {
                Button { text: qsTr("Open in mpv"); highlighted: true; onClicked: library.openInMpv(page.media.url, player.position, page.pageTitle) }
                Button { text: qsTr("Back"); flat: true; onClicked: page.StackView.view.pop() }
            }
        }
    }

    // Short on-screen messages (seek steps, volume, subtitle changes).
    Rectangle {
        id: osd
        function show(text) { osdLabel.text = text; opacity = 1; osdTimer.restart() }
        anchors { top: parent.top; horizontalCenter: parent.horizontalCenter; topMargin: page.tiny ? 44 : 72 }
        width: Math.min(osdLabel.implicitWidth + 32, page.width - 24)
        height: osdLabel.implicitHeight + 16
        radius: win.radius
        color: Qt.rgba(0, 0, 0, 0.7)
        opacity: 0
        visible: opacity > 0 && !win.inPip
        z: 2
        Behavior on opacity { NumberAnimation { duration: 150 } }
        Label { id: osdLabel; anchors.centerIn: parent; width: Math.min(implicitWidth, osd.width - 24); elide: Text.ElideRight; color: "white"; font.pixelSize: 16 }
        Timer { id: osdTimer; interval: 1200; onTriggered: osd.opacity = 0 }
    }

    // Info panel (I): Android's stats line, the file's progress and a compact piece map.
    Rectangle {
        id: infoPanel
        anchors { left: parent.left; top: parent.top; leftMargin: 16; topMargin: page.tiny ? 44 : 72 }
        visible: stats.shown && !win.inPip
        z: 1
        width: Math.min(340, page.width - 32)
        height: infoColumn.implicitHeight + 20
        radius: win.radius
        color: Qt.rgba(0, 0, 0, 0.72)
        ColumnLayout {
            id: infoColumn
            anchors { left: parent.left; right: parent.right; top: parent.top; margins: 10 }
            spacing: 4
            Label {
                Layout.fillWidth: true
                text: stats.line(page.media.directPlay === true,
                                 page.playingFile.progress !== undefined ? page.playingFile.progress : -1,
                                 playback.peers, playback.downloadSpeed)
                color: "white"
                font.pixelSize: 12
                wrapMode: Text.Wrap
            }
            Label {
                Layout.fillWidth: true
                visible: text !== ""
                text: stats.buffered(player.position, player.cacheEndMs)
                color: "#cccccc"
                font.pixelSize: 12
            }
            Label {
                Layout.fillWidth: true
                visible: text !== ""
                text: stats.fileLine(page.playingFile.progress !== undefined ? page.playingFile.progress : -1,
                                     page.playingFile.length || 0, page.torrent.uploadSpeed || 0)
                color: "#cccccc"
                font.pixelSize: 12
            }
            Label {
                Layout.topMargin: 4
                visible: playerPieces.hasMap && !page.tiny
                text: (page.media.directPlay ? qsTr("RAM pieces") : qsTr("Pieces")) + " · " + (playerPieces.summary.titlePrimary || "")
                color: "#cccccc"
                font.pixelSize: 11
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
                outlineColor: "#9d9da6"
                onSurfaceColor: "white"
            }
            Label {
                Layout.fillWidth: true
                visible: text !== "" && !page.tiny
                text: playerPieces.summary.bufferLine || ""
                color: "#cccccc"
                font.pixelSize: 11
            }
        }
    }

    // Up next: the following episode starts after the countdown (Play next on); Cancel stays here.
    Rectangle {
        id: upNextCard
        anchors.centerIn: parent
        visible: page.upNext >= 0 && !win.inPip
        width: Math.min(page.width - 24, Math.max(280, upNextColumn.implicitWidth + 40))
        height: upNextColumn.implicitHeight + 28
        radius: 16
        color: Qt.rgba(0, 0, 0, 0.75)
        z: 2
        ColumnLayout {
            id: upNextColumn
            anchors.centerIn: parent
            width: Math.min(implicitWidth, upNextCard.width - 24)
            spacing: 6
            Label {
                Layout.alignment: Qt.AlignHCenter
                text: page.playNext ? qsTr("Up next in %1").arg(page.upNextLeft) : qsTr("Up next")
                color: Qt.rgba(1, 1, 1, 0.7)
                font.pixelSize: 13
            }
            Label {
                Layout.alignment: Qt.AlignHCenter
                Layout.maximumWidth: Math.min(420, upNextCard.width - 24)
                text: page.upNext >= 0 && page.playlist[page.upNext] ? page.playlist[page.upNext].title : ""
                color: "white"
                font.pixelSize: 17
                elide: Text.ElideRight
            }
            RowLayout {
                Layout.alignment: Qt.AlignHCenter
                Layout.topMargin: 6
                spacing: 8
                Button { text: qsTr("Cancel"); flat: true; focusPolicy: Qt.NoFocus; onClicked: { page.upNext = -1; page.showControls() } }
                Button { text: qsTr("⏭ Play now"); highlighted: true; focusPolicy: Qt.NoFocus; onClicked: page.switchEpisode(page.upNext) }
            }
        }
    }

    // Speed pill: 2x while Right is held, or the chosen speed (click for normal), as Android's.
    Rectangle {
        anchors { top: parent.top; horizontalCenter: parent.horizontalCenter; topMargin: 16 }
        visible: !win.inPip && (page.holdFast || (Math.abs(stats.speed - 1) > 0.001 && !page.controlsVisible))
        z: 2
        width: fastRow.implicitWidth + 24
        height: fastRow.implicitHeight + 10
        radius: height / 2
        color: Qt.rgba(0, 0, 0, 0.6)
        Row {
            id: fastRow
            anchors.centerIn: parent
            spacing: 6
            Label { text: page.holdFast ? qsTr("2x ▸▸") : stats.speedLabel(stats.speed); color: "white"; font.pixelSize: 14 }
            Label { visible: !page.holdFast; text: "✕"; color: Qt.rgba(1, 1, 1, 0.7); font.pixelSize: 12; anchors.verticalCenter: parent.verticalCenter }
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
        IconButton {
            anchors.centerIn: parent
            visible: !page.showWaiting
            iconPath: player.paused ? page.icons.play : page.icons.pause
            iconSize: 40
            tip: player.paused ? qsTr("Play") : qsTr("Pause")
            onClicked: page.togglePlay()
        }
        Row {
            anchors { top: parent.top; right: parent.right; margins: 4 }
            IconButton { iconPath: page.icons.expand; iconSize: 20; tip: qsTr("Back to the app (P)"); onClicked: page.togglePip() }
            IconButton { iconPath: page.icons.close; iconSize: 20; tip: qsTr("Stop"); onClicked: page.StackView.view.pop() }
        }
    }

    // ---------------------------------------------------------------- top bar

    Rectangle {
        id: topBar
        anchors { left: parent.left; right: parent.right; top: parent.top }
        z: 2
        height: page.tiny ? 48 : 64
        opacity: controlsVisible && !win.inPip ? 1 : 0
        visible: opacity > 0
        Behavior on opacity { NumberAnimation { duration: 200 } }
        gradient: Gradient {
            GradientStop { position: 0; color: Qt.rgba(0, 0, 0, 0.75) }
            GradientStop { position: 1; color: "transparent" }
        }
        HoverHandler { id: topHover }
        // Clicks between the buttons don't reach the video (no pause by a near miss); the wheel is volume.
        MouseArea {
            anchors.fill: parent
            onPressed: page.showControls()
            onWheel: (wheel) => page.wheelVolume(wheel)
        }
        RowLayout {
            anchors { fill: parent; leftMargin: 6; rightMargin: 16 }
            spacing: 6
            IconButton { iconPath: page.icons.back; tip: qsTr("Back (Esc)"); onClicked: page.StackView.view.pop() }
            Label {
                Layout.fillWidth: true
                text: page.playlist.length > 1 && page.media.episode ? page.media.episode : page.pageTitle
                color: "white"
                elide: Text.ElideMiddle
                font.pixelSize: page.tiny ? 14 : 16
            }
            Label {
                visible: (page.torrent.progress || 0) < 1 && !page.tiny
                text: "↓ " + fmt.speed(page.torrent.downloadSpeed || 0) + " · " + fmt.percent(page.torrent.progress || 0)
                color: "#cccccc"
                font.pixelSize: 13
            }
        }
    }

    // ---------------------------------------------------------------- bottom bar

    Rectangle {
        id: bottomBar
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
        z: 2
        height: barColumn.implicitHeight + (page.tiny ? 16 : 28)
        opacity: controlsVisible && !win.inPip ? 1 : 0
        visible: opacity > 0
        Behavior on opacity { NumberAnimation { duration: 200 } }
        gradient: Gradient {
            GradientStop { position: 0; color: "transparent" }
            GradientStop { position: 0.4; color: Qt.rgba(0, 0, 0, 0.55) }
            GradientStop { position: 1; color: Qt.rgba(0, 0, 0, 0.85) }
        }
        HoverHandler { id: controlsHover }
        // Clicks between the buttons don't reach the video (no pause by a near miss); the wheel is volume.
        MouseArea {
            anchors.fill: parent
            onPressed: page.showControls()
            onWheel: (wheel) => page.wheelVolume(wheel)
        }
        ColumnLayout {
            id: barColumn
            anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: page.tiny ? 8 : 16; rightMargin: page.tiny ? 8 : 16; bottomMargin: page.tiny ? 2 : 6 }
            spacing: 0
            RowLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 4
                Layout.rightMargin: 4
                spacing: page.tiny ? 8 : 12
                Label { text: fmt.clock(page.displayMs); color: "white"; font.pixelSize: page.tiny ? 12 : 13; font.features: { "tnum": 1 } }

                // Seek bar as Android's: downloaded parts, mpv's read-ahead, and a drag that
                // seeks live over ready spots and only prefetches the others until release.
                Item {
                    id: seekBar
                    Layout.fillWidth: true
                    Layout.preferredHeight: 28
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

                    Rectangle {
                        id: track
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter }
                        height: seekArea.containsMouse || seekBar.dragging ? 6 : 4
                        radius: height / 2
                        color: Qt.rgba(1, 1, 1, 0.18)
                        Behavior on height { NumberAnimation { duration: 100 } }
                        Repeater {
                            model: playback.readyRanges
                            delegate: Rectangle {
                                x: modelData.from * track.width
                                width: Math.max(1, (modelData.to - modelData.from) * track.width)
                                height: track.height
                                radius: track.radius
                                color: Qt.rgba(1, 1, 1, 0.32)
                            }
                        }
                        Rectangle {
                            // mpv's cache ahead of the playhead.
                            x: Math.min(track.width, player.position / seekBar.span * track.width)
                            width: Math.max(0, Math.min(track.width - x, (player.cacheEndMs - player.position) / seekBar.span * track.width))
                            height: track.height
                            radius: track.radius
                            color: Qt.rgba(1, 1, 1, 0.55)
                        }
                        Rectangle {
                            width: Math.min(1, page.displayMs / seekBar.span) * track.width
                            height: track.height
                            radius: track.radius
                            color: theme.accent
                        }
                        // Chapter marks: small gaps in the bar.
                        Repeater {
                            model: player.duration > 0 ? player.chapters : []
                            delegate: Rectangle {
                                visible: modelData.time > 0
                                x: modelData.time / seekBar.span * track.width - 1
                                width: 2
                                height: track.height
                                color: Qt.rgba(0, 0, 0, 0.7)
                            }
                        }
                    }
                    Rectangle {
                        width: seekArea.containsMouse || seekBar.dragging ? 16 : 12
                        height: width
                        radius: width / 2
                        color: "white"
                        anchors.verticalCenter: parent.verticalCenter
                        x: Math.min(1, page.displayMs / seekBar.span) * seekBar.width - width / 2
                        visible: player.duration > 0
                    }
                    // Drag: Android's scrub bubble. Hover: the time (and chapter) under the mouse.
                    Rectangle {
                        id: bubbleBox
                        readonly property bool hovering: seekArea.containsMouse && !seekBar.dragging && player.duration > 0
                        readonly property real atMs: seekBar.dragging ? seekBar.targetMs : seekBar.hoverMs
                        visible: (seekBar.dragging && seekBar.bubble !== "") || hovering
                        y: -height - 10
                        x: Math.max(-12, Math.min(seekBar.width - width + 12, atMs / seekBar.span * seekBar.width - width / 2))
                        width: bubbleColumn.implicitWidth + 20
                        height: bubbleColumn.implicitHeight + 10
                        radius: win.smallRadius
                        color: Qt.rgba(0, 0, 0, 0.8)
                        Column {
                            id: bubbleColumn
                            anchors.centerIn: parent
                            Label {
                                anchors.horizontalCenter: parent.horizontalCenter
                                text: bubbleBox.hovering ? fmt.clock(bubbleBox.atMs) : seekBar.bubble
                                color: "white"
                                font.pixelSize: 14
                                font.features: { "tnum": 1 }
                            }
                            Label {
                                anchors.horizontalCenter: parent.horizontalCenter
                                readonly property int chapter: stats.chapterAt(player.chapters, bubbleBox.atMs)
                                visible: text !== ""
                                text: stats.chapterTitle(player.chapters, chapter)
                                color: "#cccccc"
                                font.pixelSize: 12
                            }
                            Label { anchors.horizontalCenter: parent.horizontalCenter; visible: text !== "" && seekBar.dragging; text: seekBar.note; color: "#ffcc66"; font.pixelSize: 12 }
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
                Label { text: fmt.clock(player.duration); color: "white"; font.pixelSize: page.tiny ? 12 : 13; font.features: { "tnum": 1 } }
                Label {
                    visible: text !== "" && !page.narrow
                    text: stats.buffered(player.position, player.cacheEndMs)
                    color: Qt.rgba(1, 1, 1, 0.55)
                    font.pixelSize: 12
                }
            }
            RowLayout {
                Layout.fillWidth: true
                spacing: 0
                // A series adds Previous and Next episode on both sides.
                IconButton {
                    visible: page.playlist.length > 1 && !page.tiny
                    enabled: page.hasPrevious
                    iconPath: page.icons.previous
                    tip: qsTr("Previous episode (Shift+N)")
                    onClicked: page.previousEpisode()
                }
                IconButton { iconPath: page.icons.replay10; iconSize: 28; tip: qsTr("Back 10 seconds (←)"); onClicked: page.seekBy(-10000) }
                IconButton {
                    iconPath: player.paused ? page.icons.play : page.icons.pause
                    iconSize: 30
                    tip: player.paused ? qsTr("Play (Space)") : qsTr("Pause (Space)")
                    onClicked: page.togglePlay()
                }
                IconButton { iconPath: page.icons.forward10; iconSize: 28; tip: qsTr("Forward 10 seconds (→)"); onClicked: page.seekBy(10000) }
                IconButton {
                    visible: page.playlist.length > 1 && !page.tiny
                    enabled: page.hasNext
                    iconPath: page.icons.next
                    tip: qsTr("Next episode (N)")
                    onClicked: page.nextEpisode()
                }
                IconButton {
                    Layout.leftMargin: 4
                    iconPath: player.muted || player.volume === 0 ? page.icons.muted
                              : player.volume < 0.5 ? page.icons.volumeLow : page.icons.volume
                    tip: player.muted ? qsTr("Sound on (M)") : qsTr("Mute (M)")
                    onClicked: page.toggleMute()
                }
                Slider {
                    visible: !page.tiny
                    Layout.preferredWidth: page.narrow ? 80 : 110
                    from: 0; to: 1
                    focusPolicy: Qt.NoFocus
                    value: player.muted ? 0 : player.volume
                    onMoved: page.setVolume(value)
                    ToolTip.text: fmt.percent(value)
                    ToolTip.visible: pressed
                }
                Item { Layout.fillWidth: true }
                Label {
                    visible: !page.narrow && player.chapters.length > 0
                    Layout.maximumWidth: 200
                    Layout.rightMargin: 8
                    text: stats.chapterTitle(player.chapters, player.chapter)
                    color: "#cccccc"
                    elide: Text.ElideRight
                    font.pixelSize: 13
                }
                ToolButton {
                    visible: Math.abs(stats.speed - 1) > 0.001
                    text: stats.speedLabel(stats.speed)
                    font.pixelSize: 14
                    focusPolicy: Qt.NoFocus
                    ToolTip.text: qsTr("Normal speed (Backspace)")
                    ToolTip.visible: hovered
                    ToolTip.delay: 600
                    onClicked: page.setSpeed(1.0)
                }
                IconButton {
                    iconPath: page.icons.subtitles
                    tip: page.currentSubtitleName() !== "" ? qsTr("Subtitles: %1 (C)").arg(page.currentSubtitleName()) : qsTr("Subtitles (C)")
                    onClicked: subtitleMenu.popup(this, 0, -subtitleMenu.implicitHeight)
                    // A dot when subtitles are on.
                    Rectangle {
                        visible: page.currentSubtitleName() !== ""
                        width: 6; height: 6; radius: 3
                        color: theme.accent
                        anchors { right: parent.right; top: parent.top; margins: 6 }
                    }
                }
                IconButton {
                    visible: player.audioTracks.length > 1 && !page.narrow
                    iconPath: page.icons.audio
                    tip: qsTr("Audio (A)")
                    onClicked: audioMenu.popup(this, 0, -audioMenu.implicitHeight)
                }
                IconButton {
                    visible: !page.narrow
                    iconPath: page.icons.pip
                    tip: qsTr("Picture-in-picture (P)")
                    onClicked: page.togglePip()
                }
                IconButton {
                    iconPath: page.fullScreen ? page.icons.fullscreenExit : page.icons.fullscreen
                    tip: page.fullScreen ? qsTr("Exit full screen (F)") : qsTr("Full screen (F)")
                    onClicked: page.toggleFullScreen()
                }
                IconButton {
                    iconPath: page.icons.more
                    tip: qsTr("More")
                    onClicked: playerMenu.popup(this, 0, -playerMenu.implicitHeight)
                }
            }
        }
    }

    // ---------------------------------------------------------------- menus

    Menu {
        id: subtitleMenu
        width: Math.max(implicitWidth, 340)
        Material.roundedScale: theme.radius
        Material.background: page.menuColor
        Material.elevation: 0
        popupType: page.menuPopupType
        onClosed: keyCatcher.forceActiveFocus()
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
        StepRow {
            label: qsTr("Delay (Z, X)")
            value: stats.delayLabel(page.subtitleDelayMs)
            onDown: page.shiftSubtitles(-100)
            onUp: page.shiftSubtitles(100)
            onReset: page.shiftSubtitles(0)
        }
        StepRow {
            label: qsTr("Size (Ctrl −, Ctrl +)")
            value: fmt.percent(stats.subtitleScale)
            onDown: page.scaleSubtitles(-0.1)
            onUp: page.scaleSubtitles(0.1)
            onReset: page.scaleSubtitles(0)
        }
    }
    Menu {
        id: audioMenu
        Material.roundedScale: theme.radius
        Material.background: page.menuColor
        Material.elevation: 0
        popupType: page.menuPopupType
        onClosed: keyCatcher.forceActiveFocus()
        Repeater {
            model: player.audioTracks
            delegate: CheckItem {
                text: modelData.label
                on: player.audioId === modelData.id
                onTriggered: player.audioId = modelData.id
            }
        }
    }
    // Everything the player can do, as a menu: the ⋮ button and a right-click on the video.
    Menu {
        id: playerMenu
        Material.roundedScale: theme.radius
        Material.background: page.menuColor
        Material.elevation: 0
        popupType: page.menuPopupType
        onClosed: keyCatcher.forceActiveFocus()
        MenuItem { text: player.paused ? qsTr("Play") : qsTr("Pause"); onTriggered: page.togglePlay() }
        Menu {
            title: qsTr("Speed: %1").arg(stats.speedLabel(stats.speed))
            popupType: page.menuPopupType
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
            Material.background: page.menuColor
            Material.elevation: 0
            enabled: player.audioTracks.length > 0
            Repeater {
                model: player.audioTracks
                delegate: CheckItem {
                    text: modelData.label
                    on: player.audioId === modelData.id
                    onTriggered: player.audioId = modelData.id
                }
            }
        }
        MenuItem { text: qsTr("Subtitles…"); onTriggered: page.openSubtitleMenu() }
        Menu {
            title: qsTr("Chapters")
            popupType: page.menuPopupType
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
