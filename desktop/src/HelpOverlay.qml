import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Rectangle {
    color: Qt.rgba(0, 0, 0, 0.82)

    readonly property var sections: [
        [qsTr("Everywhere"), [
            ["?", qsTr("Show or hide shortcuts")],
            ["A", qsTr("Add a magnet link or torrent URL")],
            ["Ctrl+V", qsTr("Add the link on the clipboard")],
            ["O  Ctrl+O", qsTr("Open a .torrent file")],
            [",  Ctrl+,", qsTr("Settings")],
            ["Esc  Alt+←", qsTr("Back")],
            ["Tab", qsTr("Next button or setting")],
            [qsTr("Close"), qsTr("Hide to the tray")],
            ["Q  Ctrl+Q", qsTr("Quit")]]],
        [qsTr("Library and torrent"), [
            [qsTr("Arrows"), qsTr("Move between downloads")],
            ["Home / End", qsTr("First or last download")],
            ["Enter", qsTr("Open the download")],
            ["Space", qsTr("Play")],
            ["P", qsTr("Pause or resume")],
            ["Delete", qsTr("Remove")],
            ["Ctrl+F", qsTr("Search")],
            [qsTr("Right-click"), qsTr("Play, pause, peers, remove")]]],
        [qsTr("Player"), [
            ["Space", qsTr("Play or pause (or click)")],
            ["← →", qsTr("Back or forward 10 s; hold → for 2x")],
            ["Shift+← →", qsTr("Back or forward 1 minute")],
            ["0 … 9", qsTr("Jump to that tenth of the video")],
            ["↑ ↓", qsTr("Volume (or mouse wheel)")],
            ["M", qsTr("Mute")],
            ["[ ]  ⌫", qsTr("Slower, faster, normal speed")],
            [", .", qsTr("Frame back or forward")],
            ["F", qsTr("Full screen (or double-click)")],
            ["P", qsTr("Picture-in-picture")],
            ["C  A", qsTr("Next subtitles, next audio track")],
            ["Z X", qsTr("Subtitle delay")],
            ["Ctrl − +", qsTr("Subtitle size")],
            ["N  Shift+N", qsTr("Next or previous episode")],
            ["PgUp PgDn", qsTr("Previous or next chapter")],
            ["I", qsTr("Show or hide stats and pieces")],
            ["V", qsTr("Open in mpv")],
            [qsTr("Right-click"), qsTr("All player options")],
            ["Esc", qsTr("Back")]]]
    ]

    Flickable {
        id: flick
        anchors.fill: parent
        contentWidth: Math.max(width, helpBody.implicitWidth + 48)
        contentHeight: Math.max(height, helpBody.implicitHeight + 48)
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: flick.contentHeight > flick.height ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff }
        ScrollBar.horizontal: ScrollBar { policy: flick.contentWidth > flick.width ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff }
        WheelScroll {
            flickable: flick
            lineHeight: 48
        }

        MouseArea {
            width: Math.max(flick.width, helpBody.implicitWidth + 48)
            height: Math.max(flick.height, helpBody.implicitHeight + 48)
            onClicked: win.helpVisible = false
        }

        RowLayout {
            id: helpBody
            x: Math.max(24, (flick.width - implicitWidth) / 2)
            y: Math.max(24, (flick.height - implicitHeight) / 2)
            spacing: win.compact ? 28 : 56
            Repeater {
                model: sections
                delegate: ColumnLayout {
                    Layout.alignment: Qt.AlignTop
                    spacing: 10
                    Label { text: modelData[0]; color: theme.accent; font.pixelSize: 16; font.weight: Font.DemiBold }
                    Repeater {
                        model: modelData[1]
                        delegate: RowLayout {
                            spacing: 16
                            Rectangle {
                                Layout.preferredWidth: 96
                                Layout.preferredHeight: 26
                                radius: win.smallRadius
                                color: "#26262b"
                                Label { anchors.centerIn: parent; text: modelData[0]; color: win.textColor; font.pixelSize: 12; font.family: "monospace" }
                            }
                            Label { text: modelData[1]; color: win.textColor; font.pixelSize: 14 }
                        }
                    }
                }
            }
        }
    }
}
