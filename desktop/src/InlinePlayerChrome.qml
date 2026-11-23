import QtQml
import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import QtQuick.Shapes
import TorrentPlayer

// Compact YouTube-style overlay for the details-page poster (~320×180).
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

    readonly property var icons: ({
        play: "M8 5v14l11-7z",
        pause: "M6 19h4V5H6v14zm8-14v14h4V5h-4z",
        volume: "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z",
        volumeLow: "M18.5 12c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM5 9v6h4l5 5V4L9 9H5z",
        muted: "M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z",
        expand: "M21 11V3h-8l3.29 3.29-10 10L3 13v8h8l-3.29-3.29 10-10z"
    })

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
        property real iconSize: 20
        focusPolicy: Qt.NoFocus
        padding: 4
        implicitWidth: iconSize + 2 * padding + 2
        implicitHeight: iconSize + 2 * padding + 2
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

    PlaybackControl {
        id: playback
        engine: engine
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
        }
        function onPositionChanged() { chrome.maybeClearPendingSeek() }
        function onBufferingChanged() { chrome.maybeClearPendingSeek() }
    }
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

    // Buffering / opening spinner.
    Rectangle {
        anchors.centerIn: parent
        visible: chrome.showWaiting
        z: 3
        width: 48
        height: 48
        radius: 24
        color: Qt.rgba(0, 0, 0, 0.55)
        BusyIndicator {
            anchors.centerIn: parent
            width: 28
            height: 28
            running: parent.visible
        }
    }

    // Center play/pause (YouTube-style big button).
    IconButton {
        anchors.centerIn: parent
        z: 2
        visible: chrome.controlsVisible && !chrome.showWaiting
        opacity: chrome.controlsVisible ? 1 : 0
        Behavior on opacity { NumberAnimation { duration: 160 } }
        iconPath: player.paused ? chrome.icons.play : chrome.icons.pause
        iconSize: 36
        padding: 10
        tip: player.paused ? qsTr("Play") : qsTr("Pause")
        onClicked: chrome.togglePlay()
        background: Rectangle {
            radius: width / 2
            color: Qt.rgba(0, 0, 0, parent.hovered || parent.pressed ? 0.65 : 0.45)
        }
    }

    // Bottom chrome: seek + time + mute + expand.
    Rectangle {
        id: bottomBar
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
        z: 2
        height: barColumn.implicitHeight + 10
        opacity: chrome.controlsVisible ? 1 : 0
        visible: opacity > 0
        Behavior on opacity { NumberAnimation { duration: 180 } }
        gradient: Gradient {
            GradientStop { position: 0; color: "transparent" }
            GradientStop { position: 0.35; color: Qt.rgba(0, 0, 0, 0.45) }
            GradientStop { position: 1; color: Qt.rgba(0, 0, 0, 0.85) }
        }
        HoverHandler { id: barHover }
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
                Layout.preferredHeight: 16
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

                Rectangle {
                    id: track
                    anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter }
                    height: seekArea.containsMouse || seekBar.dragging ? 5 : 3
                    radius: height / 2
                    color: Qt.rgba(1, 1, 1, 0.2)
                    Behavior on height { NumberAnimation { duration: 80 } }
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
                        x: Math.min(track.width, player.position / seekBar.span * track.width)
                        width: Math.max(0, Math.min(track.width - x, (player.cacheEndMs - player.position) / seekBar.span * track.width))
                        height: track.height
                        radius: track.radius
                        color: Qt.rgba(1, 1, 1, 0.55)
                    }
                    Rectangle {
                        width: Math.min(1, chrome.displayMs / seekBar.span) * track.width
                        height: track.height
                        radius: track.radius
                        color: theme.accent
                    }
                }
                Rectangle {
                    width: seekArea.containsMouse || seekBar.dragging ? 12 : 9
                    height: width
                    radius: width / 2
                    color: "white"
                    anchors.verticalCenter: parent.verticalCenter
                    x: Math.min(1, chrome.displayMs / seekBar.span) * seekBar.width - width / 2
                    visible: player.duration > 0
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
                spacing: 2
                IconButton {
                    iconPath: player.paused ? chrome.icons.play : chrome.icons.pause
                    iconSize: 18
                    tip: player.paused ? qsTr("Play") : qsTr("Pause")
                    onClicked: chrome.togglePlay()
                }
                Label {
                    text: fmt.clock(chrome.displayMs)
                    color: "white"
                    font.pixelSize: 11
                    font.features: { "tnum": 1 }
                }
                Label {
                    text: "/"
                    color: Qt.rgba(1, 1, 1, 0.45)
                    font.pixelSize: 11
                }
                Label {
                    text: fmt.clock(player.duration)
                    color: Qt.rgba(1, 1, 1, 0.7)
                    font.pixelSize: 11
                    font.features: { "tnum": 1 }
                }
                Label {
                    visible: text !== ""
                    text: stats ? stats.buffered(player.position, player.cacheEndMs) : ""
                    color: Qt.rgba(1, 1, 1, 0.45)
                    font.pixelSize: 10
                    Layout.leftMargin: 4
                }
                Item { Layout.fillWidth: true }
                IconButton {
                    iconPath: player.muted || player.volume === 0 ? chrome.icons.muted
                              : player.volume < 0.5 ? chrome.icons.volumeLow : chrome.icons.volume
                    tip: player.muted ? qsTr("Sound on") : qsTr("Mute")
                    onClicked: chrome.toggleMute()
                }
                IconButton {
                    iconPath: chrome.icons.expand
                    tip: qsTr("Full player")
                    onClicked: chrome.expandRequested()
                }
            }
        }
    }
}
