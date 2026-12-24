import QtQuick

// What a seek bar shows: downloaded parts, the player's read-ahead, the played part, chapter
// gaps and the knob. Drawing only; the page that uses it does the seeking. Time runs left to
// right in every language.
Item {
    id: bar
    property real duration: 0
    property real position: 0       // where the player is
    property real shownMs: 0        // where the bar says it is (a drag or a seek on its way)
    property real cacheEnd: 0
    property var ranges: []         // [{from, to}] as fractions
    property var chapters: []
    property bool active: false     // hovered or dragged: thicker, with the knob
    property real thin: 3
    property real thick: 6
    readonly property real span: Math.max(1, duration)
    readonly property real shownX: Math.max(0, Math.min(1, shownMs / span)) * width

    Rectangle {
        id: track
        width: parent.width
        anchors.verticalCenter: parent.verticalCenter
        height: bar.active ? bar.thick : bar.thin
        radius: height / 2
        color: Qt.rgba(1, 1, 1, 0.2)
        Behavior on height { enabled: !settings.reducedEffects; NumberAnimation { duration: 120 } }
        Repeater {
            model: bar.ranges
            delegate: Rectangle {
                x: modelData.from * track.width
                width: Math.max(1, (modelData.to - modelData.from) * track.width)
                height: track.height
                radius: track.radius
                color: Qt.rgba(1, 1, 1, 0.28)
            }
        }
        Rectangle {
            x: Math.min(track.width, bar.position / bar.span * track.width)
            width: Math.max(0, Math.min(track.width - x, (bar.cacheEnd - bar.position) / bar.span * track.width))
            height: track.height
            radius: track.radius
            color: Qt.rgba(1, 1, 1, 0.45)
        }
        Rectangle {
            width: bar.shownX
            height: track.height
            radius: track.radius
            color: theme.accent
        }
        Repeater {
            model: bar.duration > 0 ? bar.chapters : []
            delegate: Rectangle {
                visible: modelData.time > 0
                x: modelData.time / bar.span * track.width - 1
                width: 2
                height: track.height
                color: Qt.rgba(0, 0, 0, 0.7)
            }
        }
    }
    Rectangle {
        anchors.verticalCenter: parent.verticalCenter
        x: bar.shownX - width / 2
        width: 14
        height: 14
        radius: 7
        color: theme.accent
        visible: bar.duration > 0
        scale: bar.active ? 1 : 0
        Behavior on scale { enabled: !settings.reducedEffects; NumberAnimation { duration: 120 } }
    }
}
