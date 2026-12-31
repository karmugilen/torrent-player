import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Rectangle {
    id: overlay
    color: "#a6000000"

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
            ["E", qsTr("Pin or hide episodes (or rest the pointer on the right edge)")],
            ["PgUp PgDn", qsTr("Previous or next chapter")],
            ["I", qsTr("Show or hide stats and pieces")],
            ["V", qsTr("Open in mpv")],
            [qsTr("Right-click"), qsTr("All player options")],
            ["Esc", qsTr("Back")]]]
    ]

    MouseArea { anchors.fill: parent; onClicked: win.helpVisible = false }

    Rectangle {
        id: panel
        anchors.centerIn: parent
        // Three columns side by side, or one under the other when they do not fit.
        readonly property bool stacked: parent.width < 960
        width: Math.min(parent.width - 32, stacked ? 480 : 1120)
        height: Math.min(parent.height - 32, helpHeader.height + sections.implicitHeight + 40)
        radius: win.radius
        color: win.surface
        MouseArea { anchors.fill: parent }

        RowLayout {
            id: helpHeader
            anchors { left: parent.left; right: parent.right; top: parent.top; leftMargin: 24; rightMargin: 12 }
            height: 64
            Label {
                Layout.fillWidth: true
                text: qsTr("Keyboard shortcuts")
                horizontalAlignment: Text.AlignLeft
                elide: Text.ElideRight
                font.pixelSize: win.compact ? 20 : 22
                font.weight: Font.DemiBold
                color: win.textColor
            }
            IconToolButton {
                iconName: "close"
                tip: qsTr("Close")
                onClicked: win.helpVisible = false
            }
        }

        Flickable {
            id: flick
            anchors { left: parent.left; right: parent.right; top: helpHeader.bottom; bottom: parent.bottom; bottomMargin: 16 }
            contentWidth: width
            contentHeight: sections.implicitHeight + 8
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {}
            WheelScroll {
                flickable: flick
                lineHeight: 48
            }

            GridLayout {
                id: sections
                x: 24
                width: flick.width - 48
                columns: panel.stacked ? 1 : 3
                columnSpacing: 32
                rowSpacing: 24
                Repeater {
                    model: overlay.sections
                    delegate: ColumnLayout {
                        id: group
                        required property var modelData
                        Layout.alignment: Qt.AlignTop
                        Layout.fillWidth: true
                        Layout.preferredWidth: 1
                        spacing: 8
                        Label {
                            text: group.modelData[0]
                            color: win.textColor
                            font.pixelSize: 15
                            font.weight: Font.DemiBold
                            Layout.bottomMargin: 4
                        }
                        Repeater {
                            model: group.modelData[1]
                            delegate: RowLayout {
                                id: shortcutRow
                                required property var modelData
                                Layout.fillWidth: true
                                spacing: 12
                                Rectangle {
                                    Layout.preferredWidth: 96
                                    Layout.preferredHeight: 24
                                    radius: win.smallRadius
                                    color: win.surfaceHigh
                                    Label {
                                        anchors.centerIn: parent
                                        text: shortcutRow.modelData[0]
                                        color: win.textColor
                                        font.pixelSize: 12
                                        font.family: "monospace"
                                    }
                                }
                                Label {
                                    Layout.fillWidth: true
                                    text: shortcutRow.modelData[1]
                                    horizontalAlignment: Text.AlignLeft
                                    wrapMode: Text.Wrap
                                    color: win.muted
                                    font.pixelSize: 14
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
