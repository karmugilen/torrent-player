import QtQml
import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import TorrentPlayer

// Compact overlay for the details-page poster (~320×180).
// Parent supplies the MpvPlayer and PlayerStats; this draws chrome only.
Item {
    id: chrome
    required property var player
    property var media: ({})
    property var stats
    property bool controlsVisible: true
    property real pendingSeekMs: -1
    property real wheelRest: 0

    readonly property real displayMs: playback.shownPlayheadMs(seekBar.dragging, seekBar.targetMs, pendingSeekMs, player.position)
    readonly property bool seekSpinning: pendingSeekMs >= 0 && !seekBar.dragging
    readonly property bool waiting: player.errorString === "" && (player.buffering || seekSpinning || !player.loaded)
    property bool showWaiting: false

    signal expandRequested

    readonly property var torrent: library.revision >= 0 && media.key ? library.details(media.key) : ({})
    readonly property string waitingText: {
        const speed = torrent.downloadSpeed || 0
        if (seekSpinning) return qsTr("Loading %1").arg(fmt.clock(pendingSeekMs))
        const what = player.loaded ? qsTr("Buffering") : qsTr("Opening")
        if ((torrent.progress || 0) >= 1) return what
        return what + " · " + (speed > 0 ? fmt.speed(speed) : (torrent.peers || 0) > 0 ? qsTr("No data yet") : qsTr("Looking for peers"))
    }

    // `engine: engine` inside PlaybackControl would find its own empty property.
    readonly property var engineHandle: engine
    PlaybackControl {
        id: playback
        engine: chrome.engineHandle
        media: chrome.media
        durationMs: chrome.player.duration
    }

    function showControls() {
        controlsVisible = true
        hideTimer.restart()
    }
    function clearPendingSeek() { pendingSeekMs = -1; pendingSeekClear.stop() }
    function maybeClearPendingSeek() {
        if (playback.pendingSeekCaughtUp(pendingSeekMs, player.position, player.seeking))
            clearPendingSeek()
    }
    function beginPendingSeek(target) {
        pendingSeekMs = target
        pendingSeekClear.restart()
    }
    function clampMs(ms) {
        return Math.max(0, player.duration > 0 ? Math.min(player.duration, ms) : ms)
    }
    function seekTo(ms) {
        const target = clampMs(ms)
        beginPendingSeek(target)
        playback.prefetchNow(target)
        player.seek(target, false)
        showControls()
    }
    function togglePlay() {
        player.paused = !player.paused
        showControls()
    }
    function setVolume(v) {
        if (!stats) return
        stats.volume = Math.max(0, Math.min(1, v))
        player.volume = stats.volume
        player.muted = false
    }
    function toggleMute() {
        player.muted = !player.muted
        showControls()
    }
    function wheelVolume(wheel) {
        if (!stats) return
        wheelRest += wheel.angleDelta.y
        const notches = Math.trunc(wheelRest / 120)
        if (notches === 0) return
        wheelRest -= notches * 120
        setVolume((stats.volume || 0) + 0.05 * notches)
        showControls()
    }

    onWaitingChanged: {
        if (waiting) waitingDelay.restart()
        else { waitingDelay.stop(); showWaiting = false }
    }
    Timer { id: waitingDelay; interval: 350; onTriggered: chrome.showWaiting = chrome.waiting }
    Component.onCompleted: if (waiting) waitingDelay.restart()

    Timer {
        id: hideTimer
        interval: 2500
        running: true
        onTriggered: {
            if (!seekBar.dragging && !barHover.hovered && !player.paused)
                chrome.controlsVisible = false
        }
    }
    Connections {
        target: player
        function onPausedChanged() {
            if (!player.paused) hideTimer.restart()
            else chrome.controlsVisible = true
            chrome.syncIdleInhibit()
        }
        function onSourceChanged() { chrome.syncIdleInhibit() }
        function onEofChanged() { chrome.syncIdleInhibit() }
        function onPositionChanged() { chrome.maybeClearPendingSeek() }
        function onBufferingChanged() { chrome.maybeClearPendingSeek() }
    }
    // Playing only: inhibit idle. Pause / end of file release it so the
    // screensaver and screen-off can run (OLED-safe still frame).
    function syncIdleInhibit() {
        if (idleInhibit.shouldHold(!!player.source, player.paused, player.eof))
            idleInhibit.hold("inline-player")
        else
            idleInhibit.release("inline-player")
    }
    Component.onCompleted: syncIdleInhibit()
    Component.onDestruction: idleInhibit.release("inline-player")
    Timer {
        id: pendingSeekClear
        interval: 4000
        onTriggered: chrome.clearPendingSeek()
    }

    // Click / double-click / move / wheel on the video.
    MouseArea {
        id: videoArea
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.LeftButton
        cursorShape: chrome.controlsVisible || player.paused ? Qt.ArrowCursor : Qt.BlankCursor
        onPositionChanged: chrome.showControls()
        onEntered: chrome.showControls()
        onClicked: chrome.togglePlay()
        onDoubleClicked: {
            // Undo the single-click toggle, then expand.
            chrome.togglePlay()
            chrome.expandRequested()
        }
        onWheel: (wheel) => chrome.wheelVolume(wheel)
    }

    // Buffering or opening: one line in the top corner, off the middle of the picture.
    Rectangle {
        anchors { left: parent.left; top: parent.top; margins: 8 }
        visible: chrome.showWaiting
        z: 3
        width: Math.min(waitingRow.implicitWidth + 20, parent.width - 16)
        height: 32
        radius: win.radius
        color: Qt.alpha(win.surface, 0.85)
        RowLayout {
            id: waitingRow
            anchors { fill: parent; leftMargin: 10; rightMargin: 10 }
            spacing: 8
            BusyIndicator { Layout.preferredWidth: 16; Layout.preferredHeight: 16; padding: 0; running: visible }
            Label {
                Layout.fillWidth: true
                text: chrome.waitingText
                color: win.textColor
                font.pixelSize: 12
                font.features: { "tnum": 1 }
                elide: Text.ElideRight
            }
        }
    }

    // It didn't play: one line and one thing to do.
    Rectangle {
        anchors.fill: parent
        visible: player.errorString !== ""
        z: 4
        color: Qt.alpha(win.surface, 0.94)
        MouseArea { anchors.fill: parent; hoverEnabled: true }
        ColumnLayout {
            anchors.centerIn: parent
            width: parent.width - 32
            spacing: 8
            Label {
                Layout.fillWidth: true
                horizontalAlignment: Text.AlignHCenter
                text: /loading failed/i.test(player.errorString) ? qsTr("The video didn't open") : qsTr("The built-in player can't play this file")
                color: win.textColor
                font.pixelSize: 15
                font.weight: Font.DemiBold
                wrapMode: Text.Wrap
            }
            Label {
                Layout.fillWidth: true
                horizontalAlignment: Text.AlignHCenter
                text: player.errorString
                color: win.muted
                font.pixelSize: 12
                elide: Text.ElideRight
            }
            AccentButton {
                Layout.alignment: Qt.AlignHCenter
                text: qsTr("Open in mpv")
                onClicked: if (!library.openInMpv(chrome.media.url, player.position, chrome.media.title || "")) win.toast(qsTr("mpv is not installed"))
            }
        }
    }

    // Play or pause in the middle.
    PlayerButton {
        anchors.centerIn: parent
        z: 2
        opacity: chrome.controlsVisible ? 1 : 0
        visible: opacity > 0 && player.loaded
        Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 160 } }
        iconName: player.paused ? "play" : "pause"
        implicitHeight: 56
        iconSize: 36
        tip: player.paused ? qsTr("Play") : qsTr("Pause")
        onClicked: chrome.togglePlay()
        background: Rectangle {
            radius: win.radius
            color: Qt.rgba(0, 0, 0, parent.hovered || parent.pressed ? 0.6 : 0.4)
        }
    }

    // Bottom chrome: seek bar, then play, times, sound and the full player.
    Rectangle {
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
        height: Math.min(parent.height * 0.6, bottomBar.height * 1.8)
        opacity: bottomBar.opacity
        visible: opacity > 0
        gradient: Gradient {
            GradientStop { position: 0; color: "transparent" }
            GradientStop { position: 0.5; color: Qt.rgba(0, 0, 0, 0.4) }
            GradientStop { position: 1; color: Qt.rgba(0, 0, 0, 0.8) }
        }
    }
    Item {
        id: bottomBar
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
        z: 2
        height: barColumn.implicitHeight + 4
        opacity: chrome.controlsVisible ? 1 : 0
        visible: opacity > 0
        Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 160 } }
        HoverHandler { id: barHover; onHoveredChanged: if (!hovered) hideTimer.restart() }
        MouseArea {
            anchors.fill: parent
            // Eat clicks so they do not toggle play; wheel still changes volume.
            onPressed: chrome.showControls()
            onWheel: (wheel) => chrome.wheelVolume(wheel)
        }
        ColumnLayout {
            id: barColumn
            anchors {
                left: parent.left; right: parent.right; bottom: parent.bottom
                leftMargin: 6; rightMargin: 6; bottomMargin: 4
            }
            spacing: 0

            Item {
                id: seekBar
                Layout.fillWidth: true
                Layout.preferredHeight: 20
                Layout.leftMargin: 6
                Layout.rightMargin: 6
                property bool dragging: false
                property real originMs: 0
                property real targetMs: 0
                readonly property real span: Math.max(1, player.duration)
                function msAt(x) { return Math.max(0, Math.min(1, x / Math.max(1, width))) * player.duration }
                function drag(x) {
                    targetMs = msAt(x)
                    const step = playback.scrub(targetMs, originMs, player.position, player.cacheEndMs, player.seeking)
                    if (step.action === "seek") player.seek(targetMs, false)
                    chrome.showControls()
                }

                PlayerTrack {
                    anchors.fill: parent
                    thick: 5
                    duration: player.duration
                    position: player.position
                    shownMs: chrome.displayMs
                    cacheEnd: player.cacheEndMs
                    ranges: playback.readyRanges
                    active: seekArea.containsMouse || seekBar.dragging
                }
                // The time under the mouse, or where a drag will land.
                Rectangle {
                    readonly property real atMs: seekBar.dragging ? seekBar.targetMs : seekBar.msAt(seekArea.mouseX)
                    visible: player.duration > 0 && (seekArea.containsMouse || seekBar.dragging)
                    x: Math.max(0, Math.min(seekBar.width - width, atMs / seekBar.span * seekBar.width - width / 2))
                    y: -height - 8
                    width: hoverTime.implicitWidth + 16
                    height: hoverTime.implicitHeight + 8
                    radius: win.radius
                    color: win.surface
                    Label {
                        id: hoverTime
                        anchors.centerIn: parent
                        text: fmt.clock(parent.atMs)
                        color: win.textColor
                        font.pixelSize: 12
                        font.weight: Font.DemiBold
                        font.features: { "tnum": 1 }
                    }
                }
                MouseArea {
                    id: seekArea
                    anchors { fill: parent; topMargin: -8; bottomMargin: -4 }   // 32 px to aim at
                    hoverEnabled: true
                    enabled: player.duration > 0
                    cursorShape: Qt.PointingHandCursor
                    onPressed: (mouse) => {
                        seekBar.dragging = true
                        seekBar.originMs = player.position
                        seekBar.drag(mouse.x)
                    }
                    onPositionChanged: (mouse) => {
                        if (pressed) seekBar.drag(mouse.x)
                        else chrome.showControls()
                    }
                    onReleased: (mouse) => {
                        seekBar.targetMs = seekBar.msAt(mouse.x)
                        chrome.seekTo(seekBar.targetMs)
                        seekBar.dragging = false
                    }
                    onCanceled: seekBar.dragging = false
                }
            }

            RowLayout {
                Layout.fillWidth: true
                spacing: 0
                PlayerButton {
                    implicitHeight: 32
                    iconSize: 20
                    iconName: player.paused ? "play" : "pause"
                    tip: player.paused ? qsTr("Play") : qsTr("Pause")
                    onClicked: chrome.togglePlay()
                }
                Row {
                    Layout.leftMargin: 4
                    LayoutMirroring.enabled: false
                    Label { text: fmt.clock(chrome.displayMs); color: "white"; font.pixelSize: 12; font.features: { "tnum": 1 } }
                    Label { text: " / " + fmt.clock(player.duration); color: Qt.rgba(1, 1, 1, 0.7); font.pixelSize: 12; font.features: { "tnum": 1 } }
                }
                Label {
                    Layout.fillWidth: true
                    Layout.leftMargin: 8
                    text: stats ? stats.buffered(player.position, player.cacheEndMs) : ""
                    color: Qt.rgba(1, 1, 1, 0.55)
                    font.pixelSize: 12
                    font.features: { "tnum": 1 }
                    elide: Text.ElideRight
                }
                PlayerButton {
                    implicitHeight: 32
                    iconSize: 20
                    iconName: player.muted || player.volume === 0 ? "muted" : player.volume < 0.5 ? "volumeLow" : "volume"
                    tip: player.muted ? qsTr("Sound on") : qsTr("Mute")
                    onClicked: chrome.toggleMute()
                }
                PlayerButton {
                    implicitHeight: 32
                    iconSize: 20
                    iconName: "expand"
                    tip: qsTr("Full player")
                    onClicked: chrome.expandRequested()
                }
            }
        }
    }
}
